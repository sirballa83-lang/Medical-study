package com.example.data.ai

import com.example.data.local.LeafVignetteSummary
import com.example.data.model.BatchSlot
import com.example.data.model.QuestionIntent
import com.example.data.model.ReasoningLevel

object QBankQualityEngine {

    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val PUNCTUATION_REGEX = Regex("""[^\w\s]""")
    private val FORBIDDEN_BUZZWORD_REGEX = Regex(
        """\b(classic|classically|textbook|pathognomonic)\b""",
        RegexOption.IGNORE_CASE
    )
    private val NON_STANDARD_OPTION_REGEX = Regex(
        """\b(all of the above|none of the above|both [a-e] and [a-e]|neither [a-e] nor [a-e])\b""",
        RegexOption.IGNORE_CASE
    )

    private val VIGNETTE_STOP_WORDS = setOf(
        "a", "an", "the", "and", "or", "in", "on", "at", "to", "for", "with", "by", "of",
        "is", "was", "are", "were", "be", "been", "has", "had", "have", "presents", "presented",
        "history", "year", "years", "old", "yo", "man", "woman", "male", "female", "patient",
        "day", "days", "week", "weeks", "month", "months", "hour", "hours", "what", "which",
        "next", "best", "step", "most", "likely", "diagnosis", "management", "management?",
        "investigation", "treatment", "following", "would", "should", "indicated", "appropriate"
    )

    // Compound multi-stage clinical decision patterns (4th order)
    private val MULTI_STAGE_PATTERNS = listOf(
        // Pattern 1: Prior/ongoing therapy + failure, refractory state, or worsening clinical condition
        Regex(
            """\b(?:treated\s+with|started\s+on|received|receiving|after\s+\d+\s*(?:hours?|hrs?|days?|weeks?)\s+of|on\s+day\s+\d+\s+of|despite\s+(?:receiving|taking|treatment|therapy|\d+))\b[\s\S]{1,160}\b(?:fails?\s+to\s+(?:respond|improve)|worsens?|deteriorates?|refractory|unresponsive|persisting|persistent|escalat)""",
            RegexOption.IGNORE_CASE
        ),
        // Pattern 2: Explicit contraindication / drug safety barrier requiring alternate selection
        Regex(
            """\b(?:contraindicated|contraindication|severe\s+(?:allergy|anaphylaxis|hypersensitivity)|history\s+of\s+anaphylaxis)\b""",
            RegexOption.IGNORE_CASE
        ),
        // Pattern 3: Severe organ clearance cut-off / threshold conflict precluding standard therapy
        Regex(
            """\b(?:egfr\s*(?:<|less\s+than)\s*\d+|creatinine\s+clearance\s*(?:<|less\s+than)\s*\d+|end-stage\s+renal\s+disease\s+on\s+hemodialysis|dialysis-dependent)\b""",
            RegexOption.IGNORE_CASE
        ),
        // Pattern 4: Compounding acute-on-chronic presentation with refractory hemodynamic failure
        Regex(
            """\b(?:acute-on-chronic|acute\s+on\s+chronic|refractory\s+shock|unresponsive\s+to\s+fluid\s+resuscitation)\b""",
            RegexOption.IGNORE_CASE
        )
    )

    data class DuplicateMatch(
        val matchedId: String,
        val matchedTitle: String,
        val similarityScore: Double,
        val isExact: Boolean,
        val reason: String
    )

    data class BatchItemCandidate(
        val itemIndex: Int,
        val leafId: String,
        val title: String,
        val stem: String
    )

    data class BatchDuplicateFinding(
        val firstIndex: Int,
        val secondIndex: Int,
        val firstTitle: String,
        val secondTitle: String,
        val similarityScore: Double,
        val isExact: Boolean,
        val reason: String
    )

    data class OptionDiversityReport(
        val isValid: Boolean,
        val issues: List<String>,
        val distinctCount: Int
    )

    data class AnswerKeyAuditReport(
        val isConsistent: Boolean,
        val declaredCorrect: String,
        val detectedConflict: String?,
        val reason: String
    )

    data class QuestionLeadInReport(
        val leadInText: String,
        val inferredIntent: QuestionIntent,
        val isCompatibleWithDeclared: Boolean,
        val issues: List<String>
    )

    data class CognitiveDepthReport(
        val calibratedDepth: ReasoningLevel,
        val hasMultiStageFeatures: Boolean,
        val featuresFound: List<String>,
        val notes: List<String>
    )

