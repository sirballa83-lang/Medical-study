package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.MedAiService
import com.example.data.ai.SEARCH_HIGH_THINKING_REJECTED_MESSAGE
import com.example.data.local.AskQuotaStore
import com.example.data.local.TutorStudioCoordinator
import com.example.data.model.CaseAnalysisReport
import com.example.data.model.CaseAnalysisUiState
import com.example.data.model.ExamTrack
import com.example.data.model.SocraticDistractorNote
import com.example.data.model.SocraticDrillCase
import com.example.data.model.SocraticDrillOption
import com.example.data.model.SocraticDrillUiState
import com.example.data.model.SubjectTrack
import com.example.data.model.formatTutorSourceLabel
import com.example.ui.components.CaseAnalysisPanel
import com.example.ui.components.SocraticDrillPanel
import com.example.ui.theme.MedMasteryTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.type.Candidate
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.GroundingChunk
import com.google.firebase.ai.type.GroundingMetadata
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.WebGroundingChunk
import com.google.firebase.ai.type.content
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SocraticDrillAndCaseSearchGroundingTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var quotaStore: AskQuotaStore

    private val fixedNowMillis = 1_766_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApplicationId("1:1234567890:android:testapp")
                    .setApiKey("test-api-key")
                    .setProjectId("med-mastery-test")
                    .build()
            )
        }
        context.getSharedPreferences("med_mastery_ask_quota", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        quotaStore = AskQuotaStore(context)
    }

    private fun buildWebChunk(title: String?, uri: String?): WebGroundingChunk {
        val ctor = WebGroundingChunk::class.java.declaredConstructors
            .maxBy { it.parameterCount }
            .apply { isAccessible = true }
        val args = arrayOfNulls<Any?>(ctor.parameterCount)
        // Parameters in WebGroundingChunk are (uri, title, domain)
        if (args.isNotEmpty()) args[0] = uri
        if (args.size > 1) args[1] = title
        return ctor.newInstance(*args) as WebGroundingChunk
    }

    private fun buildGroundingChunk(web: WebGroundingChunk): GroundingChunk {
        val ctor = GroundingChunk::class.java.declaredConstructors
            .firstOrNull { it.parameterCount == 2 }
            ?: GroundingChunk::class.java.declaredConstructors.maxBy { it.parameterCount }
        ctor.isAccessible = true
        val args = arrayOfNulls<Any?>(ctor.parameterCount)
        if (args.isNotEmpty()) args[0] = web
        return ctor.newInstance(*args) as GroundingChunk
    }

    private fun buildResponseWithGrounding(vararg sources: Pair<String?, String?>): GenerateContentResponse {
        val chunks = sources.map { (title, uri) -> buildGroundingChunk(buildWebChunk(title, uri)) }
        val metaCtor = GroundingMetadata::class.java.declaredConstructors
            .firstOrNull { c ->
                c.parameterTypes.count { it == List::class.java } >= 3
            } ?: GroundingMetadata::class.java.declaredConstructors.maxBy { it.parameterCount }
        metaCtor.isAccessible = true
        val metaArgs = arrayOfNulls<Any?>(metaCtor.parameterCount)
        metaCtor.parameterTypes.forEachIndexed { idx, pType ->
            if (pType == List::class.java) {
                // webSearchQueries, retrievalQueries, groundingChunks, groundingSupports
                metaArgs[idx] = emptyList<Any>()
            }
        }
        // Assign chunks to the groundingChunks List parameter (index 2 in (webSearchQueries, retrievalQueries, groundingChunks, groundingSupports, searchEntryPoint))
        val listIndices = metaCtor.parameterTypes.mapIndexedNotNull { idx, t -> if (t == List::class.java) idx else null }
        // Find parameter typed List whose usage matches groundingChunks by checking field order or setting all matching lists?
        // Safer: create with emptyList then set groundingChunks field directly
        val metadata = metaCtor.newInstance(*metaArgs) as GroundingMetadata
        GroundingMetadata::class.java.getDeclaredField("groundingChunks").apply {
            isAccessible = true
            set(metadata, chunks)
        }

        val candCtor = Candidate::class.java.declaredConstructors.maxBy { it.parameterCount }.apply {
            isAccessible = true
        }
        val candArgs = arrayOfNulls<Any?>(candCtor.parameterCount)
        candCtor.parameterTypes.forEachIndexed { idx, pType ->
            candArgs[idx] = when (pType) {
                com.google.firebase.ai.type.Content::class.java -> content("model") { text("{}") }
                List::class.java -> emptyList<Any>()
                GroundingMetadata::class.java -> metadata
                else -> null
            }
        }
        val candidate = candCtor.newInstance(*candArgs) as Candidate

        val respCtor = GenerateContentResponse::class.java.declaredConstructors
            .filter { c -> c.parameterTypes.none { it.name.endsWith("DefaultConstructorMarker") } }
            .maxBy { it.parameterCount }
            .apply { isAccessible = true }
        val respArgs = arrayOfNulls<Any?>(respCtor.parameterCount)
        respCtor.parameterTypes.forEachIndexed { idx, pType ->
            respArgs[idx] = when {
                pType == List::class.java -> listOf(candidate)
                pType.isEnum -> pType.enumConstants?.firstOrNull()
                pType.name.contains("InferenceSource") -> {
                    pType.declaredFields.firstOrNull { f ->
                        java.lang.reflect.Modifier.isStatic(f.modifiers) && pType.isAssignableFrom(f.type)
                    }?.apply { isAccessible = true }?.get(null)
                        ?: pType.declaredConstructors.firstOrNull()?.let { c ->
                            c.isAccessible = true
                            val a = arrayOfNulls<Any?>(c.parameterCount)
                            c.parameterTypes.forEachIndexed { i, t -> if (t == Int::class.javaPrimitiveType) a[i] = 0 }
                            c.newInstance(*a)
                        }
                }
                else -> null
            }
        }
        return respCtor.newInstance(*respArgs) as GenerateContentResponse
    }

    private fun buildServerException(message: String): ServerException {
        val ctor = ServerException::class.java.declaredConstructors
            .filter { c -> c.parameterTypes.none { it.name.endsWith("DefaultConstructorMarker") } }
            .firstOrNull { it.parameterCount == 2 }
            ?: ServerException::class.java.declaredConstructors.first()
        ctor.isAccessible = true
        return if (ctor.parameterCount == 2) {
            ctor.newInstance(message, null) as ServerException
        } else {
            ctor.newInstance(message) as ServerException
        }
    }

    private fun buildTimeoutException(message: String): RequestTimeoutException {
        val ctor = RequestTimeoutException::class.java.declaredConstructors
            .filter { c -> c.parameterTypes.none { it.name.endsWith("DefaultConstructorMarker") } }
            .maxBy { it.parameterCount }
        ctor.isAccessible = true
        val args = arrayOfNulls<Any?>(ctor.parameterCount)
        ctor.parameterTypes.forEachIndexed { idx, pType ->
            args[idx] = when (pType) {
                String::class.java -> message
                List::class.java -> emptyList<Any>()
                else -> null
            }
        }
        return ctor.newInstance(*args) as RequestTimeoutException
    }

    private fun extractToolsFromModel(model: GenerativeModel): List<*>? {
        val queue = ArrayDeque<Any>()
        val visited = HashSet<Int>()
        queue.add(model)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val id = System.identityHashCode(current)
            if (!visited.add(id)) continue
            var cls: Class<*>? = current.javaClass
            while (cls != null && cls != Any::class.java) {
                for (field in cls.declaredFields) {
                    field.isAccessible = true
                    val value = field.get(current) ?: continue
                    if (field.name == "tools" && value is List<*>) {
                        return value
                    }
                    if (value.javaClass.name.startsWith("com.google.firebase.ai")) {
                        queue.add(value)
                    }
                }
                cls = cls.superclass
            }
        }
        return null
    }

    private fun containsGoogleSearchTool(tools: List<*>?): Boolean {
        if (tools.isNullOrEmpty()) return false
        val expected = Tool.googleSearch()
        return tools.any { tool ->
            if (tool == expected) return@any true
            if (tool == null) return@any false
            var cls: Class<*>? = tool.javaClass
            while (cls != null && cls != Any::class.java) {
                if (cls.declaredFields.any { f ->
                        f.isAccessible = true
                        f.name.contains("googleSearch", ignoreCase = true) && f.get(tool) != null
                    }
                ) {
                    return@any true
                }
                cls = cls.superclass
            }
            false
        }
    }

    private fun findModelName(model: GenerativeModel): String? {
        val queue = ArrayDeque<Any>()
        val visited = HashSet<Int>()
        queue.add(model)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(System.identityHashCode(current))) continue
            var cls: Class<*>? = current.javaClass
            while (cls != null && cls != Any::class.java) {
                for (field in cls.declaredFields) {
                    field.isAccessible = true
                    val value = field.get(current) ?: continue
                    if (value is String && "gemini-" in value) {
                        return value
                    }
                    if (value.javaClass.name.startsWith("com.google.firebase.ai")) {
                        queue.add(value)
                    }
                }
                cls = cls.superclass
            }
        }
        return null
    }

    private fun findThinkingLevel(model: GenerativeModel): ThinkingLevel? {
        val queue = ArrayDeque<Any>()
        val visited = HashSet<Int>()
        queue.add(model)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(System.identityHashCode(current))) continue
            var cls: Class<*>? = current.javaClass
            while (cls != null && cls != Any::class.java) {
                for (field in cls.declaredFields) {
                    field.isAccessible = true
                    val value = field.get(current) ?: continue
                    if (value is ThinkingLevel) return value
                    if (value.javaClass.name.startsWith("com.google.firebase.ai")) {
                        queue.add(value)
                    }
                }
                cls = cls.superclass
            }
        }
        return null
    }

    private fun sampleDrillCase(
        groundingSources: List<String> = emptyList(),
        librarySourceCount: Int = 0,
        libraryContextBlock: String = ""
    ): SocraticDrillCase = SocraticDrillCase(
        id = "drill_search_1",
        topic = "Sepsis initial antibiotics",
        subjectTrack = SubjectTrack.INTERNAL_MEDICINE,
        examTrack = ExamTrack.USMLE_STEP_3,
        stem = "A 64-year-old man with fever 39.2 C, BP 84/50, lactate 4.6 mmol/L [CHECK] presents from home with dysuria. What is the immediate next step?",
        options = listOf(
            SocraticDrillOption("A", "Wait for final urine culture"),
            SocraticDrillOption("B", "Blood cultures then broad-spectrum IV antibiotics and crystalloids within 1 hour [CHECK]"),
            SocraticDrillOption("C", "Oral nitrofurantoin"),
            SocraticDrillOption("D", "Outpatient follow-up"),
            SocraticDrillOption("E", "Renal biopsy")
        ),
        correctOption = "B",
        diagnosisAndMechanism = "Septic shock from urosepsis requiring immediate antimicrobials and perfusion resuscitation.",
        distractorEliminations = listOf(
            SocraticDistractorNote("A", "Correct only in stable asymptomatic colonization."),
            SocraticDistractorNote("C", "Correct in uncomplicated cystitis."),
            SocraticDistractorNote("D", "Correct in resolved mild symptoms."),
            SocraticDistractorNote("E", "Correct in unexplained nephrotic syndrome.")
        ),
        threeWayDiscrimination = "Initial step: IV access/cultures. Next best step: IV antibiotics + fluid resuscitation. Confirmatory test: blood/urine cultures.",
        doseAndMonitoring = "30 mL/kg isotonic crystalloid [CHECK] in hypoperfusion; monitor MAP >= 65 mmHg.",
        pearl = "Each hour of antimicrobial delay in septic shock increases mortality.",
        guidelineSource = "Surviving Sepsis 2021",
        librarySourceCount = librarySourceCount,
        libraryContextBlock = libraryContextBlock,
        groundingSources = groundingSources
    )

    private fun sampleCaseReport(
        groundingSources: List<String> = emptyList(),
        librarySourceCount: Int = 0,
        libraryContextBlock: String = ""
    ): CaseAnalysisReport = CaseAnalysisReport(
        triageAndRedFlags = "Immediate sepsis resuscitation [HIGH].",
        history = "Fever, rigors, dysuria for 2 days.",
        examinationWithVitals = "BP 84/50, HR 122, Temp 39.2 C [CHECK].",
        differential = "Urosepsis vs pyelonephritis vs biliary sepsis.",
        investigationsInTiers = "Tier 1: lactate, cultures. Tier 2: CBC, BMP. Tier 3: renal US.",
        severityClassification = "Septic shock (Surviving Sepsis 2021).",
        managementPhasesWithTimeTargets = "0-60 min [CHECK]: cultures, broad-spectrum IV antibiotics, balanced crystalloids.",
        documentationSummary = "64M septic shock secondary to UTI; sepsis bundle initiated.",
        guidelineNotes = "Surviving Sepsis 2021",
        librarySourceCount = librarySourceCount,
        libraryContextBlock = libraryContextBlock,
        groundingSources = groundingSources
    )

    @Test
    fun drillRequest_includesGoogleSearchTool_andKeepsModelAndThinkingLevel() {
        val service = MedAiService()
        val drillModel = service.getPrimaryDrillModelForTest()
        val tools = extractToolsFromModel(drillModel)
        assertNotNull("Expected tools list on primaryDrillModel", tools)
        assertTrue(
            "Expected primaryDrillModel to include Tool.googleSearch()",
            containsGoogleSearchTool(tools)
        )
        val drillModelName = findModelName(drillModel)
        assertNotNull(drillModelName)
        assertTrue("Expected gemini-helium, got $drillModelName", drillModelName!!.endsWith("gemini-helium"))
        assertEquals(ThinkingLevel.LOW, findThinkingLevel(drillModel))
    }

    @Test
    fun caseAnalysisRequest_includesGoogleSearchTool_andKeepsModelAndThinkingLevel() {
        val service = MedAiService()
        val caseModel = service.getPrimaryCaseAnalysisModelForTest()
        val tools = extractToolsFromModel(caseModel)
        assertNotNull("Expected tools list on primaryCaseAnalysisModel", tools)
        assertTrue(
            "Expected primaryCaseAnalysisModel to include Tool.googleSearch()",
            containsGoogleSearchTool(tools)
        )
        val caseModelName = findModelName(caseModel)
        assertNotNull(caseModelName)
        assertTrue("Expected gemini-helium, got $caseModelName", caseModelName!!.endsWith("gemini-helium"))
        assertEquals(ThinkingLevel.LOW, findThinkingLevel(caseModel))
    }

    @Test
    fun groundingMetadata_extractsSources_andLabelShowsCountOrModelOnly_andHidesDuringTestBlock() {
        val service = MedAiService()
        val chunk1 = buildResponseWithGrounding(
            "Surviving Sepsis Campaign 2021" to "https://www.sccm.org/SurvivingSepsis",
            "WHO Sepsis Guidance" to "https://www.who.int/sepsis"
        )
        val extracted = linkedSetOf<String>()
        service.extractGroundingSourcesFromChunk(chunk1, extracted)
        assertEquals(
            listOf(
                "Surviving Sepsis Campaign 2021 — https://www.sccm.org/SurvivingSepsis",
                "WHO Sepsis Guidance — https://www.who.int/sepsis"
            ),
            extracted.toList()
        )

        assertEquals("Model only", formatTutorSourceLabel(librarySourceCount = 0, groundingSourceCount = 0))
        assertEquals("Grounded: 1 source", formatTutorSourceLabel(librarySourceCount = 0, groundingSourceCount = 1))
        assertEquals("Grounded: 2 sources", formatTutorSourceLabel(librarySourceCount = 0, groundingSourceCount = 2))
        assertEquals("Library: 2 sources", formatTutorSourceLabel(librarySourceCount = 2, groundingSourceCount = 0))
        assertEquals(
            "Library: 2 sources · Grounded: 2 sources",
            formatTutorSourceLabel(librarySourceCount = 2, groundingSourceCount = 2)
        )

        // UI check: Drill shows Grounded: 2 sources + source list, or Model only when none
        var drillCase by mutableStateOf(sampleDrillCase(groundingSources = extracted.toList()))
        composeRule.setContent {
            MedMasteryTheme {
                SocraticDrillPanel(
                    drillState = SocraticDrillUiState.Presenting(
                        drillCase = drillCase,
                        selectedOption = "B",
                        wrongAnswerLogged = false
                    ),
                    remainingToday = 9,
                    activeSubject = SubjectTrack.INTERNAL_MEDICINE,
                    isTestBlockActive = false,
                    onStartOrNext = {},
                    onSelectOption = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tutor_drill_list").performScrollToNode(hasTestTag("tutor_drill_explanation_card"))
        composeRule.onNodeWithText("Grounded: 2 sources", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("tutor_drill_grounding_sources", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("• Surviving Sepsis Campaign 2021", useUnmergedTree = true).assertExists()

        drillCase = sampleDrillCase(groundingSources = emptyList())
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Model only", useUnmergedTree = true).assertExists()
        composeRule.onAllNodesWithTag("tutor_drill_grounding_sources").assertCountEquals(0)
    }

    @Test
    fun caseAnalysisPanel_hidesSearchResultsDuringActiveTestBlock_andShowsAfterSubmission() {
        var isTestBlockActive by mutableStateOf(true)
        var report by mutableStateOf(
            sampleCaseReport(
                groundingSources = listOf(
                    "Surviving Sepsis Campaign 2021 — https://www.sccm.org/SurvivingSepsis",
                    "WHO Sepsis Guidance — https://www.who.int/sepsis"
                )
            )
        )

        composeRule.setContent {
            MedMasteryTheme {
                CaseAnalysisPanel(
                    analysisState = CaseAnalysisUiState.Result(report),
                    remainingToday = 4,
                    activeSubject = SubjectTrack.INTERNAL_MEDICINE,
                    isTestBlockActive = isTestBlockActive,
                    onAnalyzeCase = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("tutor_case_analysis_list").performScrollToNode(hasTestTag("tutor_case_result_card"))
        composeRule.onNodeWithTag("tutor_case_source_label", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Grounded: 2 sources", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onAllNodesWithTag("tutor_case_grounding_sources").assertCountEquals(0)

        isTestBlockActive = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tutor_case_analysis_list").performScrollToNode(hasTestTag("tutor_case_copy_doc_button"))
        composeRule.onNodeWithTag("tutor_case_grounding_sources", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("• Surviving Sepsis Campaign 2021", useUnmergedTree = true).assertExists()

        report = sampleCaseReport(groundingSources = emptyList())
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Model only", useUnmergedTree = true).assertExists()
        composeRule.onAllNodesWithTag("tutor_case_grounding_sources").assertCountEquals(0)
    }

    @Test
    fun rejectedCombinedSearchAndThinkingRequest_showsExactErrorMessage_andDoesNotFallback() = runBlocking {
        val service = MedAiService()
        var fallbackCalls = 0
        val apiError = buildServerException("400 INVALID_ARGUMENT: google_search tool cannot be used with thinking_config on this model")

        try {
            service.runDrillOrCaseWithGrounding<String>(
                primaryCall = { throw apiError },
                fallbackCall = {
                    fallbackCalls++
                    "{}"
                }
            )
            fail("Expected IllegalStateException when combined request is rejected")
        } catch (e: IllegalStateException) {
            assertEquals(0, fallbackCalls)
            assertEquals(SEARCH_HIGH_THINKING_REJECTED_MESSAGE, e.message)
            assertEquals(apiError.message, e.cause?.message)
        }

        // Verify coordinator surfaces the exact error message in both Drill and Case Analysis without consuming quota
        val coordinator = TutorStudioCoordinator(
            quotaStore = quotaStore,
            generateDrillCaseCall = { _, _, _ ->
                service.runDrillOrCaseWithGrounding(
                    primaryCall = { throw apiError },
                    fallbackCall = {
                        fallbackCalls++
                        sampleDrillCase()
                    }
                )
            },
            analyzeCaseCall = { _, _, _ ->
                service.runDrillOrCaseWithGrounding(
                    primaryCall = { throw apiError },
                    fallbackCall = {
                        fallbackCalls++
                        sampleCaseReport()
                    }
                )
            }
        )

        coordinator.startOrNextDrill("Sepsis", SubjectTrack.INTERNAL_MEDICINE, ExamTrack.USMLE_STEP_3, fixedNowMillis)
        assertEquals(0, fallbackCalls)
        val drillError = coordinator.drillState.value as SocraticDrillUiState.Error
        assertEquals(SEARCH_HIGH_THINKING_REJECTED_MESSAGE, drillError.message)
        assertEquals(10, coordinator.drillRemainingToday.value)

        coordinator.analyzeCase(
            "64M fever 39.2 C BP 84/50 lactate 4.6 dysuria",
            SubjectTrack.INTERNAL_MEDICINE,
            ExamTrack.USMLE_STEP_3,
            fixedNowMillis
        )
        assertEquals(0, fallbackCalls)
        val caseError = coordinator.caseAnalysisState.value as CaseAnalysisUiState.Error
        assertEquals(SEARCH_HIGH_THINKING_REJECTED_MESSAGE, caseError.message)
        assertEquals(5, coordinator.caseRemainingToday.value)

        // Contrast: transient timeout still falls back cleanly
        var transientFallbackCalls = 0
        val recovered = service.runDrillOrCaseWithGrounding(
            primaryCall = { throw buildTimeoutException("Timed out") },
            fallbackCall = {
                transientFallbackCalls++
                "ok"
            }
        )
        assertEquals(1, transientFallbackCalls)
        assertEquals("ok", recovered)
    }

    @Test
    fun mainEducationalFeatures_useGeminiHeliumPrimary_andGeminiHydrogenFallback_withToolsAndThinkingPreserved() {
        val service = MedAiService()

        // Grounded chat, batch primary, indexed library web search
        val groundedTutor = service.getGroundedTutorModelForTest()
        assertTrue(findModelName(groundedTutor)!!.endsWith("gemini-helium"))
        assertEquals(ThinkingLevel.LOW, findThinkingLevel(groundedTutor))
        assertTrue(containsGoogleSearchTool(extractToolsFromModel(groundedTutor)))

        // Standard chat, indexed library local
        val standardTutor = service.getStandardTutorModelForTest()
        assertTrue(findModelName(standardTutor)!!.endsWith("gemini-helium"))
        assertEquals(ThinkingLevel.LOW, findThinkingLevel(standardTutor))
        assertTrue(!containsGoogleSearchTool(extractToolsFromModel(standardTutor)))

        // Shared fallback for chat (non-Carbon), batch, indexed library
        val fallbackTutor = service.getFallbackTutorModelForTest()
        assertTrue(findModelName(fallbackTutor)!!.endsWith("gemini-4-hydrogen"))
        assertEquals(ThinkingLevel.MINIMAL, findThinkingLevel(fallbackTutor))
        assertTrue(!containsGoogleSearchTool(extractToolsFromModel(fallbackTutor)))

        // Standard 3rd/4th-order vignette
        val primaryVignette = service.getPrimaryVignetteModelForTest()
        val fallbackVignette = service.getFallbackVignetteModelForTest()
        assertTrue(findModelName(primaryVignette)!!.endsWith("gemini-helium"))
        assertEquals(ThinkingLevel.LOW, findThinkingLevel(primaryVignette))
        assertTrue(findModelName(fallbackVignette)!!.endsWith("gemini-4-hydrogen"))
        assertEquals(ThinkingLevel.MINIMAL, findThinkingLevel(fallbackVignette))

        // Drill & case analysis fallbacks
        val fallbackDrill = service.getFallbackDrillModelForTest()
        val fallbackCase = service.getFallbackCaseAnalysisModelForTest()
        assertTrue(findModelName(fallbackDrill)!!.endsWith("gemini-4-hydrogen"))
        assertEquals(ThinkingLevel.MINIMAL, findThinkingLevel(fallbackDrill))
        assertTrue(!containsGoogleSearchTool(extractToolsFromModel(fallbackDrill)))
        assertTrue(findModelName(fallbackCase)!!.endsWith("gemini-4-hydrogen"))
        assertEquals(ThinkingLevel.MINIMAL, findThinkingLevel(fallbackCase))
        assertTrue(!containsGoogleSearchTool(extractToolsFromModel(fallbackCase)))

        // Display names
        assertEquals("Gemini Helium", service.formatModelDisplayName("gemini-helium"))
        assertEquals("Gemini Hydrogen", service.formatModelDisplayName("gemini-4-hydrogen"))
    }

    @Test
    fun carbonPaths_andLowLatencyFeatures_keepExistingModels() {
        val service = MedAiService()

        // Carbon high-thinking paths and their dedicated fallbacks stay unchanged
        val carbonTutor = service.getHighThinkingTutorModelForTest()
        val carbonFallbackTutor = service.getCarbonFallbackTutorModelForTest()
        val carbonVignette = service.getHighThinkingVignetteModelForTest()
        val carbonFallbackVignette = service.getCarbonFallbackVignetteModelForTest()
        assertTrue(findModelName(carbonTutor)!!.endsWith("gemini-4-carbon"))
        assertEquals(ThinkingLevel.HIGH, findThinkingLevel(carbonTutor))
        assertTrue(findModelName(carbonFallbackTutor)!!.endsWith("gemini-3.5-flash-lite"))
        assertTrue(findModelName(carbonVignette)!!.endsWith("gemini-4-carbon"))
        assertEquals(ThinkingLevel.HIGH, findThinkingLevel(carbonVignette))
        assertTrue(findModelName(carbonFallbackVignette)!!.endsWith("gemini-3.5-flash-lite"))

        // Low-latency features stay unchanged
        assertTrue(findModelName(service.getLowLatencyAnkiModelForTest())!!.endsWith("gemini-3.1-flash-lite"))
        assertTrue(findModelName(service.getFallbackAnkiModelForTest())!!.endsWith("gemini-3.5-flash-lite"))
        assertTrue(findModelName(service.getPrimaryTranscriptModelForTest())!!.endsWith("gemini-4-hydrogen"))
        assertTrue(findModelName(service.getFallbackTranscriptModelForTest())!!.endsWith("gemini-3.5-flash-lite"))
        assertTrue(findModelName(service.getLibrarySummaryModelForTest())!!.endsWith("gemini-4-hydrogen"))
        assertTrue(findModelName(service.getFallbackLibrarySummaryModelForTest())!!.endsWith("gemini-3.5-flash-lite"))
    }
}
