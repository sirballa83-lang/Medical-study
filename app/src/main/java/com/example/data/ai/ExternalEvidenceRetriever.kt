package com.example.data.ai

import com.example.data.model.QuestionIntent
import com.example.data.model.SubjectTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

interface EvidenceHttpClient {
    suspend fun get(url: String, timeoutMs: Int = 6_000): String
}

class DefaultEvidenceHttpClient : EvidenceHttpClient {
    override suspend fun get(url: String, timeoutMs: Int): String = withContext(Dispatchers.IO) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Accept", "application/json, text/xml;q=0.9")
            setRequestProperty("User-Agent", "MedMasteryPro/1.0 (Clinical Education App)")
        }
        try {
            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { br -> br.readText() } }
                .orEmpty()
            if (statusCode !in 200..299) {
                throw IllegalStateException("HTTP $statusCode from $url")
            }
            body
        } finally {
            connection.disconnect()
        }
    }
}

data class ExternalEvidenceBundle(
    val queryUsed: String = "",
    val references: List<RetrievedEvidenceReference> = emptyList(),
    val pubmedCount: Int = 0,
    val europePmcCount: Int = 0,
    val fullTextCount: Int = 0,
    val abstractOnlyCount: Int = 0,
    val groundingCount: Int = 0,
    val localLibraryCount: Int = 0,
    val rejectedUnverifiedCount: Int = 0,
    val networkFailures: List<String> = emptyList(),
    val conflicts: List<GuidelineConflict> = emptyList(),
    val isExternallyUnavailable: Boolean = false,
    val snippetOnlyPresent: Boolean = false,
    val freshnessWarnings: List<String> = emptyList(),
    val isFromCache: Boolean = false
) {
    val hasAccessibleExternalEvidence: Boolean
        get() = references.any {
            it.retrievalMethod != EvidenceRetrievalMethod.LOCAL_INDEXED_LIBRARY &&
                it.retrievalMethod != EvidenceRetrievalMethod.MODEL_ONLY &&
                it.retrievalMethod != EvidenceRetrievalMethod.UNAVAILABLE &&
                it.authenticityStatus != EvidenceAuthenticityStatus.REJECTED_SUSPECTED_FABRICATION
        }

    fun formatForPrompt(maxRefs: Int = 6): String {
        val usableRefs = references.filter {
            it.authenticityStatus != EvidenceAuthenticityStatus.REJECTED_SUSPECTED_FABRICATION
        }
        if (usableRefs.isEmpty() && networkFailures.isEmpty()) return ""
        return buildString {
            append("RETRIEVED INTERNATIONAL MEDICAL EVIDENCE (PRIORITIZED BY AUTHORITY, SPECIALTY RELEVANCE, AUTHENTICITY & ACCESS DEPTH):\n")
            if (usableRefs.isEmpty()) {
                append("- External retrieval unavailable (${networkFailures.joinToString("; ").ifBlank { "no response" }}). Do NOT fabricate citations, URLs, years, or guideline quotes.\n")
            } else {
                usableRefs.take(maxRefs).forEachIndexed { idx, ref ->
                    append(idx + 1).append(". ")
                    append('[').append(ref.authorityTier.shortLabel)
                    append(" | ").append(ref.documentType.label)
                    append(" | ").append(ref.accessLevel.label)
                    append(" | ").append(ref.authenticityStatus.label).append("] ")
                    append(ref.officialTitle)
                    if (ref.issuingOrganization.isNotBlank()) append(" — ").append(ref.issuingOrganization)
                    val dateStr = ref.lastUpdatedDate.ifBlank { ref.publicationDate }.ifBlank { "date unknown" }
                    append(" (").append(dateStr).append(")")
                    if (ref.doiOrPmid.isNotBlank()) append(" [").append(ref.doiOrPmid).append("]")
                    if (ref.pageOrSectionNumber.isNotBlank()) append(" · ").append(ref.pageOrSectionNumber)
                    if (ref.sourceUrl.isNotBlank()) append("\n   URL: ").append(ref.sourceUrl)
                    if (ref.freshnessStatus.needsCurrencyWarning || ref.freshnessStatus.isUnknown) {
                        append("\n   CURRENCY NOTE (").append(ref.freshnessStatus.label).append("): ").append(ref.freshnessNote)
                    }
                    if (ref.retrievedPassage.isNotBlank()) {
                        append("\n   Retrieved excerpt: ").append(ref.retrievedPassage.take(550))
                    } else {
                        append("\n   Retrieved excerpt: NOT ACCESSIBLE (metadata only — do not claim full review)")
                    }
                    append('\n')
                }
            }
            if (rejectedUnverifiedCount > 0) {
                append("\nNOTE: ").append(rejectedUnverifiedCount)
                    .append(" unverified/fabricated citation(s) were rejected and must NOT be cited.\n")
            }
            if (conflicts.isNotEmpty()) {
                append("\nCONFLICTING GUIDANCE DETECTED:\n")
                conflicts.forEach { append("- ").append(it.toDisplayText()).append('\n') }
            }
            append("EVIDENCE HONESTY RULE: If an entry says 'Search snippet only', 'Abstract only', or 'Metadata only', do NOT claim you reviewed the full guideline.")
        }
    }

    fun toSummaryLine(): String {
        val parts = buildList {
            if (fullTextCount > 0) add("Full text: $fullTextCount")
            if (abstractOnlyCount > 0) add("Abstract only: $abstractOnlyCount")
            if (pubmedCount > 0) add("PubMed: $pubmedCount")
            if (europePmcCount > 0) add("Europe PMC: $europePmcCount")
            if (groundingCount > 0) add("Search snippets: $groundingCount")
            if (localLibraryCount > 0) add("Local library: $localLibraryCount")
            if (rejectedUnverifiedCount > 0) add("Rejected unverified: $rejectedUnverifiedCount")
            if (isExternallyUnavailable) add("External retrieval unavailable")
            if (conflicts.isNotEmpty()) add("${conflicts.size} conflict(s)")
            if (isFromCache) add("Cached")
        }
        return parts.joinToString(" · ").ifBlank { "No external references retrieved" }
    }
}

