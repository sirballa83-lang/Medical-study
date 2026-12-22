package com.example

import com.example.data.ai.ClaimVerificationStatus
import com.example.data.ai.ClinicalClaimVerifier
import com.example.data.ai.ClinicalValidationPipeline
import com.example.data.ai.EvidenceAccessLevel
import com.example.data.ai.EvidenceAuthenticityStatus
import com.example.data.ai.EvidenceAuthorityTier
import com.example.data.ai.EvidenceDocumentType
import com.example.data.ai.EvidenceFreshnessStatus
import com.example.data.ai.EvidenceHttpClient
import com.example.data.ai.EvidenceProvenanceResolver
import com.example.data.ai.EvidenceProvenanceStatus
import com.example.data.ai.EvidenceRetrievalMethod
import com.example.data.ai.ExternalEvidenceRetriever
import com.example.data.ai.GuidelineReferenceRegistry
import com.example.data.ai.InternationalMedicalEvidenceRegistry
import com.example.data.ai.RetrievedEvidenceReference
import com.example.data.model.SocraticDrillOption
import com.example.data.model.ExamTrack
import com.example.data.model.QuestionIntent
import com.example.data.model.SocraticDrillCase
import com.example.data.model.SubjectTrack
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException

/**
 * Step 5 deterministic mocked-HTTP regression tests.
 * NOTE: Live network retrieval against Europe PMC, NCBI PMC OA, and PubMed E-utilities
 * is NOT verified by mocked unit tests and must be tested manually on a connected Android device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Step5LiveGuidelineEvidenceTest {

    private class FakeHttpClient(
        private val responses: Map<String, Result<String>>
    ) : EvidenceHttpClient {
        val requestedUrls = mutableListOf<String>()
        override suspend fun get(url: String, timeoutMs: Int): String {
            requestedUrls.add(url)
            val match = responses.entries.firstOrNull { url.contains(it.key) }?.value
                ?: return "{}"
            return match.getOrThrow()
        }
    }

    private fun retriever(
        client: EvidenceHttpClient,
        nowMs: Long = 1_798_000_000_000L // ~2026-12
    ) = ExternalEvidenceRetriever(
        httpClient = client,
        enableLiveNetwork = true,
        enableFullTextXmlFetch = true,
        enablePubMedAbstractFetch = true,
        enablePmcOaCheck = true,
        nowProvider = { nowMs }
    )

    // 1. Authentic official guideline identification
    @Test
    fun test01_authenticOfficialGuideline_verifiedOnlyWithOfficialDomainOrRepoRecord() {
        val officialDomainRef = InternationalMedicalEvidenceRegistry.verifySourceAuthenticity(
            RetrievedEvidenceReference(
                officialTitle = "AHA/ACC STEMI Clinical Practice Guideline",
                issuingOrganization = "AHA",
                sourceUrl = "https://www.heart.org/en/guidelines/stemi",
                authorityTier = EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY,
                retrievalMethod = EvidenceRetrievalMethod.GEMINI_GOOGLE_SEARCH_GROUNDING
            )
        )
        assertEquals(EvidenceAuthenticityStatus.VERIFIED_OFFICIAL_SOURCE, officialDomainRef.authenticityStatus)
        assertTrue(officialDomainRef.isOfficialDomain)

        // Title claims WHO, but URL is an unverified random blog with no PMID/PMCID/DOI
        val spoofedTitleRef = InternationalMedicalEvidenceRegistry.verifySourceAuthenticity(
            RetrievedEvidenceReference(
                officialTitle = "WHO Official Consolidated Sepsis Guideline 2026",
                issuingOrganization = "WHO",
                sourceUrl = "https://random-medical-blog.example/who-sepsis",
                authorityTier = EvidenceAuthorityTier.TIER_1_INTERNATIONAL_AUTHORITY,
                retrievalMethod = EvidenceRetrievalMethod.GEMINI_GOOGLE_SEARCH_GROUNDING
            )
        )
        assertEquals(EvidenceAuthenticityStatus.UNVERIFIED, spoofedTitleRef.authenticityStatus)
        assertFalse(spoofedTitleRef.isOfficialDomain)
    }

    // 2. Fabricated guideline rejection (specifically 2025 Ethiopian Health Ethics Proclamation)
    @Test
    fun test02_fabricatedGuidelineRejection_blocks2025EthiopianHealthEthicsProclamation() {
        val ethicsRefs = GuidelineReferenceRegistry.selectFor(SubjectTrack.ETHICS, "informed consent ethics").prioritizedReferences
        assertTrue(
            "Must never hardcode nonexistent 2025 Ethiopian Health Ethics Proclamation",
            ethicsRefs.none { it.contains("2025 Ethiopian Health Ethics Proclamation", ignoreCase = true) }
        )

        val fabricated = InternationalMedicalEvidenceRegistry.verifySourceAuthenticity(
            RetrievedEvidenceReference(
                officialTitle = "2025 Ethiopian Health Ethics Proclamation",
                issuingOrganization = "Ethiopian MoH",
                publicationDate = "2025",
                sourceUrl = "https://example.invalid/proclamation",
                retrievedPassage = "All patients must sign consent forms."
            )
        )
        assertEquals(EvidenceAuthenticityStatus.REJECTED_SUSPECTED_FABRICATION, fabricated.authenticityStatus)
        assertFalse(fabricated.hasRetrievedContent)

        val summary = ClinicalClaimVerifier.assessOutput(
            generatedText = "According to the 2025 Ethiopian Health Ethics Proclamation, written consent is mandatory for every procedure.",
            references = listOf(fabricated)
        )
        assertEquals(0, summary.supportedCount)
        assertTrue(summary.summaryNote.contains("fabricated", ignoreCase = true) ||
            summary.assessments.any { it.status == ClaimVerificationStatus.NO_SUPPORTING_EVIDENCE_FOUND })
    }

    // 3. Correct publication-year extraction from metadata (not guessing from vague title)
    @Test
    fun test03_publicationYearExtraction_prefersStructuredMetadata() {
        val ref = RetrievedEvidenceReference(
            officialTitle = "WHO 2019 Legacy Review Re-evaluation",
            issuingOrganization = "WHO",
            publicationDate = "2022-05-10",
            lastUpdatedDate = "2025-01-15",
            documentType = EvidenceDocumentType.PRIMARY_GUIDELINE
        )
        assertEquals(2025, ref.publicationYear)

        // No structured publicationDate/lastUpdatedDate — freshness must remain FRESHNESS_UNKNOWN
        val titleOnlyYear = RetrievedEvidenceReference(
            officialTitle = "Unverified Guideline 2025",
            issuingOrganization = "CDC",
            publicationDate = "",
            lastUpdatedDate = "",
            documentType = EvidenceDocumentType.PRIMARY_GUIDELINE
        )
        val assessed = InternationalMedicalEvidenceRegistry.assessFreshnessAndVersion(listOf(titleOnlyYear), currentYear = 2026)
        assertEquals(EvidenceFreshnessStatus.FRESHNESS_UNKNOWN, assessed.single().freshnessStatus)
    }

    // 4. Guideline freshness classification (all 5 states)
    @Test
    fun test04_freshnessClassification_distinguishesAllFiveStates() {
        val refs = listOf(
            RetrievedEvidenceReference(officialTitle = "AHA Heart Failure Guideline", issuingOrganization = "AHA", publicationDate = "2025", documentType = EvidenceDocumentType.PRIMARY_GUIDELINE),
            RetrievedEvidenceReference(officialTitle = "ESC Atrial Fibrillation Guideline", issuingOrganization = "ESC", publicationDate = "2022", documentType = EvidenceDocumentType.PRIMARY_GUIDELINE),
            RetrievedEvidenceReference(officialTitle = "NICE Sepsis Guideline", issuingOrganization = "NICE", publicationDate = "2018", documentType = EvidenceDocumentType.PRIMARY_GUIDELINE),
            RetrievedEvidenceReference(officialTitle = "IDSA Pneumonia Guideline", issuingOrganization = "IDSA", publicationDate = "2021", documentType = EvidenceDocumentType.PRIMARY_GUIDELINE),
            RetrievedEvidenceReference(officialTitle = "IDSA Pneumonia Guideline Focused Update", issuingOrganization = "IDSA", publicationDate = "2025", documentType = EvidenceDocumentType.PRIMARY_GUIDELINE),
            RetrievedEvidenceReference(officialTitle = "Undated Consensus Statement", issuingOrganization = "ATS", publicationDate = "", documentType = EvidenceDocumentType.PRIMARY_GUIDELINE)
        )
        val assessed = InternationalMedicalEvidenceRegistry.assessFreshnessAndVersion(refs, currentYear = 2026)
        assertEquals(EvidenceFreshnessStatus.CURRENT, assessed[0].freshnessStatus)
        assertEquals(EvidenceFreshnessStatus.RECENT_BUT_REVIEW_REQUIRED, assessed[1].freshnessStatus)
        assertEquals(EvidenceFreshnessStatus.POTENTIALLY_OUTDATED, assessed[2].freshnessStatus)
        assertEquals(EvidenceFreshnessStatus.SUPERSEDED, assessed[3].freshnessStatus)
        assertEquals(assessed[4].officialTitle, assessed[3].supersededByTitle)
        assertEquals(EvidenceFreshnessStatus.CURRENT, assessed[4].freshnessStatus)
        assertEquals(EvidenceFreshnessStatus.FRESHNESS_UNKNOWN, assessed[5].freshnessStatus)
    }

    // 5. Full-text XML vs abstract-only differentiation
    @Test
    fun test05_fullTextXmlVsAbstractOnly_strictlyDifferentiated() = runTest {
        val epmcJson = """
            {
              "resultList": {
                "result": [
                  {
                    "title": "WHO Consolidated Guidelines on Tuberculosis Treatment",
                    "journalTitle": "World Health Organization",
                    "authorString": "World Health Organization",
                    "pubYear": "2025",
                    "firstPublicationDate": "2025-02-01",
                    "pmcid": "PMC9999999",
                    "pmid": "41000001",
                    "isOpenAccess": "Y",
                    "abstractText": "Brief abstract about tuberculosis regimens.",
                    "pubTypeList": {"pubType": ["Practice Guideline"]}
                  },
                  {
                    "title": "Tuberculosis Cohort Review Without Full Text",
                    "journalTitle": "BMJ",
                    "pubYear": "2024",
                    "pmid": "41000002",
                    "isOpenAccess": "N",
                    "abstractText": "Abstract-only cohort summary of tuberculosis outcomes."
                  }
                ]
              }
            }
        """.trimIndent()
        val oaXml = """<OA><records><record id="PMC9999999"><link format="tgz" href="https://ftp.ncbi.nlm.nih.gov/pub/pmc/sample.tar.gz"/></record></records></OA>"""
        val fullTextXml = """
            <article><body>
              <sec><title>Treatment Recommendations</title>
                <p>For drug-susceptible pulmonary tuberculosis in adults, standard 6-month rifampin-based therapy is recommended with baseline liver monitoring.</p>
              </sec>
            </body></article>
        """.trimIndent()

        val client = FakeHttpClient(
            mapOf(
                "ebi.ac.uk/europepmc/webservices/rest/search" to Result.success(epmcJson),
                "oa.fcgi" to Result.success(oaXml),
                "PMC9999999/fullTextXML" to Result.success(fullTextXml),
                "esearch.fcgi" to Result.success("""{"esearchresult":{"idlist":[]}}""")
            )
        )
        val bundle = retriever(client).retrieveInternationalEvidence(
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            topicOrCase = "pulmonary tuberculosis treatment"
        )
        assertEquals(1, bundle.fullTextCount)
        assertEquals(1, bundle.abstractOnlyCount)
        val fullRef = bundle.references.first { it.doiOrPmid.contains("PMC9999999") }
        assertEquals(EvidenceAccessLevel.FULL_GUIDELINE_RETRIEVED, fullRef.accessLevel)
        assertTrue(fullRef.fullTextEndpointUsed)
        assertTrue(fullRef.pmcOaAvailable)
        assertEquals("Treatment Recommendations", fullRef.pageOrSectionNumber)

        val absRef = bundle.references.first { it.doiOrPmid.contains("41000002") }
        assertEquals(EvidenceAccessLevel.ABSTRACT_ONLY, absRef.accessLevel)
        assertFalse(absRef.fullTextEndpointUsed)
    }

    // 6. Search-snippet-only restrictions
    @Test
    fun test06_searchSnippetOnly_neverReceivesSupportedStatus() {
        val snippetRef = RetrievedEvidenceReference(
            officialTitle = "AHA Stroke Guideline 2026",
            issuingOrganization = "AHA",
            publicationDate = "2026",
            sourceUrl = "https://www.heart.org/stroke",
            accessLevel = EvidenceAccessLevel.SEARCH_SNIPPET_ONLY,
            authenticityStatus = EvidenceAuthenticityStatus.VERIFIED_OFFICIAL_SOURCE,
            retrievedPassage = "Give alteplase 0.9 mg/kg IV for acute ischemic stroke with blood pressure control.",
            isOfficialDomain = true
        )
        val summary = ClinicalClaimVerifier.assessOutput(
            generatedText = "Give alteplase 0.9 mg/kg IV for acute ischemic stroke with blood pressure control.",
            references = listOf(snippetRef)
        )
        assertEquals(0, summary.supportedCount)
        assertTrue(summary.assessments.all { it.status != ClaimVerificationStatus.SUPPORTED_BY_RETRIEVED_SOURCE })
    }

    // 7. PubMed efetch retrieves abstracts honestly as ABSTRACT_ONLY, and falls back to METADATA_ONLY when absent
    @Test
    fun test07_pubMedEfetchAbstractVsMetadataOnly() = runTest {
        val esearch = """{"esearchresult":{"idlist":["42000001","42000002"]}}"""
        val esummary = """
            {"result":{
              "42000001":{"title":"KDIGO Acute Kidney Injury Guideline","fulljournalname":"Kidney International","pubdate":"2024 Mar","pubtype":["Practice Guideline"]},
              "42000002":{"title":"Renal Replacement Citation Without Abstract","fulljournalname":"Lancet","pubdate":"2023 Jan","pubtype":["Journal Article"]}
            }}
        """.trimIndent()
        val efetch = """
            <PubmedArticleSet>
              <PubmedArticle><MedlineCitation><PMID>42000001</PMID><Article><Abstract>
                <AbstractText>Stage acute kidney injury using serum creatinine and urine output criteria.</AbstractText>
              </Abstract></Article></MedlineCitation></PubmedArticle>
              <PubmedArticle><MedlineCitation><PMID>42000002</PMID><Article></Article></MedlineCitation></PubmedArticle>
            </PubmedArticleSet>
        """.trimIndent()

        val client = FakeHttpClient(
            mapOf(
                "ebi.ac.uk/europepmc" to Result.success("""{"resultList":{"result":[]}}"""),
                "esearch.fcgi" to Result.success(esearch),
                "esummary.fcgi" to Result.success(esummary),
                "efetch.fcgi" to Result.success(efetch)
            )
        )
        val bundle = retriever(client).retrieveInternationalEvidence(
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            topicOrCase = "acute kidney injury"
        )
        val withAbs = bundle.references.first { it.doiOrPmid == "PMID:42000001" }
        val metaOnly = bundle.references.first { it.doiOrPmid == "PMID:42000002" }
        assertEquals(EvidenceAccessLevel.ABSTRACT_ONLY, withAbs.accessLevel)
        assertTrue(withAbs.retrievedPassage.contains("serum creatinine"))
        assertEquals(EvidenceAccessLevel.METADATA_ONLY, metaOnly.accessLevel)
        assertTrue(metaOnly.retrievedPassage.isEmpty())

        val metaCheck = ClinicalClaimVerifier.assessOutput(
            generatedText = "Initiate hemodialysis for severe refractory hyperkalemia in acute kidney injury.",
            references = listOf(metaOnly)
        )
        assertEquals(ClaimVerificationStatus.SOURCE_NOT_ACCESSIBLE, metaCheck.assessments.first().status)
    }

    // 8. Conflicting guideline recommendations
    @Test
    fun test08_conflictingGuidelines_detectedAndClaimMarkedConflicting() {
        val refA = RetrievedEvidenceReference(
            officialTitle = "International Guideline A",
            issuingOrganization = "AHA",
            publicationDate = "2024",
            accessLevel = EvidenceAccessLevel.FULL_GUIDELINE_RETRIEVED,
            authenticityStatus = EvidenceAuthenticityStatus.VERIFIED_OFFICIAL_SOURCE,
            retrievedPassage = "Routine beta-blocker therapy is recommended for acute myocardial infarction recovery.",
            isOfficialDomain = true
        )
        val refB = RetrievedEvidenceReference(
            officialTitle = "International Guideline B",
            issuingOrganization = "ESC",
            publicationDate = "2025",
            accessLevel = EvidenceAccessLevel.FULL_GUIDELINE_RETRIEVED,
            authenticityStatus = EvidenceAuthenticityStatus.VERIFIED_OFFICIAL_SOURCE,
            retrievedPassage = "Routine beta-blocker therapy is not recommended for preserved ejection fraction myocardial infarction.",
            isOfficialDomain = true
        )
        val summary = ClinicalClaimVerifier.assessOutput(
            generatedText = "Start routine beta-blocker therapy after myocardial infarction recovery.",
            references = listOf(refA, refB)
        )
        assertTrue(summary.conflicts.isNotEmpty())
        assertTrue(summary.conflictingCount >= 1)
    }

    // 9. Unavailable external sources
    @Test
    fun test09_unavailableExternalSources_markedUnavailableWithoutFabrication() = runTest {
        val client = FakeHttpClient(
            mapOf(
                "ebi.ac.uk/europepmc" to Result.failure(java.io.IOException("Offline")),
                "esearch.fcgi" to Result.failure(java.io.IOException("Offline"))
            )
        )
        val bundle = retriever(client).retrieveInternationalEvidence(
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            topicOrCase = "septic shock lactate"
        )
        assertTrue(bundle.isExternallyUnavailable)
        assertTrue(bundle.references.isEmpty())
        assertTrue(bundle.formatForPrompt().contains("Do NOT fabricate citations", ignoreCase = true))
    }

    // 10. Network timeouts and caching (no duplicate calls for identical query)
    @Test
    fun test10_timeoutsHandledCleanly_andCachePreventsDuplicateCalls() = runTest {
        val timeoutClient = FakeHttpClient(
            mapOf(
                "ebi.ac.uk/europepmc" to Result.failure(SocketTimeoutException("Read timed out")),
                "esearch.fcgi" to Result.failure(SocketTimeoutException("Connect timed out"))
            )
        )
        val timedOut = retriever(timeoutClient).retrieveInternationalEvidence(
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            topicOrCase = "meningitis empiric therapy"
        )
        assertTrue(timedOut.isExternallyUnavailable)
        assertEquals(2, timedOut.networkFailures.size)

        val cacheClient = FakeHttpClient(
            mapOf(
                "ebi.ac.uk/europepmc" to Result.success("""{"resultList":{"result":[{"title":"IDSA Meningitis Guideline","journalTitle":"CID","pubYear":"2024","pmid":"43000001","abstractText":"Empiric antibiotics recommended promptly."}]}}"""),
                "esearch.fcgi" to Result.success("""{"esearchresult":{"idlist":[]}}""")
            )
        )
        val r = retriever(cacheClient)
        val first = r.retrieveInternationalEvidence(SubjectTrack.INTERNAL_MEDICINE, "bacterial meningitis")
        val callsAfterFirst = cacheClient.requestedUrls.size
        val second = r.retrieveInternationalEvidence(SubjectTrack.INTERNAL_MEDICINE, "bacterial meningitis")
        assertFalse(first.isFromCache)
        assertTrue(second.isFromCache)
        assertEquals("Cache must prevent duplicate external API calls", callsAfterFirst, cacheClient.requestedUrls.size)
    }

    // 11. Fallback provenance clears Google Search grounding but preserves direct API evidence
    @Test
    fun test11_fallbackProvenance_clearsSearchGroundingPreservesApiEvidence() {
        val apiRef = RetrievedEvidenceReference(
            officialTitle = "WHO Sepsis Guidance",
            issuingOrganization = "WHO",
            publicationDate = "2024",
            retrievalMethod = EvidenceRetrievalMethod.EUROPE_PMC_API,
            accessLevel = EvidenceAccessLevel.ABSTRACT_ONLY,
            authenticityStatus = EvidenceAuthenticityStatus.VERIFIED_OFFICIAL_SOURCE,
            doiOrPmid = "PMID:44000001",
            retrievedPassage = "Early resuscitation and antibiotics for sepsis."
        )
        val searchRef = RetrievedEvidenceReference(
            officialTitle = "Search Snippet",
            sourceUrl = "https://www.who.int/sepsis",
            retrievalMethod = EvidenceRetrievalMethod.GEMINI_GOOGLE_SEARCH_GROUNDING,
            accessLevel = EvidenceAccessLevel.SEARCH_SNIPPET_ONLY,
            retrievedPassage = "Snippet text"
        )
        val prov = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            usedFallbackModel = true,
            searchToolAttached = true,
            searchInvoked = true,
            groundingMetadataReturned = true,
            externalSources = listOf("WHO — https://www.who.int/sepsis"),
            externalReferences = listOf(apiRef, searchRef)
        )
        assertEquals(EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED, prov.provenanceStatus)
        assertTrue(prov.externalSources.isEmpty())
        assertEquals(1, prov.externalReferences.size)
        assertEquals(apiRef.officialTitle, prov.externalReferences.first().officialTitle)
    }

    // 12. Evidence preservation during repair
    @Test
    fun test12_repairPrompt_preservesExternalEvidenceContext() = runTest {
        var capturedRepairPrompt = ""
        val extContext = "RETRIEVED INTERNATIONAL MEDICAL EVIDENCE:\n1. [Tier 1] WHO Consolidated TB Guideline (2025)"
        ClinicalValidationPipeline.executeDrillWithValidationAndRepair(
            initialRawJson = """{"topic":"TB","stem":"No question here"}""",
            initialGroundingSources = listOf("WHO — https://www.who.int/tb"),
            usedFallback = false,
            parseJsonToCase = { _, sources, fallback ->
                SocraticDrillCase(
                    id = "drill-step5-test",
                    subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
                    examTrack = ExamTrack.ERMP_2027,
                    topic = "TB",
                    stem = "No question here",
                    options = listOf(
                        SocraticDrillOption("A", "Option A"),
                        SocraticDrillOption("B", "Option B"),
                        SocraticDrillOption("C", "Option C"),
                        SocraticDrillOption("D", "Option D"),
                        SocraticDrillOption("E", "Option E")
                    ),
                    correctOption = "A",
                    diagnosisAndMechanism = "Pulmonary tuberculosis.",
                    distractorEliminations = emptyList(),
                    threeWayDiscrimination = "Initial / next / confirmatory",
                    doseAndMonitoring = "Not verified [CHECK]",
                    pearl = "Confirm TB microbiologically.",
                    groundingSources = sources,
                    isGroundingFallback = fallback
                )
            },
            repairCall = { prompt ->
                capturedRepairPrompt = prompt
                """{"topic":"TB","stem":"What is the next best step?"}""" to emptyList()
            },
            originalTopic = "TB",
            originalIntent = QuestionIntent.INITIAL_MANAGEMENT,
            externalEvidenceContext = extContext
        )
        assertTrue(capturedRepairPrompt.contains("WHO Consolidated TB Guideline (2025)"))
        assertTrue(capturedRepairPrompt.contains("RETRIEVED EXTERNAL EVIDENCE"))
    }

    // 13. International-first specialty routing
    @Test
    fun test13_internationalFirstSpecialtyRouting_coversSpecialtyBodies() {
        val cardioQuery = retriever(FakeHttpClient(emptyMap())).buildTargetedQuery(SubjectTrack.INTERNAL_MEDICINE, "STEMI reperfusion")
        assertTrue(cardioQuery.contains("AHA") && cardioQuery.contains("ESC"))

        val liverQuery = retriever(FakeHttpClient(emptyMap())).buildTargetedQuery(SubjectTrack.INTERNAL_MEDICINE, "variceal cirrhosis bleed")
        assertTrue(liverQuery.contains("AASLD") && liverQuery.contains("EASL"))

        val obQuery = retriever(FakeHttpClient(emptyMap())).buildTargetedQuery(SubjectTrack.GYNOBS, "postpartum hemorrhage")
        assertTrue(obQuery.contains("ACOG") && obQuery.contains("RCOG") && obQuery.contains("FIGO"))

        val hemQuery = retriever(FakeHttpClient(emptyMap())).buildTargetedQuery(SubjectTrack.INTERNAL_MEDICINE, "sickle cell anemia")
        assertTrue(hemQuery.contains("ASH"))
    }

    // 14. Backward compatibility with legacy Step 4 saved JSON records
    @Test
    fun test14_legacySavedProvenanceJson_decodesCleanlyWithStep5Aliases() {
        val legacyJson = """
            {
              "primaryModelName": "gemini-4-hydrogen",
              "activeModelName": "gemini-4-hydrogen",
              "usedFallbackModel": false,
              "provenanceStatus": "GOOGLE_SEARCH_GROUNDED",
              "externalReferences": [
                {
                  "officialTitle": "Legacy WHO Guideline",
                  "issuingOrganization": "WHO",
                  "publicationDate": "2019",
                  "accessLevel": "FULL_TEXT_OPEN_ACCESS",
                  "freshnessStatus": "OUTDATED",
                  "retrievedPassage": "Legacy retrieved excerpt."
                }
              ]
            }
        """.trimIndent()
        val decoded = com.example.data.ai.AiEvidenceProvenance.fromJsonString(legacyJson)
        assertNotNull(decoded)
        assertEquals(EvidenceProvenanceStatus.GOOGLE_SEARCH_GROUNDED, decoded!!.provenanceStatus)
        val ref = decoded.externalReferences.single()
        assertEquals(EvidenceAccessLevel.FULL_TEXT_OPEN_ACCESS, ref.accessLevel)
        assertTrue(ref.accessLevel.isFullText)
        assertEquals(EvidenceFreshnessStatus.OUTDATED, ref.freshnessStatus)
        assertTrue(ref.freshnessStatus.isOutdatedLike)
        assertEquals(EvidenceAuthenticityStatus.UNVERIFIED, ref.authenticityStatus)
    }
}
