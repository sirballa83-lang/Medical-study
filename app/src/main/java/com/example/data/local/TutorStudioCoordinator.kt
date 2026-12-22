package com.example.data.local

import com.example.data.ai.AiEvidenceProvenance
import com.example.data.ai.EvidenceProvenanceResolver
import com.example.data.model.ActiveTestBlockState
import com.example.data.model.CASE_ANALYSIS_PRIVACY_WARNING
import com.example.data.model.CaseAnalysisReport
import com.example.data.model.CaseAnalysisUiState
import com.example.data.model.DAILY_CASE_ANALYSIS_LIMIT
import com.example.data.model.DAILY_SOCRATIC_DRILL_LIMIT
import com.example.data.model.ErrorType
import com.example.data.model.ExamTrack
import com.example.data.model.QUOTA_KEY_CASE_ANALYSIS
import com.example.data.model.QUOTA_KEY_SOCRATIC_DRILL
import com.example.data.model.SocraticDrillCase
import com.example.data.model.SocraticDrillUiState
import com.example.data.model.SubjectTrack
import com.example.data.model.TEST_BLOCK_CASE_OVERLAP_MESSAGE
import com.example.data.model.TEST_BLOCK_DRILL_OVERLAP_MESSAGE
import com.example.data.model.TEST_BLOCK_SPOILER_BLOCK_MESSAGE
import com.example.data.model.TutorAntiSpoilerGuard
import com.example.data.model.formatWrongAnswerPipeEntry
import com.example.data.model.sanitizeUpToDateReferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class TutorStudioCoordinator(
    private val quotaStore: AskQuotaStore,
    private val generateDrillCaseCall: suspend (
        topic: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack
    ) -> SocraticDrillCase,
    private val analyzeCaseCall: suspend (
        caseText: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack
    ) -> CaseAnalysisReport,
    private val onLogWrongAnswer: suspend (WrongAnswerLogEntity) -> Unit = {},
    private val onSaveTutorCase: suspend (TutorCaseEntity) -> Unit = {},
    private val activeBlockProvider: () -> ActiveTestBlockState? = { null },
    private val vignettesByIdProvider: () -> Map<String, VignetteEntity> = { emptyMap() },
    private val sourceLibraryRetriever: SourceLibraryRetriever? = null,
    private val generateDrillCaseWithLibraryCall: (suspend (
        topic: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        libraryContext: String?
    ) -> SocraticDrillCase)? = null,
    private val analyzeCaseWithLibraryCall: (suspend (
        caseText: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        libraryContext: String?
    ) -> CaseAnalysisReport)? = null
) {
    private val _drillState = MutableStateFlow<SocraticDrillUiState>(SocraticDrillUiState.Idle)
    val drillState: StateFlow<SocraticDrillUiState> = _drillState.asStateFlow()

    private val _caseAnalysisState = MutableStateFlow<CaseAnalysisUiState>(CaseAnalysisUiState.Idle)
    val caseAnalysisState: StateFlow<CaseAnalysisUiState> = _caseAnalysisState.asStateFlow()

    private val _drillRemainingToday = MutableStateFlow(
        quotaStore.getRemainingToday(QUOTA_KEY_SOCRATIC_DRILL, DAILY_SOCRATIC_DRILL_LIMIT)
    )
    val drillRemainingToday: StateFlow<Int> = _drillRemainingToday.asStateFlow()

    private val _caseRemainingToday = MutableStateFlow(
        quotaStore.getRemainingToday(QUOTA_KEY_CASE_ANALYSIS, DAILY_CASE_ANALYSIS_LIMIT)
    )
    val caseRemainingToday: StateFlow<Int> = _caseRemainingToday.asStateFlow()

    fun refreshQuotas(nowMillis: Long = System.currentTimeMillis()) {
        _drillRemainingToday.value = quotaStore.getRemainingToday(
            QUOTA_KEY_SOCRATIC_DRILL,
            DAILY_SOCRATIC_DRILL_LIMIT,
            nowMillis
        )
        _caseRemainingToday.value = quotaStore.getRemainingToday(
            QUOTA_KEY_CASE_ANALYSIS,
            DAILY_CASE_ANALYSIS_LIMIT,
            nowMillis
        )
    }

    suspend fun startOrNextDrill(
        topic: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val cleanTopic = topic.trim()
        if (cleanTopic.isEmpty()) {
            _drillState.value = SocraticDrillUiState.Error("Enter a topic before tapping Start.")
            return
        }

        val activeBlock = activeBlockProvider()
        val vignettesById = vignettesByIdProvider()
        if (TutorAntiSpoilerGuard.isTestBlockActive(activeBlock)) {
            val overlaps = TutorAntiSpoilerGuard.matchesActiveTestBlockQuestion(
                queryText = cleanTopic,
                activeBlock = activeBlock,
                vignettesById = vignettesById
            )
            _drillState.value = SocraticDrillUiState.Error(
                if (overlaps) TEST_BLOCK_DRILL_OVERLAP_MESSAGE else TEST_BLOCK_SPOILER_BLOCK_MESSAGE
            )
            return
        }

        val remaining = quotaStore.getRemainingToday(
            QUOTA_KEY_SOCRATIC_DRILL,
            DAILY_SOCRATIC_DRILL_LIMIT,
            nowMillis
        )
        _drillRemainingToday.value = remaining
        if (remaining <= 0) {
            _drillState.value = SocraticDrillUiState.Error(
                "Daily limit of $DAILY_SOCRATIC_DRILL_LIMIT Socratic cases reached. No request was sent. Try again tomorrow."
            )
            return
        }

        _drillState.value = SocraticDrillUiState.Loading(cleanTopic)
        try {
            val retrieval = sourceLibraryRetriever?.retrieveForQuestion(
                question = cleanTopic,
                topLimit = TOP_RETRIEVAL_CHUNKS_LIMIT
            )
            val matchingChunks = if (retrieval != null && retrieval.libraryHasIndexedChunks) {
                retrieval.chunks
            } else {
                emptyList()
            }
            val libraryContext = if (matchingChunks.isNotEmpty()) {
                formatChunksForPrompt(matchingChunks)
            } else {
                null
            }
            val librarySourceCount = matchingChunks.map { it.sourceId }.distinct().size
            val libraryDisplayBlock = formatLibraryBlockForDisplay(matchingChunks)
            val librarySourceLabels = matchingChunks
                .map { "${it.sourceName} · p. ${it.pageNumber}" }
                .distinct()

            val rawCase = if (generateDrillCaseWithLibraryCall != null) {
                generateDrillCaseWithLibraryCall.invoke(
                    cleanTopic,
                    subjectTrack,
                    examTrack,
                    libraryContext
                )
            } else {
                generateDrillCaseCall(cleanTopic, subjectTrack, examTrack)
            }
            val preChecked = rawCase.copy(
                stem = sanitizeUpToDateReferences(rawCase.stem),
                diagnosisAndMechanism = sanitizeUpToDateReferences(rawCase.diagnosisAndMechanism),
                distractorEliminations = rawCase.distractorEliminations.map {
                    it.copy(whenCorrect = sanitizeUpToDateReferences(it.whenCorrect))
                },
                threeWayDiscrimination = sanitizeUpToDateReferences(rawCase.threeWayDiscrimination),
                doseAndMonitoring = sanitizeUpToDateReferences(rawCase.doseAndMonitoring),
                pearl = sanitizeUpToDateReferences(rawCase.pearl),
                guidelineSource = sanitizeUpToDateReferences(rawCase.guidelineSource),
                librarySourceCount = if (librarySourceCount > 0) librarySourceCount else rawCase.librarySourceCount,
                libraryContextBlock = if (libraryDisplayBlock.isNotEmpty()) libraryDisplayBlock else rawCase.libraryContextBlock
            )
            val ambiguityChecked = com.example.data.ai.ClinicalAmbiguityEngine
                .analyzeDrillCase(preChecked)
                .validatedCase
            val baseProv = ambiguityChecked.evidenceProvenance ?: rawCase.evidenceProvenance
            val resolvedFallback = baseProv?.usedFallbackModel == true || ambiguityChecked.isGroundingFallback
            val resolvedExternal = if (resolvedFallback) emptyList() else ambiguityChecked.groundingSources
            val mergedLibrarySources = if (librarySourceLabels.isNotEmpty()) {
                librarySourceLabels
            } else {
                baseProv?.librarySources.orEmpty()
            }
            val resolvedProv = EvidenceProvenanceResolver.resolve(
                primaryModelName = baseProv?.primaryModelName ?: "gemini-4-hydrogen",
                fallbackModelName = baseProv?.fallbackModelName ?: "gemini-3.5-flash-lite",
                usedFallbackModel = resolvedFallback,
                searchToolAttached = baseProv?.searchToolAttached ?: !resolvedFallback,
                searchInvoked = baseProv?.searchInvoked ?: !resolvedFallback,
                groundingMetadataReturned = baseProv?.groundingMetadataReturned
                    ?: (!resolvedFallback && resolvedExternal.isNotEmpty()),
                externalSources = resolvedExternal,
                librarySources = mergedLibrarySources,
                libraryChunksCount = if (matchingChunks.isNotEmpty()) {
                    matchingChunks.size
                } else {
                    (baseProv?.libraryChunksCount ?: ambiguityChecked.librarySourceCount)
                },
                structurallyValid = ambiguityChecked.ambiguityStatus == com.example.data.model.AmbiguityStatus.VALID_SINGLE_BEST_ANSWER,
                clinicallyReviewed = false,
                retrievalUnavailable = baseProv?.externalRetrievalUnavailable ?: false,
                externalReferences = baseProv?.externalReferences.orEmpty(),
                claimVerificationSummary = baseProv?.claimVerificationSummary,
                guidelineConflicts = baseProv?.guidelineConflicts.orEmpty(),
                retrievalFromCache = baseProv?.retrievalFromCache ?: false
            )
            val drillCorrectness = com.example.data.ai.ClinicalCorrectnessValidator.validateDrillCase(
                drillCase = ambiguityChecked.copy(evidenceProvenance = resolvedProv),
                pathway = "socratic_drill"
            )
            val enrichedProv = resolvedProv.copy(clinicalValidationReport = drillCorrectness)
            val sanitizedCase = ambiguityChecked.copy(
                groundingSources = enrichedProv.externalSources,
                isGroundingFallback = enrichedProv.usedFallbackModel,
                evidenceProvenance = enrichedProv
            )
            _drillRemainingToday.value = quotaStore.recordRequestUsed(
                QUOTA_KEY_SOCRATIC_DRILL,
                DAILY_SOCRATIC_DRILL_LIMIT,
                nowMillis
            )
            onSaveTutorCase(
                TutorCaseCodec.fromDrillCase(
                    drillCase = sanitizedCase,
                    createdAt = nowMillis
                )
            )
            _drillState.value = SocraticDrillUiState.Presenting(
                drillCase = sanitizedCase,
                selectedOption = null,
                wrongAnswerLogged = false
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _drillRemainingToday.value = quotaStore.getRemainingToday(
                QUOTA_KEY_SOCRATIC_DRILL,
                DAILY_SOCRATIC_DRILL_LIMIT,
                nowMillis
            )
            _drillState.value = SocraticDrillUiState.Error(
                e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Could not generate a Socratic drill case. Check connectivity and try again."
            )
        }
    }

    suspend fun selectDrillOption(
        letter: String,
        errorType: ErrorType = ErrorType.KNOWLEDGE_GAP,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val current = _drillState.value as? SocraticDrillUiState.Presenting ?: return
        if (current.hasAnswered) return

        // Anti-spoiler safeguard in case a Test block became active while the case was open
        if (TutorAntiSpoilerGuard.isTestBlockActive(activeBlockProvider())) {
            _drillState.value = SocraticDrillUiState.Error(TEST_BLOCK_SPOILER_BLOCK_MESSAGE)
            return
        }

        val normalized = letter.trim().uppercase()
        val evaluation = current.drillCase.evaluateChoice(normalized)
        var logged = false
        if (evaluation.isWrongForLog) {
            val c = current.drillCase
            val pipeNote = formatWrongAnswerPipeEntry(
                nowMillis = nowMillis,
                systemName = c.subjectTrack.displayName,
                topic = c.topic,
                myAnswer = normalized,
                correctAnswer = c.correctOption.uppercase(),
                errorType = errorType,
                oneLineFix = c.pearl
            )
            val entity = WrongAnswerLogEntity(
                vignetteId = "socratic_drill_${c.id}",
                loggedAt = nowMillis,
                subjectTrackId = c.subjectTrack.id,
                sourceTag = "SOCRATIC_DRILL",
                userAnswer = normalized,
                correctAnswer = c.correctOption.uppercase(),
                errorType = errorType.name,
                note = pipeNote,
                timeSpentSeconds = 0
            )
            onLogWrongAnswer(entity)
            logged = true
        }
        _drillState.value = current.copy(
            selectedOption = normalized,
            wrongAnswerLogged = logged
        )
    }

    suspend fun analyzeCase(
        caseText: String,
        subjectTrack: SubjectTrack,
        examTrack: ExamTrack,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val cleanText = caseText.trim()
        if (cleanText.length < 15) {
            _caseAnalysisState.value = CaseAnalysisUiState.Error(
                "Enter a short de-identified clinical case first. $CASE_ANALYSIS_PRIVACY_WARNING"
            )
            return
        }

        val activeBlock = activeBlockProvider()
        val vignettesById = vignettesByIdProvider()
        if (TutorAntiSpoilerGuard.isTestBlockActive(activeBlock)) {
            val overlaps = TutorAntiSpoilerGuard.matchesActiveTestBlockQuestion(
                queryText = cleanText,
                activeBlock = activeBlock,
                vignettesById = vignettesById
            )
            _caseAnalysisState.value = CaseAnalysisUiState.Error(
                if (overlaps) TEST_BLOCK_CASE_OVERLAP_MESSAGE else TEST_BLOCK_SPOILER_BLOCK_MESSAGE
            )
            return
        }

        val remaining = quotaStore.getRemainingToday(
            QUOTA_KEY_CASE_ANALYSIS,
            DAILY_CASE_ANALYSIS_LIMIT,
            nowMillis
        )
        _caseRemainingToday.value = remaining
        if (remaining <= 0) {
            _caseAnalysisState.value = CaseAnalysisUiState.Error(
                "Daily limit of $DAILY_CASE_ANALYSIS_LIMIT case analyses reached. No request was sent. Try again tomorrow."
            )
            return
        }

        _caseAnalysisState.value = CaseAnalysisUiState.Loading
        try {
            val retrieval = sourceLibraryRetriever?.retrieveForQuestion(
                question = cleanText,
                topLimit = TOP_RETRIEVAL_CHUNKS_LIMIT
            )
            val matchingChunks = if (retrieval != null && retrieval.libraryHasIndexedChunks) {
                retrieval.chunks
            } else {
                emptyList()
            }
            val libraryContext = if (matchingChunks.isNotEmpty()) {
                formatChunksForPrompt(matchingChunks)
            } else {
                null
            }
            val librarySourceCount = matchingChunks.map { it.sourceId }.distinct().size
            val libraryDisplayBlock = formatLibraryBlockForDisplay(matchingChunks)
            val librarySourceLabels = matchingChunks
                .map { "${it.sourceName} · p. ${it.pageNumber}" }
                .distinct()

            val rawReport = if (analyzeCaseWithLibraryCall != null) {
                analyzeCaseWithLibraryCall.invoke(
                    cleanText,
                    subjectTrack,
                    examTrack,
                    libraryContext
                )
            } else {
                analyzeCaseCall(cleanText, subjectTrack, examTrack)
            }
            val sanitizedBase = rawReport.sanitized()
            val withLibrary = sanitizedBase.copy(
                librarySourceCount = if (librarySourceCount > 0) librarySourceCount else sanitizedBase.librarySourceCount,
                libraryContextBlock = if (libraryDisplayBlock.isNotEmpty()) libraryDisplayBlock else sanitizedBase.libraryContextBlock
            )
            val ambiguityChecked = com.example.data.ai.ClinicalAmbiguityEngine
                .analyzeCaseReport(caseText = cleanText, report = withLibrary)
                .validatedReport
            val baseProv = ambiguityChecked.evidenceProvenance ?: rawReport.evidenceProvenance
            val resolvedFallback = baseProv?.usedFallbackModel == true || ambiguityChecked.isGroundingFallback
            val resolvedExternal = if (resolvedFallback) emptyList() else ambiguityChecked.groundingSources
            val mergedLibrarySources = if (librarySourceLabels.isNotEmpty()) {
                librarySourceLabels
            } else {
                baseProv?.librarySources.orEmpty()
            }
            val resolvedProv = EvidenceProvenanceResolver.resolve(
                primaryModelName = baseProv?.primaryModelName ?: "gemini-4-hydrogen",
                fallbackModelName = baseProv?.fallbackModelName ?: "gemini-3.5-flash-lite",
                usedFallbackModel = resolvedFallback,
                searchToolAttached = baseProv?.searchToolAttached ?: !resolvedFallback,
                searchInvoked = baseProv?.searchInvoked ?: !resolvedFallback,
                groundingMetadataReturned = baseProv?.groundingMetadataReturned
                    ?: (!resolvedFallback && resolvedExternal.isNotEmpty()),
                externalSources = resolvedExternal,
                librarySources = mergedLibrarySources,
                libraryChunksCount = if (matchingChunks.isNotEmpty()) {
                    matchingChunks.size
                } else {
                    (baseProv?.libraryChunksCount ?: ambiguityChecked.librarySourceCount)
                },
                structurallyValid = true,
                clinicallyReviewed = false,
                retrievalUnavailable = baseProv?.externalRetrievalUnavailable ?: false,
                externalReferences = baseProv?.externalReferences.orEmpty(),
                claimVerificationSummary = baseProv?.claimVerificationSummary,
                guidelineConflicts = baseProv?.guidelineConflicts.orEmpty(),
                retrievalFromCache = baseProv?.retrievalFromCache ?: false
            )
            val caseCorrectness = com.example.data.ai.ClinicalCorrectnessValidator.validateCaseAnalysis(
                caseInput = cleanText,
                severityText = ambiguityChecked.severityClassification,
                managementText = ambiguityChecked.managementPhasesWithTimeTargets,
                fullOutputText = ambiguityChecked.toCopyableText(),
                provenance = resolvedProv,
                pathway = "case_analysis",
                differentialText = ambiguityChecked.differential
            )
            val enrichedProv = resolvedProv.copy(clinicalValidationReport = caseCorrectness)
            val sanitized = ambiguityChecked.copy(
                groundingSources = enrichedProv.externalSources,
                isGroundingFallback = enrichedProv.usedFallbackModel,
                evidenceProvenance = enrichedProv
            )
            _caseRemainingToday.value = quotaStore.recordRequestUsed(
                QUOTA_KEY_CASE_ANALYSIS,
                DAILY_CASE_ANALYSIS_LIMIT,
                nowMillis
            )
            onSaveTutorCase(
                TutorCaseCodec.fromCaseAnalysis(
                    caseText = cleanText,
                    report = sanitized,
                    subjectTrack = subjectTrack,
                    examTrack = examTrack,
                    createdAt = nowMillis
                )
            )
            _caseAnalysisState.value = CaseAnalysisUiState.Result(sanitized)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _caseRemainingToday.value = quotaStore.getRemainingToday(
                QUOTA_KEY_CASE_ANALYSIS,
                DAILY_CASE_ANALYSIS_LIMIT,
                nowMillis
            )
            _caseAnalysisState.value = CaseAnalysisUiState.Error(
                e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Could not analyze this case. Check connectivity and try again."
            )
        }
    }

    fun clearDrillError() {
        if (_drillState.value is SocraticDrillUiState.Error) {
            _drillState.value = SocraticDrillUiState.Idle
        }
    }

    fun clearCaseAnalysisError() {
        if (_caseAnalysisState.value is CaseAnalysisUiState.Error) {
            _caseAnalysisState.value = CaseAnalysisUiState.Idle
        }
    }

    private fun formatLibraryBlockForDisplay(chunks: List<RetrievedSourceChunk>): String {
        if (chunks.isEmpty()) return ""
        return chunks.take(10).joinToString("\n\n") { chunk ->
            "${chunk.sourceName} · p. ${chunk.pageNumber}\n${chunk.text.trim()}"
        }
    }
}