class ExternalEvidenceRetriever(
    private val httpClient: EvidenceHttpClient = DefaultEvidenceHttpClient(),
    private val enableLiveNetwork: Boolean = true,
    private val enableFullTextXmlFetch: Boolean = true,
    private val enablePubMedAbstractFetch: Boolean = true,
    private val enablePmcOaCheck: Boolean = true,
    private val cacheTtlMs: Long = 10 * 60 * 1000L,
    private val maxCacheEntries: Int = 32,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {
    private data class CachedEntry(
        val timestampMs: Long,
        val bundle: ExternalEvidenceBundle
    )

    private val queryCache = LinkedHashMap<String, CachedEntry>(16, 0.75f, true)

    fun clearCache() {
        synchronized(queryCache) { queryCache.clear() }
    }

    private fun todayIso(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowProvider()))

    private fun currentYear(): Int =
        SimpleDateFormat("yyyy", Locale.US).format(Date(nowProvider())).toIntOrNull() ?: 2026

    fun buildTargetedQuery(
        subjectTrack: SubjectTrack,
        topicOrCase: String,
        intent: QuestionIntent = QuestionIntent.UNSPECIFIED
    ): String {
        val cleaned = topicOrCase
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(140)
        val lower = cleaned.lowercase(Locale.US)
        val specialtyHint = when {
            listOf("tb", "tuberculosis", "xpert", "afb", "rifamp").any { it in lower } ->
                "(WHO OR IDSA OR ATS OR guideline)"
            listOf("stemi", "nstemi", "acs", "coronary", "heart failure", "atrial fibrillation").any { it in lower } ->
                "(AHA OR ACC OR ESC OR guideline)"
            listOf("pph", "postpartum", "eclampsia", "preeclampsia", "obstetric").any { it in lower } ||
                subjectTrack == SubjectTrack.GYNOBS ->
                "(ACOG OR RCOG OR FIGO OR WHO OR guideline)"
            listOf("pediatric", "neonate", "neonatal", "infant", "child", "bronchiolitis", "croup").any { it in lower } ||
                subjectTrack == SubjectTrack.PEDIATRICS ->
                "(AAP OR WHO OR pediatric OR guideline)"
            listOf("sepsis", "septic shock").any { it in lower } ->
                "(Surviving Sepsis OR WHO OR guideline)"
            listOf("aki", "ckd", "glomerul", "dialysis").any { it in lower } ->
                "(KDIGO OR NICE OR guideline)"
            listOf("copd", "asthma", "pneumonia").any { it in lower } ->
                "(GOLD OR GINA OR ATS OR IDSA OR ERS OR guideline)"
            listOf("dka", "diabetes", "thyroid", "adrenal").any { it in lower } ->
                "(ADA OR Endocrine Society OR guideline)"
            listOf("hepatitis", "cirrhosis", "variceal", "ascites").any { it in lower } ->
                "(AASLD OR EASL OR ACG OR AGA OR WHO OR guideline)"
            listOf("anemia", "leukemia", "lymphoma", "sickle", "myeloma", "carcinoma", "cancer").any { it in lower } ->
                "(ASH OR ASCO OR ESMO OR NCCN OR guideline)"
            listOf("trauma", "atls", "burn", "fracture").any { it in lower } ||
                subjectTrack == SubjectTrack.SURGERY ->
                "(ACS OR ATLS OR WSES OR surgical guideline)"
            intent == QuestionIntent.DIAGNOSIS || intent == QuestionIntent.INVESTIGATION ->
                "(NICE OR SIGN OR Cochrane OR guideline OR systematic review)"
            else -> "(NICE OR Cochrane OR guideline OR systematic review)"
        }
        return "$cleaned $specialtyHint"
    }

    /**
     * Single-attempt live retrieval from free official public biomedical APIs:
     * - Europe PMC REST API + fullTextXML for eligible open-access PMC articles
     * - NCBI PMC OA utility check for open-access availability
     * - NCBI PubMed E-utilities (esearch, esummary, efetch for abstracts)
     * Uses an in-memory TTL cache to avoid duplicate calls for the same clinical question.
     * Never scrapes websites, never bypasses paywalls, never retries indefinitely.
     */
    suspend fun retrieveInternationalEvidence(
        subjectTrack: SubjectTrack,
        topicOrCase: String,
        intent: QuestionIntent = QuestionIntent.UNSPECIFIED,
        maxPerSource: Int = 3,
        additionalGroundingSources: List<String> = emptyList(),
        localReferences: List<RetrievedEvidenceReference> = emptyList(),
        previousReferences: List<RetrievedEvidenceReference> = emptyList(),
        bypassCache: Boolean = false
    ): ExternalEvidenceBundle {
        val retrievalDate = todayIso()
        val query = buildTargetedQuery(subjectTrack, topicOrCase, intent)
        val cacheKey = "${subjectTrack.id}|${intent.name}|${topicOrCase.trim().lowercase(Locale.US).take(160)}|$maxPerSource"
        val canUseCache = !bypassCache &&
            additionalGroundingSources.isEmpty() &&
            localReferences.isEmpty() &&
            previousReferences.isEmpty()

        if (canUseCache) {
            val now = nowProvider()
            val hit = synchronized(queryCache) {
                queryCache[cacheKey]?.takeIf { now - it.timestampMs <= cacheTtlMs }?.bundle
            }
            if (hit != null) return hit.copy(isFromCache = true)
        }

        val collected = mutableListOf<RetrievedEvidenceReference>()
        val failures = mutableListOf<String>()
        var pubmedCount = 0
        var europePmcCount = 0

        if (enableLiveNetwork && topicOrCase.trim().length >= 3) {
            val detectedSpecialty = InternationalMedicalEvidenceRegistry.detectPrimarySpecialty(subjectTrack, topicOrCase)

            // 1. Europe PMC REST API (metadata + abstract + optional fullTextXML for open-access PMCIDs)
            try {
                val epmcRefs = fetchFromEuropePmc(
                    query = query,
                    topicOrCase = topicOrCase,
                    specialty = detectedSpecialty,
                    retrievalDate = retrievalDate,
                    pageSize = maxPerSource,
                    failures = failures
                )
                europePmcCount = epmcRefs.size
                collected.addAll(epmcRefs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures.add("Europe PMC unavailable: ${e.message?.take(80) ?: "network error"}")
            }

            // 2. NCBI E-utilities / PubMed API (esearch + esummary + efetch abstract XML)
            try {
                val pubmedRefs = fetchFromPubMed(
                    query = query,
                    specialty = detectedSpecialty,
                    retrievalDate = retrievalDate,
                    maxResults = maxPerSource,
                    failures = failures
                )
                pubmedCount = pubmedRefs.size
                collected.addAll(pubmedRefs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures.add("PubMed unavailable: ${e.message?.take(80) ?: "network error"}")
            }
        } else if (!enableLiveNetwork) {
            failures.add("Live public API retrieval disabled")
        }

        // 3. Enrich any Gemini Google Search grounding snippets/URLs
        val groundingRefs = enrichSearchGroundingSources(
            rawSources = additionalGroundingSources,
            subjectTrack = subjectTrack,
            topicOrCase = topicOrCase,
            retrievalDate = retrievalDate
        )
        collected.addAll(groundingRefs)

        // 4. Preserve local library & previously retrieved evidence if supplied
        collected.addAll(localReferences)
        if (collected.isEmpty() && previousReferences.isNotEmpty()) {
            collected.addAll(previousReferences)
        }

        val deduped = deduplicateReferences(collected)
        val authenticated = deduped.map { InternationalMedicalEvidenceRegistry.verifySourceAuthenticity(it) }
        val freshnessEvaluated = InternationalMedicalEvidenceRegistry.assessFreshnessAndVersion(
            references = authenticated,
            currentYear = currentYear()
        )
        val ranked = InternationalMedicalEvidenceRegistry.rankRetrievedReferences(
            references = freshnessEvaluated,
            subjectTrack = subjectTrack,
            topicOrCase = topicOrCase
        )
        val conflicts = ClinicalClaimVerifier.detectGuidelineConflicts(ranked)
        val freshnessWarnings = ranked
            .filter { it.freshnessStatus.needsCurrencyWarning || it.freshnessStatus.isUnknown }
            .map { "${it.officialTitle}: ${it.freshnessNote}" }

        val externalAttemptsSucceeded = pubmedCount > 0 || europePmcCount > 0 || groundingRefs.isNotEmpty()
        val unavailable = enableLiveNetwork && !externalAttemptsSucceeded && failures.isNotEmpty()
        val bundle = ExternalEvidenceBundle(
            queryUsed = query,
            references = ranked,
            pubmedCount = pubmedCount,
            europePmcCount = europePmcCount,
            fullTextCount = ranked.count { it.accessLevel.isFullText },
            abstractOnlyCount = ranked.count { it.accessLevel == EvidenceAccessLevel.ABSTRACT_ONLY },
            groundingCount = groundingRefs.size,
            localLibraryCount = localReferences.size,
            rejectedUnverifiedCount = ranked.count {
                it.authenticityStatus == EvidenceAuthenticityStatus.REJECTED_SUSPECTED_FABRICATION
            },
            networkFailures = failures.distinct(),
            conflicts = conflicts,
            isExternallyUnavailable = unavailable,
            snippetOnlyPresent = ranked.any { it.accessLevel == EvidenceAccessLevel.SEARCH_SNIPPET_ONLY },
            freshnessWarnings = freshnessWarnings
        )

        if (canUseCache && externalAttemptsSucceeded) {
            synchronized(queryCache) {
                queryCache[cacheKey] = CachedEntry(nowProvider(), bundle)
                while (queryCache.size > maxCacheEntries) {
                    val firstKey = queryCache.keys.firstOrNull() ?: break
                    queryCache.remove(firstKey)
                }
            }
        }
        return bundle
    }

    internal suspend fun fetchFromEuropePmc(
        query: String,
        topicOrCase: String,
        specialty: String,
        retrievalDate: String,
        pageSize: Int = 3,
        failures: MutableList<String> = mutableListOf()
    ): List<RetrievedEvidenceReference> {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val url = "https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=$encoded&format=json&resultType=core&pageSize=$pageSize"
        val body = httpClient.get(url)
        val parsed = parseEuropePmcResponse(body, specialty, retrievalDate)
        if (!enableFullTextXmlFetch && !enablePmcOaCheck) return parsed

        // Attempt open-access full-text XML enrichment for top 1 eligible PMCID only to keep mobile latency low.
        var fullTextAttempts = 0
        return parsed.map { ref ->
            val pmcid = extractPmcId(ref.doiOrPmid)
            if (pmcid.isNullOrBlank() || !ref.pmcOaAvailable || fullTextAttempts >= 1) {
                ref
            } else {
                fullTextAttempts++
                val oaConfirmed = if (enablePmcOaCheck) {
                    runCatching { checkPmcOaAvailability(pmcid) }.getOrDefault(false)
                } else {
                    true
                }
                if (!enableFullTextXmlFetch) {
                    ref.copy(pmcOaAvailable = ref.pmcOaAvailable || oaConfirmed)
                } else {
                    try {
                        val xmlUrl = "https://www.ebi.ac.uk/europepmc/webservices/rest/$pmcid/fullTextXML"
                        val xml = httpClient.get(xmlUrl)
                        val extracted = extractRelevantPassageFromFullTextXml(xml, topicOrCase)
                        if (extracted != null) {
                            val accessLevel = if (ref.documentType == EvidenceDocumentType.PRIMARY_GUIDELINE ||
                                ref.documentType == EvidenceDocumentType.OPERATIONAL_HANDBOOK
                            ) {
                                EvidenceAccessLevel.FULL_GUIDELINE_RETRIEVED
                            } else {
                                EvidenceAccessLevel.FULL_ARTICLE_RETRIEVED
                            }
                            ref.copy(
                                retrievedPassage = extracted.passage,
                                pageOrSectionNumber = extracted.sectionHeading,
                                accessLevel = accessLevel,
                                fullTextEndpointUsed = true,
                                pmcOaAvailable = ref.pmcOaAvailable || oaConfirmed
                            )
                        } else {
                            ref.copy(pmcOaAvailable = ref.pmcOaAvailable || oaConfirmed)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failures.add("Europe PMC fullTextXML unavailable for $pmcid: ${e.message?.take(60) ?: "error"}")
                        ref.copy(pmcOaAvailable = ref.pmcOaAvailable || oaConfirmed)
                    }
                }
            }
        }
    }

    internal suspend fun checkPmcOaAvailability(pmcid: String): Boolean {
        val cleanId = pmcid.trim().uppercase(Locale.US)
        if (!Regex("""^PMC\d+$""").matches(cleanId)) return false
        val url = "https://www.ncbi.nlm.nih.gov/pmc/utils/oa/oa.fcgi?id=$cleanId"
        val xml = httpClient.get(url)
        return xml.contains("<link ", ignoreCase = true) && !xml.contains("error code=", ignoreCase = true)
    }

    internal data class ExtractedXmlSection(
        val sectionHeading: String,
        val passage: String
    )

    /**
     * Safe regex-based extractor for Europe PMC JATS full-text XML (avoids DOM/SAX XXE risks).
     * Pulls only the highest-relevance section/paragraphs matching topic keywords.
     */
    internal fun extractRelevantPassageFromFullTextXml(
        xml: String,
        topicOrCase: String,
        maxChars: Int = 1400
    ): ExtractedXmlSection? {
        if (xml.isBlank() || !xml.contains("<body", ignoreCase = true)) return null
        val topicTokens = Regex("""[a-z]{3,}""")
            .findAll(topicOrCase.lowercase(Locale.US))
            .map { it.value }
            .filter { it !in setOf("the", "and", "for", "with", "patient", "management", "treatment", "case") }
            .toSet()

        val secRegex = Regex("""<sec\b[^>]*>(.*?)</sec>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val titleRegex = Regex("""<title\b[^>]*>(.*?)</title>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val pRegex = Regex("""<p\b[^>]*>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

        val candidates = secRegex.findAll(xml).mapNotNull { match ->
            val secBody = match.groupValues[1]
            val heading = titleRegex.find(secBody)?.groupValues?.get(1)
                ?.let { stripXmlTags(it) }
                .orEmpty()
            val text = pRegex.findAll(secBody)
                .map { stripXmlTags(it.groupValues[1]) }
                .filter { it.length >= 25 }
                .joinToString(" ")
                .trim()
            if (text.length < 40) return@mapNotNull null
            val lower = "$heading $text".lowercase(Locale.US)
            val hits = topicTokens.count { lower.contains(it) }
            val sectionBonus = if (listOf("recommend", "management", "treatment", "guideline", "result", "conclusion").any { heading.lowercase(Locale.US).contains(it) }) 2 else 0
            Triple(hits + sectionBonus, heading.ifBlank { "Full-text section" }, text.take(maxChars))
        }.toList()

        val best = candidates.maxByOrNull { it.first }
        if (best != null) {
            return ExtractedXmlSection(sectionHeading = best.second, passage = best.third)
        }
        val bodyMatch = Regex("""<body\b[^>]*>(.*?)</body>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(xml)
        val fallbackParagraphs = bodyMatch?.groupValues?.get(1)?.let { body ->
            pRegex.findAll(body)
                .map { stripXmlTags(it.groupValues[1]) }
                .filter { it.length >= 25 }
                .joinToString(" ")
                .trim()
        }.orEmpty()
        if (fallbackParagraphs.length < 40) return null
        return ExtractedXmlSection(sectionHeading = "Full-text body excerpt", passage = fallbackParagraphs.take(maxChars))
    }

    internal fun parseEuropePmcResponse(
        rawJson: String,
        specialty: String,
        retrievalDate: String
    ): List<RetrievedEvidenceReference> {
        val root = JSONObject(rawJson)
        val results = root.optJSONObject("resultList")?.optJSONArray("result") ?: return emptyList()
        return buildList {
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val title = obj.optString("title").replace(Regex("<[^>]+>"), "").trim()
                if (title.isEmpty()) continue
                val journal = obj.optString("journalTitle").trim()
                val authorString = obj.optString("authorString").trim()
                val pubYear = obj.optString("pubYear").trim()
                val firstPubDate = obj.optString("firstPublicationDate").trim().ifBlank { pubYear }
                val pmid = obj.optString("pmid").trim()
                val pmcid = obj.optString("pmcid").trim()
                val doi = obj.optString("doi").trim()
                val abstractText = obj.optString("abstractText").replace(Regex("<[^>]+>"), "").trim()
                val isOpenAccess = obj.optString("isOpenAccess").equals("Y", ignoreCase = true)
                val pubTypes = parsePubTypes(obj.optJSONObject("pubTypeList")?.optJSONArray("pubType"))

                val sourceUrl = when {
                    pmcid.isNotBlank() -> "https://europepmc.org/article/PMC/$pmcid"
                    pmid.isNotBlank() -> "https://pubmed.ncbi.nlm.nih.gov/$pmid/"
                    doi.isNotBlank() -> "https://doi.org/$doi"
                    else -> "https://europepmc.org/"
                }
                val profile = InternationalMedicalEvidenceRegistry.matchProfile("$title $journal $authorString", sourceUrl)
                val tier = profile?.tier ?: EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH
                val org = profile?.organization ?: journal.ifBlank { "Europe PMC indexed journal" }
                val docType = when {
                    pubTypes.any { it.contains("practice guideline", true) || it.contains("guideline", true) } ->
                        EvidenceDocumentType.PRIMARY_GUIDELINE
                    pubTypes.any { it.contains("systematic review", true) || it.contains("meta-analysis", true) } ->
                        EvidenceDocumentType.SYSTEMATIC_REVIEW
                    else -> InternationalMedicalEvidenceRegistry.classifyDocumentType(title, abstractText, tier)
                }
                // IMPORTANT: An abstract MUST be labeled ABSTRACT_ONLY — never FULL_GUIDELINE_RETRIEVED or FULL_ARTICLE_RETRIEVED
                // until fullTextXML is actually fetched and extracted.
                val accessLevel = when {
                    abstractText.isNotBlank() -> EvidenceAccessLevel.ABSTRACT_ONLY
                    else -> EvidenceAccessLevel.METADATA_ONLY
                }
                val idTag = buildList {
                    if (pmid.isNotBlank()) add("PMID:$pmid")
                    if (pmcid.isNotBlank()) add(pmcid)
                    if (doi.isNotBlank()) add("DOI:$doi")
                }.joinToString(", ")

                add(
                    InternationalMedicalEvidenceRegistry.verifySourceAuthenticity(
                        RetrievedEvidenceReference(
                            officialTitle = title,
                            issuingOrganization = org,
                            specialty = profile?.specialtyHint ?: specialty,
                            publicationDate = firstPubDate,
                            lastUpdatedDate = pubYear.takeIf { it.isNotBlank() && firstPubDate.isBlank() }.orEmpty(),
                            sourceUrl = sourceUrl,
                            retrievalDate = retrievalDate,
                            documentType = docType,
                            retrievedPassage = abstractText.take(1200),
                            authorityTier = tier,
                            retrievalMethod = EvidenceRetrievalMethod.EUROPE_PMC_API,
                            accessLevel = accessLevel,
                            doiOrPmid = idTag,
                            pmcOaAvailable = isOpenAccess && pmcid.isNotBlank(),
                            isOfficialDomain = InternationalMedicalEvidenceRegistry.isOfficialMedicalDomain(sourceUrl)
                        )
                    )
                )
            }
        }
    }

    internal suspend fun fetchFromPubMed(
        query: String,
        specialty: String,
        retrievalDate: String,
        maxResults: Int = 3,
        failures: MutableList<String> = mutableListOf()
    ): List<RetrievedEvidenceReference> {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val esearchUrl = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esearch.fcgi?db=pubmed&retmode=json&sort=relevance&retmax=$maxResults&term=$encoded"
        val searchJson = httpClient.get(esearchUrl)
        val pmids = parsePubMedSearchIds(searchJson)
        if (pmids.isEmpty()) return emptyList()

        val idCsv = pmids.joinToString(",")
        val esummaryUrl = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esummary.fcgi?db=pubmed&retmode=json&id=$idCsv"
        val summaryJson = httpClient.get(esummaryUrl)
        val baseRefs = parsePubMedSummaryResponse(summaryJson, pmids, specialty, retrievalDate)

        if (!enablePubMedAbstractFetch) return baseRefs
        val abstractsByPmid = try {
            val efetchUrl = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/efetch.fcgi?db=pubmed&retmode=xml&id=$idCsv"
            val xml = httpClient.get(efetchUrl)
            parsePubMedEfetchAbstracts(xml)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failures.add("PubMed efetch abstracts unavailable: ${e.message?.take(60) ?: "error"}")
            emptyMap()
        }

        return baseRefs.map { ref ->
            val pmid = ref.doiOrPmid.removePrefix("PMID:").substringBefore(",").trim()
            val abstractText = abstractsByPmid[pmid].orEmpty()
            if (abstractText.isNotBlank()) {
                ref.copy(
                    retrievedPassage = abstractText.take(1200),
                    accessLevel = EvidenceAccessLevel.ABSTRACT_ONLY
                )
            } else {
                ref // Remain honestly METADATA_ONLY when PubMed has no abstract text
            }
        }
    }

    internal fun parsePubMedEfetchAbstracts(xml: String): Map<String, String> {
        if (xml.isBlank()) return emptyMap()
        val articleRegex = Regex("""<PubmedArticle\b[^>]*>(.*?)</PubmedArticle>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val pmidRegex = Regex("""<PMID\b[^>]*>(\d+)</PMID>""", RegexOption.IGNORE_CASE)
        val absRegex = Regex("""<AbstractText\b[^>]*>(.*?)</AbstractText>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val map = linkedMapOf<String, String>()
        for (match in articleRegex.findAll(xml)) {
            val block = match.groupValues[1]
            val pmid = pmidRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty()
            if (pmid.isEmpty()) continue
            val abstractText = absRegex.findAll(block)
                .map { stripXmlTags(it.groupValues[1]) }
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .trim()
            if (abstractText.isNotEmpty()) {
                map[pmid] = abstractText
            }
        }
        return map
    }

    internal fun parsePubMedSearchIds(rawJson: String): List<String> {
        val idList = JSONObject(rawJson)
            .optJSONObject("esearchresult")
            ?.optJSONArray("idlist") ?: return emptyList()
        return buildList {
            for (i in 0 until idList.length()) {
                val id = idList.optString(i).trim()
                if (id.isNotEmpty() && id.all { it.isDigit() }) add(id)
            }
        }
    }

    internal fun parsePubMedSummaryResponse(
        rawJson: String,
        pmids: List<String>,
        specialty: String,
        retrievalDate: String
    ): List<RetrievedEvidenceReference> {
        val resultObj = JSONObject(rawJson).optJSONObject("result") ?: return emptyList()
        return buildList {
            for (pmid in pmids) {
                val item = resultObj.optJSONObject(pmid) ?: continue
                val title = item.optString("title").replace(Regex("<[^>]+>"), "").trim().trimEnd('.')
                if (title.isEmpty()) continue
                val journal = item.optString("fulljournalname").ifBlank { item.optString("source") }.trim()
                val pubDate = item.optString("pubdate").trim()
                val epubDate = item.optString("epubdate").trim()
                val sourceUrl = "https://pubmed.ncbi.nlm.nih.gov/$pmid/"
                val pubTypes = buildList {
                    val arr = item.optJSONArray("pubtype")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                        }
                    }
                }
                val profile = InternationalMedicalEvidenceRegistry.matchProfile("$title $journal", sourceUrl)
                val tier = profile?.tier ?: EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH
                val org = profile?.organization ?: journal.ifBlank { "PubMed indexed journal" }
                val docType = when {
                    pubTypes.any { it.contains("practice guideline", true) || it.contains("guideline", true) } ->
                        EvidenceDocumentType.PRIMARY_GUIDELINE
                    pubTypes.any { it.contains("systematic review", true) || it.contains("meta-analysis", true) } ->
                        EvidenceDocumentType.SYSTEMATIC_REVIEW
                    else -> InternationalMedicalEvidenceRegistry.classifyDocumentType(title, journal, tier)
                }

                add(
                    InternationalMedicalEvidenceRegistry.verifySourceAuthenticity(
                        RetrievedEvidenceReference(
                            officialTitle = title,
                            issuingOrganization = org,
                            specialty = profile?.specialtyHint ?: specialty,
                            publicationDate = pubDate,
                            lastUpdatedDate = epubDate.takeIf { it.isNotBlank() && it != pubDate }.orEmpty(),
                            sourceUrl = sourceUrl,
                            retrievalDate = retrievalDate,
                            documentType = docType,
                            retrievedPassage = "", // esummary returns metadata only — abstract filled only if efetch succeeds
                            authorityTier = tier,
                            retrievalMethod = EvidenceRetrievalMethod.PUBMED_EUTILS_API,
                            accessLevel = EvidenceAccessLevel.METADATA_ONLY,
                            doiOrPmid = "PMID:$pmid",
                            isOfficialDomain = false
                        )
                    )
                )
            }
        }
    }

    /**
     * Converts raw Gemini Google Search grounding strings ("Title — https://url" or "Title — https://url | Snippet: ...")
     * into structured references explicitly marked as SEARCH_SNIPPET_ONLY so the app never claims full-guideline review.
     */
    fun enrichSearchGroundingSources(
        rawSources: List<String>,
        subjectTrack: SubjectTrack,
        topicOrCase: String,
        retrievalDate: String = todayIso()
    ): List<RetrievedEvidenceReference> {
        val defaultSpecialty = InternationalMedicalEvidenceRegistry.detectPrimarySpecialty(subjectTrack, topicOrCase)
        return rawSources.mapNotNull { raw ->
            val clean = raw.trim()
            if (clean.isEmpty()) return@mapNotNull null

            val snippetPart = if (clean.contains("| Snippet:", ignoreCase = true)) {
                clean.substringAfter("| Snippet:", "").trim()
            } else {
                ""
            }
            val head = clean.substringBefore("| Snippet:").trim()
            val urlMatch = Regex("""https?://\S+""").find(head)
            val url = urlMatch?.value?.trimEnd('.', ',', ';', ')').orEmpty()
            val title = head
                .replace(url, "")
                .replace("—", "")
                .trim()
                .trimEnd('-', '—', ':')
                .ifBlank { InternationalMedicalEvidenceRegistry.extractHost(url).ifBlank { head } }

            val profile = InternationalMedicalEvidenceRegistry.matchProfile("$title $snippetPart", url)
            val tier = profile?.tier ?: EvidenceAuthorityTier.TIER_4_HIGH_QUALITY_RESEARCH
            val org = profile?.organization ?: InternationalMedicalEvidenceRegistry.extractHost(url)
            val inferredYear = RetrievedEvidenceReference.extractYear(title)
                ?: RetrievedEvidenceReference.extractYear(snippetPart)
            val docType = InternationalMedicalEvidenceRegistry.classifyDocumentType(title, snippetPart, tier)
            val accessLevel = if (snippetPart.isNotBlank()) {
                EvidenceAccessLevel.SEARCH_SNIPPET_ONLY
            } else {
                EvidenceAccessLevel.METADATA_ONLY
            }

            InternationalMedicalEvidenceRegistry.verifySourceAuthenticity(
                RetrievedEvidenceReference(
                    officialTitle = title,
                    issuingOrganization = org,
                    specialty = profile?.specialtyHint ?: defaultSpecialty,
                    publicationDate = inferredYear?.toString().orEmpty(),
                    sourceUrl = url,
                    retrievalDate = retrievalDate,
                    documentType = docType,
                    retrievedPassage = snippetPart,
                    authorityTier = tier,
                    retrievalMethod = EvidenceRetrievalMethod.GEMINI_GOOGLE_SEARCH_GROUNDING,
                    accessLevel = accessLevel,
                    isOfficialDomain = InternationalMedicalEvidenceRegistry.isOfficialMedicalDomain(url)
                )
            )
        }
    }

    private fun extractPmcId(idTag: String): String? =
        Regex("""PMC\d+""", RegexOption.IGNORE_CASE).find(idTag)?.value?.uppercase(Locale.US)

    private fun stripXmlTags(raw: String): String =
        raw.replace(Regex("<[^>]+>"), " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun parsePubTypes(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.opt(i)
                val v = when (obj) {
                    is String -> obj
                    else -> obj?.toString().orEmpty()
                }.trim()
                if (v.isNotEmpty()) add(v)
            }
        }
    }

    private fun deduplicateReferences(items: List<RetrievedEvidenceReference>): List<RetrievedEvidenceReference> {
        val seen = linkedMapOf<String, RetrievedEvidenceReference>()
        for (item in items) {
            val key = item.doiOrPmid.ifBlank {
                item.sourceUrl.ifBlank { item.officialTitle.lowercase(Locale.US) }
            }
            val existing = seen[key]
            if (existing == null) {
                seen[key] = item
            } else if ((!existing.hasRetrievedContent && item.hasRetrievedContent) ||
                (!existing.accessLevel.isFullText && item.accessLevel.isFullText)
            ) {
                // Prefer full text > abstract/snippet > metadata-only duplicate
                seen[key] = item
            }
        }
        return seen.values.toList()
    }
}
