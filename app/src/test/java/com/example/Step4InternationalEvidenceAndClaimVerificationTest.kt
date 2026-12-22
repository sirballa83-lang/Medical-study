package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.ClaimVerificationStatus
import com.example.data.ai.ClinicalClaimVerifier
import com.example.data.ai.EvidenceAccessLevel
import com.example.data.ai.EvidenceAuthorityTier
import com.example.data.ai.EvidenceDocumentType
import com.example.data.ai.EvidenceFreshnessStatus
import com.example.data.ai.EvidenceHttpClient
import com.example.data.ai.EvidenceProvenanceResolver
import com.example.data.ai.EvidenceProvenanceStatus
import com.example.data.ai.EvidenceRetrievalMethod
import com.example.data.ai.ExternalEvidenceRetriever
import com.example.data.ai.GuidelineReferenceRegistry
import com.example.data.ai.GuidelineSourceTier
import com.example.data.ai.InternationalMedicalEvidenceRegistry
import com.example.data.ai.RetrievedEvidenceReference
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.SourceChunkEntity
import com.example.data.local.SourceDocumentEntity
import com.example.data.local.SourceLibraryRetriever
import com.example.data.model.SubjectTrack
import com.example.importer.VignetteValidator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Step4InternationalEvidenceAndClaimVerificationTest {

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

    private fun fixedRetriever(httpClient: EvidenceHttpClient): ExternalEvidenceRetriever =
        ExternalEvidenceRetriever(
            httpClient = httpClient,
            enableLiveNetwork = true,
            nowProvider = { 1_798_000_000_000L } // ~2026-12
        )

    @Test
    fun test1_retrieveOfficialInternationalGuideline_classifiesWhoTier1AndOpenAccess() = runTest {
        val epmcJson = """
            {
              "resultList": {
                "result": [
                  {
                    "title": "WHO Consolidated Guidelines on Tuberculosis: Module 4 Treatment",
                    "journalTitle": "World Health Organization",
                    "authorString": "World Health Organization",
                    "pubYear": "2025",
                    "firstPublicationDate": "2025-03-14",
                    "pmcid": "PMC1234567",
                    "pmid": "40000001",
                    "doi": "10.1000/who.tb.2025",
                    "isOpenAccess": "Y",
                    "abstractText": "For drug-susceptible pulmonary tuberculosis in adults, standard 6-month therapy is recommended. BPaLM is recommended for rifampin-resistant TB when eligible.",
                    "pubTypeList": {"pubType": ["Practice Guideline"]}
                  }
                ]
              }
            }
        """.trimIndent()

        val client = FakeHttpClient(
            mapOf(
                "ebi.ac.uk/europepmc" to Result.success(epmcJson),
                "esearch.fcgi" to Result.success("""{"esearchresult":{"idlist":[]}}""")
            )
        )
        val bundle = fixedRetriever(client).retrieveInternationalEvidence(
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            topicOrCase = "pulmonary tuberculosis treatment"
        )

        assertEquals(1, bundle.europePmcCount)
        val ref = bundle.references.first()
        assertEquals(EvidenceAuthorityTier.TIER_1_INTERNATIONAL_AUTHORITY, ref.authorityTier)
        assertEquals("WHO", ref.issuingOrganization)
        assertEquals(EvidenceDocumentType.PRIMARY_GUIDELINE, ref.documentType)
        assertEquals(EvidenceAccessLevel.ABSTRACT_ONLY, ref.accessLevel)
        assertTrue(ref.pmcOaAvailable)
        assertEquals("2025-03-14", ref.publicationDate)
        assertTrue(ref.sourceUrl.contains("PMC1234567"))
        assertFalse(bundle.isExternallyUnavailable)
    }

    @Test
    fun test2_specialtySpecificGuideline_ahaAccOutranksGeneralWhoOnStemi() {
        val whoGeneral = RetrievedEvidenceReference(
            officialTitle = "WHO Package of Essential Noncommunicable Disease Interventions",
            issuingOrganization = "WHO",
            specialty = "Global Health",
            publicationDate = "2024",
            sourceUrl = "https://www.who.int/publications/pen",
            documentType = EvidenceDocumentType.OPERATIONAL_HANDBOOK,
            retrievedPassage = "General cardiovascular risk management.",
            authorityTier = EvidenceAuthorityTier.TIER_1_INTERNATIONAL_AUTHORITY,
            accessLevel = EvidenceAccessLevel.ABSTRACT_ONLY,
            isOfficialDomain = true
        )
        val ahaStemi = RetrievedEvidenceReference(
            officialTitle = "2025 ACC/AHA/ACEP/NAEMSP/SCAI Guideline for Management of Patients With Acute Coronary Syndromes",
            issuingOrganization = "AHA",
            specialty = "Cardiology",
            publicationDate = "2025",
            sourceUrl = "https://www.ahajournals.org/acs-2025",
            documentType = EvidenceDocumentType.PRIMARY_GUIDELINE,
            retrievedPassage = "Primary PCI is recommended for STEMI within 90 minutes.",
            authorityTier = EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY,
            accessLevel = EvidenceAccessLevel.ABSTRACT_ONLY,
            isOfficialDomain = true
        )
        val ranked = InternationalMedicalEvidenceRegistry.rankRetrievedReferences(
            references = listOf(whoGeneral, ahaStemi),
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            topicOrCase = "acute STEMI primary PCI reperfusion"
        )
        assertEquals(ahaStemi.officialTitle, ranked.first().officialTitle)
    }

    @Test
    fun test3_pubMedIndexedReference_preservesMetadataOnlyHonesty() = runTest {
        val esearch = """{"esearchresult":{"idlist":["39876543"]}}"""
        val esummary = """
            {
              "result": {
                "uids": ["39876543"],
                "39876543": {
                  "title": "Systematic review of SGLT2 inhibitors in chronic kidney disease.",
                  "fulljournalname": "The Lancet",
                  "pubdate": "2024 Nov",
                  "epubdate": "2024 Oct 15",
                  "pubtype": ["Systematic Review", "Meta-Analysis"]
                }
              }
            }
        """.trimIndent()
        val client = FakeHttpClient(
            mapOf(
                "ebi.ac.uk/europepmc" to Result.success("""{"resultList":{"result":[]}}"""),
                "esearch.fcgi" to Result.success(esearch),
                "esummary.fcgi" to Result.success(esummary)
            )
        )
        val bundle = fixedRetriever(client).retrieveInternationalEvidence(
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            topicOrCase = "CKD SGLT2 inhibitor"
        )
        assertEquals(1, bundle.pubmedCount)
        val ref = bundle.references.single()
        assertEquals(EvidenceRetrievalMethod.PUBMED_EUTILS_API, ref.retrievalMethod)
        assertEquals(EvidenceDocumentType.SYSTEMATIC_REVIEW, ref.documentType)
        assertEquals(EvidenceAccessLevel.METADATA_ONLY, ref.accessLevel)
        assertEquals("PMID:39876543", ref.doiOrPmid)
        assertTrue(ref.sourceUrl == "https://pubmed.ncbi.nlm.nih.gov/39876543/")
        assertFalse(ref.hasRetrievedContent)
    }

    @Test
    fun test4_outdatedVsUpdatedGuideline_flagsUpdateAvailableAndOutdated() {
        val oldIdsa = RetrievedEvidenceReference(
            officialTitle = "IDSA Clinical Practice Guideline for Community-Acquired Pneumonia",
            issuingOrganization = "IDSA",
            publicationDate = "2018",
            documentType = EvidenceDocumentType.PRIMARY_GUIDELINE,
            authorityTier = EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY
        )
        val newIdsa = RetrievedEvidenceReference(
            officialTitle = "IDSA Updated Guideline for Community-Acquired Pneumonia",
            issuingOrganization = "IDSA",
            publicationDate = "2025",
            documentType = EvidenceDocumentType.PRIMARY_GUIDELINE,
            authorityTier = EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY
        )
        val veryOldGuideline = RetrievedEvidenceReference(
            officialTitle = "NICE Sepsis Guideline",
            issuingOrganization = "NICE",
            publicationDate = "2016",
            documentType = EvidenceDocumentType.PRIMARY_GUIDELINE,
            authorityTier = EvidenceAuthorityTier.TIER_3_EVIDENCE_BASED_GUIDELINE
        )
        val assessed = InternationalMedicalEvidenceRegistry.assessFreshnessAndVersion(
            listOf(oldIdsa, newIdsa, veryOldGuideline),
            currentYear = 2026
        )
        assertEquals(EvidenceFreshnessStatus.SUPERSEDED, assessed[0].freshnessStatus)
        assertEquals(newIdsa.officialTitle, assessed[0].supersededByTitle)
        assertEquals(EvidenceFreshnessStatus.CURRENT, assessed[1].freshnessStatus)
        assertEquals(EvidenceFreshnessStatus.POTENTIALLY_OUTDATED, assessed[2].freshnessStatus)
    }

    @Test
    fun test5_missingPublicationDate_explicitlyMarkedDateUnknown() {
        val undated = RetrievedEvidenceReference(
            officialTitle = "ESC Consensus Statement on Cardiogenic Shock",
            issuingOrganization = "ESC",
            publicationDate = "",
            lastUpdatedDate = "",
            authorityTier = EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY
        )
        val assessed = InternationalMedicalEvidenceRegistry.assessFreshnessAndVersion(listOf(undated))
        assertEquals(EvidenceFreshnessStatus.FRESHNESS_UNKNOWN, assessed.single().freshnessStatus)
        assertTrue(assessed.single().freshnessNote.contains("not available", ignoreCase = true))
    }

    @Test
    fun test6_unavailableFullText_yieldsSourceNotAccessibleNeverVerified() {
        val metadataOnly = RetrievedEvidenceReference(
            officialTitle = "KDIGO 2024 CKD Evaluation Guideline",
            issuingOrganization = "KDIGO",
            publicationDate = "2024",
            sourceUrl = "https://kdigo.org/ckd-2024",
            retrievedPassage = "",
            authorityTier = EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY,
            accessLevel = EvidenceAccessLevel.METADATA_ONLY
        )
        val summary = VignetteValidator.auditClaimSupport(
            generatedText = "Start SGLT2 inhibitor for CKD with eGFR >= 20 mL/min.",
            retrievedReferences = listOf(metadataOnly)
        )
        assertEquals(1, summary.notAccessibleCount)
        assertEquals(0, summary.supportedCount)
        assertEquals(ClaimVerificationStatus.SOURCE_NOT_ACCESSIBLE, summary.assessments.first().status)
        assertTrue(summary.assessments.first().sourceExists)
        assertFalse(summary.assessments.first().sourceRetrieved)
        assertTrue(summary.requiresClinicianReview)
    }

    @Test
    fun test7_conflictingGuidelineRecommendations_detectedAndUncertaintyPreserved() {
        val intl = RetrievedEvidenceReference(
            officialTitle = "IDSA Asthma Exacerbation Guidance",
            issuingOrganization = "IDSA",
            publicationDate = "2025",
            authorityTier = EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY,
            accessLevel = EvidenceAccessLevel.ABSTRACT_ONLY,
            retrievedPassage = "Routine empiric antibiotics are not recommended for acute asthma exacerbation without bacterial infection."
        )
        val local = RetrievedEvidenceReference(
            officialTitle = "Local Hospital Asthma Protocol",
            issuingOrganization = "Ethiopian MoH / STG",
            publicationDate = "2021",
            authorityTier = EvidenceAuthorityTier.TIER_6_LOCAL_NATIONAL,
            accessLevel = EvidenceAccessLevel.LOCAL_CHUNK,
            retrievedPassage = "Empiric antibiotics are recommended for severe asthma exacerbation with fever."
        )
        val conflicts = ClinicalClaimVerifier.detectGuidelineConflicts(listOf(intl, local))
        assertTrue("Expected conflict to be flagged", conflicts.isNotEmpty())
        val conflict = conflicts.first()
        assertTrue(conflict.divergenceReason.contains("local/national", ignoreCase = true))
        assertTrue(conflict.divergenceReason.contains("2025") || conflict.divergenceReason.contains("2021"))
        assertTrue(conflict.preservedUncertaintyNote.contains("Do not merge", ignoreCase = true))
    }

    @Test
    fun test8_unsupportedAndSnippetOnlyClaims_neverAutoSupported() {
        val snippetRef = RetrievedEvidenceReference(
            officialTitle = "AHA Stroke Snippet",
            issuingOrganization = "AHA",
            publicationDate = "2025",
            sourceUrl = "https://heart.org/stroke",
            authorityTier = EvidenceAuthorityTier.TIER_2_SPECIALTY_SOCIETY,
            retrievalMethod = EvidenceRetrievalMethod.GEMINI_GOOGLE_SEARCH_GROUNDING,
            accessLevel = EvidenceAccessLevel.SEARCH_SNIPPET_ONLY,
            retrievedPassage = "Alteplase dosing in acute ischemic stroke requires blood pressure control."
        )
        val summary = ClinicalClaimVerifier.assessOutput(
            generatedText = "Give alteplase 0.9 mg/kg IV for acute ischemic stroke with blood pressure control. Administer colchicine 0.5 mg twice daily for acute cholecystitis.",
            references = listOf(snippetRef)
        )
        assertEquals(0, summary.supportedCount)
        assertTrue(
            "Snippet-only or unrelated claims must not be SUPPORTED_BY_RETRIEVED_SOURCE",
            summary.assessments.none { it.status == ClaimVerificationStatus.SUPPORTED_BY_RETRIEVED_SOURCE }
        )
        assertTrue(summary.unsupportedCount >= 1 || summary.partiallySupportedCount >= 1)
    }

    @Test
    fun test9_externalSearchFailure_marksUnavailableAndPreservesPreviousEvidence() = runTest {
        val failingClient = FakeHttpClient(
            mapOf(
                "ebi.ac.uk/europepmc" to Result.failure(java.io.IOException("No internet")),
                "esearch.fcgi" to Result.failure(java.io.IOException("DNS failure"))
            )
        )
        val prev = RetrievedEvidenceReference(
            officialTitle = "Previously Retrieved WHO TB Guide",
            issuingOrganization = "WHO",
            publicationDate = "2024",
            authorityTier = EvidenceAuthorityTier.TIER_1_INTERNATIONAL_AUTHORITY,
            accessLevel = EvidenceAccessLevel.ABSTRACT_ONLY,
            retrievedPassage = "Previously cached WHO TB guidance."
        )
        val bundle = fixedRetriever(failingClient).retrieveInternationalEvidence(
            subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
            topicOrCase = "tuberculosis",
            previousReferences = listOf(prev)
        )
        assertTrue(bundle.isExternallyUnavailable)
        assertEquals(2, bundle.networkFailures.size)
        assertEquals(1, bundle.references.size)
        assertEquals(prev.officialTitle, bundle.references.first().officialTitle)
    }

    @Test
    fun test10_modelOnlyAndFallbackLabeling_neverClaimsExternallyVerified() {
        val modelOnly = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            usedFallbackModel = false,
            searchToolAttached = false,
            searchInvoked = false
        )
        assertEquals(EvidenceProvenanceStatus.MODEL_ONLY_NOT_EXTERNALLY_VERIFIED, modelOnly.provenanceStatus)
        assertTrue(modelOnly.notIndependentlyVerified)

        val fallback = EvidenceProvenanceResolver.resolve(
            primaryModelName = "gemini-4-hydrogen",
            usedFallbackModel = true,
            searchToolAttached = true,
            searchInvoked = true,
            groundingMetadataReturned = true,
            externalSources = listOf("Should be cleared — https://who.int")
        )
        assertEquals(EvidenceProvenanceStatus.FALLBACK_MODEL_VERIFICATION_REQUIRED, fallback.provenanceStatus)
        assertTrue(fallback.externalSources.isEmpty())
    }

    @Test
    fun test11_evidenceRoutingAcrossSpecialties_selectsAppropriateAuthorities() {
        val tbRefs = GuidelineReferenceRegistry.selectFor(SubjectTrack.INTERNAL_MEDICINE, "pulmonary tuberculosis").prioritizedReferences
        assertTrue(tbRefs.first().contains("WHO", ignoreCase = true))

        val acsRefs = GuidelineReferenceRegistry.selectFor(SubjectTrack.INTERNAL_MEDICINE, "acute coronary syndrome STEMI").prioritizedReferences
        assertTrue(acsRefs.first().contains("AHA") || acsRefs.first().contains("ACC"))

        val pedsRefs = GuidelineReferenceRegistry.selectFor(SubjectTrack.PEDIATRICS, "neonatal bronchiolitis").prioritizedReferences
        assertTrue(pedsRefs.first().contains("AAP") || pedsRefs.first().contains("Pediatrics"))

        val obRefs = GuidelineReferenceRegistry.selectFor(SubjectTrack.GYNOBS, "postpartum hemorrhage").prioritizedReferences
        assertTrue(obRefs.first().contains("ACOG") || obRefs.first().contains("RCOG") || obRefs.first().contains("FIGO"))
    }

    @Test
    fun test12_existingLocalLibraryFunctionalityPreserved_andRanksInternationalFirstOnTie() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            db.sourceDocumentDao().insert(SourceDocumentEntity("s_local", "Ethiopian_STG_2021.pdf", "application/pdf", 100, "/tmp/local.pdf", 1000L))
            db.sourceDocumentDao().insert(SourceDocumentEntity("s_who", "WHO_Sepsis_2024.pdf", "application/pdf", 100, "/tmp/who.pdf", 1000L))
            db.sourceChunkDao().insertAll(
                listOf(
                    SourceChunkEntity(sourceId = "s_local", pageNumber = 12, chunkIndex = 0, text = "Septic shock lactate and vasopressor titration."),
                    SourceChunkEntity(sourceId = "s_who", pageNumber = 4, chunkIndex = 0, text = "Septic shock lactate and vasopressor titration.")
                )
            )
            val result = SourceLibraryRetriever.fromDatabase(db).retrieveForQuestion("septic shock lactate vasopressor", topLimit = 2)
            assertTrue(result.libraryHasIndexedChunks)
            assertEquals(2, result.chunks.size)
            assertEquals("WHO_Sepsis_2024.pdf", result.chunks.first().sourceName)
            assertNotNull(result.chunks.first().text)
        } finally {
            db.close()
        }
    }
}