    data class BatchResumePlan(
        val totalRequested: Int,
        val completedCount: Int,
        val remainingSlots: List<BatchSlot>,
        val alreadyCompletedLeafIds: Set<String>
    )

    fun normalizeText(text: String): String {
        return text.trim()
            .lowercase()
            .replace(WHITESPACE_REGEX, " ")
    }

    fun normalizeForTokenComparison(text: String): String {
        return text.trim()
            .lowercase()
            .replace(PUNCTUATION_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
    }

    fun extractStemTokens(stem: String): Set<String> {
        val clean = normalizeForTokenComparison(stem)
        if (clean.isBlank()) return emptySet()
        return clean.split(" ")
            .asSequence()
            .map { it.trim() }
            .filter { it.length >= 3 && it !in VIGNETTE_STOP_WORDS }
            .toSet()
    }

    fun jaccardSimilarity(tokensA: Set<String>, tokensB: Set<String>): Double {
        if (tokensA.isEmpty() && tokensB.isEmpty()) return 1.0
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0
        val intersectionSize = tokensA.intersect(tokensB).size
        val unionSize = tokensA.union(tokensB).size
        return intersectionSize.toDouble() / unionSize.toDouble()
    }

    fun isExactDuplicate(stemA: String, stemB: String): Boolean {
        if (stemA.isBlank() || stemB.isBlank()) return false
        return normalizeText(stemA) == normalizeText(stemB)
    }

    fun isNearDuplicate(
        stemA: String,
        stemB: String,
        similarityThreshold: Double = 0.70
    ): Boolean {
        if (stemA.isBlank() || stemB.isBlank()) return false
        if (isExactDuplicate(stemA, stemB)) return true
        val normA = normalizeText(stemA)
        val normB = normalizeText(stemB)
        if (normA.isBlank() || normB.isBlank()) return false
        if (normA.length > 50 && normB.length > 50) {
            val shorter = minOf(normA.length, normB.length)
            val longer = maxOf(normA.length, normB.length)
            if (shorter.toDouble() / longer.toDouble() >= 0.85) {
                if (normA.contains(normB) || normB.contains(normA)) {
                    return true
                }
            }
        }
        val tokensA = extractStemTokens(stemA)
        val tokensB = extractStemTokens(stemB)
        if (tokensA.isEmpty() || tokensB.isEmpty()) return false
        val sim = jaccardSimilarity(tokensA, tokensB)
        return sim >= similarityThreshold
    }

    fun checkDuplicateAgainstExisting(
        candidateTitle: String,
        candidateStem: String,
        existingSummaries: List<LeafVignetteSummary>,
        similarityThreshold: Double = 0.70
    ): DuplicateMatch? {
        val normTitle = normalizeText(candidateTitle)
        val normStem = normalizeText(candidateStem)
        if (normTitle.isBlank() && normStem.isBlank()) return null
        val candidateTokens = extractStemTokens(candidateStem)

        for (summary in existingSummaries) {
            val existingNormTitle = normalizeText(summary.title)
            val existingNormStem = normalizeText(summary.clinicalVignette)

            if (normTitle.isNotBlank() && existingNormTitle.isNotBlank() && normTitle == existingNormTitle) {
                return DuplicateMatch(
                    matchedId = summary.vignetteId,
                    matchedTitle = summary.title,
                    similarityScore = 1.0,
                    isExact = true,
                    reason = "Exact duplicate title matched existing question (${summary.vignetteId})"
                )
            }
            if (normStem.isNotBlank() && existingNormStem.isNotBlank() && normStem == existingNormStem) {
                return DuplicateMatch(
                    matchedId = summary.vignetteId,
                    matchedTitle = summary.title,
                    similarityScore = 1.0,
                    isExact = true,
                    reason = "Exact duplicate clinical stem matched existing question (${summary.vignetteId})"
                )
            }
            if (normStem.isNotBlank() && existingNormStem.isNotBlank() && candidateTokens.isNotEmpty()) {
                val existingTokens = extractStemTokens(summary.clinicalVignette)
                if (existingTokens.isNotEmpty()) {
                    val similarity = jaccardSimilarity(candidateTokens, existingTokens)
                    if (similarity >= similarityThreshold) {
                        val pct = (similarity * 100).toInt()
                        return DuplicateMatch(
                            matchedId = summary.vignetteId,
                            matchedTitle = summary.title,
                            similarityScore = similarity,
                            isExact = false,
                            reason = "Near-duplicate clinical scenario ($pct% keyword overlap with ${summary.vignetteId})"
                        )
                    }
                }
            }
        }
        return null
    }

    fun checkCrossLeafDuplicate(
        candidateTitle: String,
        candidateStem: String,
        otherLeafSummaries: List<LeafVignetteSummary>,
        crossLeafThreshold: Double = 0.75
    ): DuplicateMatch? {
        if (candidateTitle.isBlank() && candidateStem.isBlank()) return null
        return checkDuplicateAgainstExisting(
            candidateTitle = candidateTitle,
            candidateStem = candidateStem,
            existingSummaries = otherLeafSummaries,
            similarityThreshold = crossLeafThreshold
        )
    }

    fun detectBatchDuplicates(
        candidates: List<BatchItemCandidate>,
        similarityThreshold: Double = 0.70
    ): List<BatchDuplicateFinding> {
        val findings = mutableListOf<BatchDuplicateFinding>()
        for (i in 0 until candidates.size) {
            for (j in i + 1 until candidates.size) {
                val itemA = candidates[i]
                val itemB = candidates[j]
                val normTitleA = normalizeText(itemA.title)
                val normTitleB = normalizeText(itemB.title)
                val normStemA = normalizeText(itemA.stem)
                val normStemB = normalizeText(itemB.stem)

                val isExactTitle = normTitleA.isNotBlank() && normTitleA == normTitleB
                val isExactStem = normStemA.isNotBlank() && normStemA == normStemB
                if (isExactTitle || isExactStem) {
                    findings.add(
                        BatchDuplicateFinding(
                            firstIndex = itemA.itemIndex,
                            secondIndex = itemB.itemIndex,
                            firstTitle = itemA.title,
                            secondTitle = itemB.title,
                            similarityScore = 1.0,
                            isExact = true,
                            reason = "Exact duplicate ${if (isExactTitle) "title" else "stem"} between slot ${itemA.itemIndex} and ${itemB.itemIndex}"
                        )
                    )
                    continue
                }
                if (normStemA.isNotBlank() && normStemB.isNotBlank()) {
                    val tokensA = extractStemTokens(itemA.stem)
                    val tokensB = extractStemTokens(itemB.stem)
                    if (tokensA.isNotEmpty() && tokensB.isNotEmpty()) {
                        val similarity = jaccardSimilarity(tokensA, tokensB)
                        if (similarity >= similarityThreshold) {
                            val pct = (similarity * 100).toInt()
                            findings.add(
                                BatchDuplicateFinding(
                                    firstIndex = itemA.itemIndex,
                                    secondIndex = itemB.itemIndex,
                                    firstTitle = itemA.title,
                                    secondTitle = itemB.title,
                                    similarityScore = similarity,
                                    isExact = false,
                                    reason = "Near-duplicate scenario ($pct% overlap between slot ${itemA.itemIndex} and ${itemB.itemIndex})"
                                )
                            )
                        }
                    }
                }
            }
        }
        return findings
    }

    fun evaluateOptionDiversity(options: List<Pair<String, String>>): OptionDiversityReport {
        val issues = mutableListOf<String>()
        val letters = options.map { it.first.uppercase() }
        val expected = listOf("A", "B", "C", "D", "E")
        if (letters != expected) {
            issues.add("Options must cover letters A through E exactly (found ${letters.joinToString(",")})")
        }
        val blankOptions = options.filter { it.second.isBlank() }
        if (blankOptions.isNotEmpty()) {
            issues.add("Blank option text found for: ${blankOptions.joinToString(",") { it.first }}")
        }
        val normalized = options.map { opt ->
            opt.first to normalizeForTokenComparison(opt.second)
        }
        for (i in 0 until normalized.size) {
            for (j in i + 1 until normalized.size) {
                val optA = normalized[i]
                val optB = normalized[j]
                if (optA.second.isNotBlank() && optA.second == optB.second) {
                    issues.add("Duplicate options detected between Option ${optA.first} and Option ${optB.first}")
                }
            }
        }
        options.forEach { (letter, text) ->
            if (NON_STANDARD_OPTION_REGEX.containsMatchIn(text)) {
                issues.add("Option $letter contains non-standard distractor formula ('$text')")
            }
        }
        val distinctCount = normalized.map { it.second }.filter { it.isNotBlank() }.distinct().size
        return OptionDiversityReport(
            isValid = issues.isEmpty() && distinctCount == 5,
            issues = issues,
            distinctCount = distinctCount
        )
    }

    fun validateAnswerKeyIntegrity(
        correctOption: String,
        optionAudits: List<OptionAuditVerdictInput>?,
        explanationText: String = ""
    ): AnswerKeyAuditReport {
        val normalizedKey = correctOption.trim().uppercase()
        if (normalizedKey !in listOf("A", "B", "C", "D", "E")) {
            return AnswerKeyAuditReport(
                isConsistent = false,
                declaredCorrect = correctOption,
                detectedConflict = "INVALID_LETTER",
                reason = "Declared correct option '$correctOption' is not a valid letter A-E"
            )
        }
        if (optionAudits.isNullOrEmpty()) {
            return AnswerKeyAuditReport(
                isConsistent = false,
                declaredCorrect = normalizedKey,
                detectedConflict = "MISSING_OPTION_AUDIT",
                reason = "Option analysis is missing or empty; answer key consistency cannot be verified"
            )
        }
        val expectedLetters = setOf("A", "B", "C", "D", "E")
        val auditedLetters = optionAudits.map { it.letter.trim().uppercase() }.toSet()
        if (optionAudits.size < 5 || !auditedLetters.containsAll(expectedLetters)) {
            val missing = (expectedLetters - auditedLetters).joinToString(",")
            return AnswerKeyAuditReport(
                isConsistent = false,
                declaredCorrect = normalizedKey,
                detectedConflict = "PARTIAL_OPTION_AUDIT",
                reason = "Option analysis is incomplete (${optionAudits.size}/5 options covered; missing $missing); answer key consistency cannot be verified"
            )
        }

        val correctAudit = optionAudits.firstOrNull { it.letter.equals(normalizedKey, ignoreCase = true) }
        val otherAudits = optionAudits.filter { !it.letter.equals(normalizedKey, ignoreCase = true) }

        if (correctAudit != null) {
            val verdict = correctAudit.verdict.trim().uppercase()
            if (verdict == "DISTRACTOR" || verdict == "WRONG" || verdict == "INCORRECT") {
                return AnswerKeyAuditReport(
                    isConsistent = false,
                    declaredCorrect = normalizedKey,
                    detectedConflict = "KEY_MARKED_AS_DISTRACTOR",
                    reason = "Declared correct option '$normalizedKey' is marked as $verdict in option analysis (safety alert: key was NOT modified)"
                )
            }
        }
        val conflictingCorrectDistractors = otherAudits.filter {
            val v = it.verdict.trim().uppercase()
            v == "CORRECT" || v == "TRUE"
        }
        if (conflictingCorrectDistractors.isNotEmpty()) {
            val conflictLetters = conflictingCorrectDistractors.joinToString(",") { it.letter }
            return AnswerKeyAuditReport(
                isConsistent = false,
                declaredCorrect = normalizedKey,
                detectedConflict = "MULTIPLE_CORRECT_OPTIONS",
                reason = "Option(s) $conflictLetters also marked as CORRECT in option analysis while declared key is $normalizedKey"
            )
        }

        if (explanationText.isNotBlank()) {
            val contradiction = detectExplanationContradiction(normalizedKey, explanationText)
            if (contradiction != null) {
                return AnswerKeyAuditReport(
                    isConsistent = false,
                    declaredCorrect = normalizedKey,
                    detectedConflict = "EXPLANATION_KEY_CONTRADICTION",
                    reason = contradiction
                )
            }
        }

        return AnswerKeyAuditReport(
            isConsistent = true,
            declaredCorrect = normalizedKey,
            detectedConflict = null,
            reason = "Declared correct option '$normalizedKey' matches complete option analysis verdicts and explanation"
        )
    }

    private fun detectExplanationContradiction(declaredKey: String, explanationText: String): String? {
        val declaredWrongRegex = Regex(
            """\b(?:option|choice)\s*$declaredKey\s+is\s+(?:incorrect|wrong|contraindicated|refuted|not\s+indicated|ineffective|inappropriate)\b""",
            RegexOption.IGNORE_CASE
        )
        if (declaredWrongRegex.containsMatchIn(explanationText)) {
            return "Explanation states option $declaredKey is contraindicated or incorrect, contradicting declared key '$declaredKey'"
        }

        val otherCorrectRegex = Regex(
            """\b(?:correct\s*(?:option|answer|choice)\s*(?:is|:)?\s*\(?([A-E])\)?|option\s*([A-E])\s*is\s*(?:the\s+)?correct(?:\s+answer)?)\b""",
            RegexOption.IGNORE_CASE
        )
        otherCorrectRegex.findAll(explanationText).forEach { match ->
            val letter = (match.groups[1]?.value ?: match.groups[2]?.value)?.uppercase()
            if (letter != null && letter != declaredKey && letter in listOf("A", "B", "C", "D", "E")) {
                return "Explanation identifies Option $letter as correct answer, contradicting declared key '$declaredKey'"
            }
        }
        return null
    }

    fun evaluateLeadIn(
        stem: String,
        declaredIntent: QuestionIntent = QuestionIntent.UNSPECIFIED
    ): QuestionLeadInReport {
        val issues = mutableListOf<String>()
        val leadIn = ClinicalAmbiguityEngine.extractQuestionLeadIn(stem)
        if (leadIn.isBlank()) {
            issues.add("Stem must end with an explicit board-style question lead-in ending with '?'")
        }
        val buzzwords = FORBIDDEN_BUZZWORD_REGEX.findAll(stem).map { it.value }.toList()
        if (buzzwords.isNotEmpty()) {
            issues.add("Stem contains forbidden buzzword(s): ${buzzwords.joinToString(",")}")
        }
        val inferred = ClinicalAmbiguityEngine.inferIntentFromLeadIn(leadIn)
        val compatible = ClinicalAmbiguityEngine.areIntentsCompatible(inferred, declaredIntent)
        if (!compatible) {
            issues.add("Lead-in intent '${inferred.label}' diverges from declared intent '${declaredIntent.label}'")
        }
        return QuestionLeadInReport(
            leadInText = leadIn,
            inferredIntent = inferred,
            isCompatibleWithDeclared = compatible,
            issues = issues
        )
    }

    fun evaluateCognitiveDepth(
        stem: String,
        declaredOrder: String = "3rd-order"
    ): CognitiveDepthReport {
        val foundFeatures = mutableListOf<String>()
        val notes = mutableListOf<String>()

        MULTI_STAGE_PATTERNS.forEachIndexed { idx, pattern ->
            if (pattern.containsMatchIn(stem)) {
                val label = when (idx) {
                    0 -> "treatment failure / refractory state under therapy"
                    1 -> "explicit drug contraindication / safety conflict"
                    2 -> "severe organ clearance limit / dosing threshold"
                    3 -> "acute-on-chronic / refractory shock presentation"
                    else -> "multi-stage clinical decision feature"
                }
                foundFeatures.add(label)
            }
        }

        val distinctFeatures = foundFeatures.distinct()
        val isCalibratedFourthOrder = distinctFeatures.isNotEmpty()
        val wantsFourthOrder = declaredOrder.contains("4", ignoreCase = true) ||
            declaredOrder.contains("fourth", ignoreCase = true)

        val depth = if (isCalibratedFourthOrder) ReasoningLevel.FOURTH_ORDER else ReasoningLevel.THIRD_ORDER
        if (wantsFourthOrder && !isCalibratedFourthOrder) {
            notes.add("Declared 4th-order question lacks compound multi-stage clinical features (refractory state under therapy, explicit contraindication barrier, or acute-on-chronic escalation)")
        }
        return CognitiveDepthReport(
            calibratedDepth = depth,
            hasMultiStageFeatures = isCalibratedFourthOrder,
            featuresFound = distinctFeatures,
            notes = notes
        )
    }

    fun planResume(
        allSlots: List<BatchSlot>,
        existingSavedIds: Collection<String>,
        existingSavedStems: Collection<String>
    ): BatchResumePlan {
        val savedIdSet = existingSavedIds.toSet()
        val remaining = mutableListOf<BatchSlot>()
        val completedLeaves = mutableSetOf<String>()

        allSlots.forEach { slot ->
            val slotIdPrefix = "${slot.leaf.leafId}-"
            val hasSavedForSlot = savedIdSet.any { it.startsWith(slotIdPrefix) }
            if (hasSavedForSlot) {
                completedLeaves.add(slot.leaf.leafId)
            }
            val isFulfilled = savedIdSet.contains("${slot.leaf.leafId}-${"%04d".format(slot.slotNumberInBatch)}")
            if (!isFulfilled) {
                remaining.add(slot)
            }
        }
        val completedCount = allSlots.size - remaining.size
        return BatchResumePlan(
            totalRequested = allSlots.size,
            completedCount = completedCount,
            remainingSlots = remaining,
            alreadyCompletedLeafIds = completedLeaves
        )
    }
}
