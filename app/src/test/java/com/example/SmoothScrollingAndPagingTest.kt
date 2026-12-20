package com.example

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AnkiCardEntity
import com.example.data.local.AnkiDeckImportSummary
import com.example.data.local.AnkiDeckImportUiState
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.MedRepository
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.QBANK_PAGE_SIZE
import com.example.data.local.QBANK_PREFETCH_DISTANCE
import com.example.data.local.SkippedMediaDetail
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteEntity
import com.example.data.model.AnkiCardTrack
import com.example.data.model.AnkiDeckSourceFormat
import com.example.data.model.QBankSourceFilter
import com.example.data.model.SubjectTrack
import com.example.ui.AiTaskState
import com.example.ui.components.AnkiPlainTextFormatter
import com.example.ui.screens.AnkiStudioScreen
import com.example.ui.state.buildAnkiStudioUiData
import com.example.ui.theme.MedMasteryTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class SmoothScrollingAndPagingTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: MedMasteryDatabase
    private lateinit var repository: MedRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = MedRepository(db, context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun makeVignette(
        id: String,
        subjectTrackId: String = SubjectTrack.INTERNAL_MEDICINE.id,
        examTracksCsv: String = "ERMP_2027",
        title: String = "Case $id",
        stem: String = "A patient presents with chest pain for $id.",
        createdAt: Long = 1_700_000_000_000L
    ): VignetteEntity = VignetteEntity(
        id = id,
        subjectTrackId = subjectTrackId,
        examTracksCsv = examTracksCsv,
        confidenceTag = "HIGH",
        title = title,
        clinicalVignette = stem,
        optionA = "Option A",
        optionB = "Option B",
        optionC = "Option C",
        optionD = "Option D",
        optionE = "Option E",
        correctOption = "A",
        phase1ProbeHint = "Hint",
        phase2DeductiveChain = "Chain",
        phase3DistractorAudit = "A||Right;;B||Wrong",
        phase4RevisionRows = "Param||Intl||Local",
        ethiopianVsInternational = "Note",
        phase5SynapseLink = "Link",
        similarConceptFollowup = "Followup",
        isAiGenerated = false,
        createdAt = createdAt
    )

    private fun kotlinReferenceFilter(
        allVignettes: List<VignetteEntity>,
        subjectId: String?,
        sourceFilter: QBankSourceFilter,
        searchQuery: String
    ): List<VignetteEntity> {
        val trimmed = searchQuery.trim().lowercase()
        return allVignettes
            .filter { v ->
                val matchesSubject = subjectId == null || v.subjectTrackId == subjectId
                val matchesSource = when (sourceFilter) {
                    QBankSourceFilter.ALL -> true
                    QBankSourceFilter.STEP_3 -> !v.id.startsWith("ermp_") && !v.id.startsWith("emle_2021_")
                    QBankSourceFilter.ERMP_2022 -> v.id.startsWith("ermp_2022_")
                    QBankSourceFilter.ERMP_2021 -> v.id.startsWith("ermp_2021_")
                    QBankSourceFilter.ERMP_2020 -> v.id.startsWith("ermp_2020_")
                    QBankSourceFilter.ERMP_2019 -> v.id.startsWith("ermp_2019_")
                    QBankSourceFilter.EMLE_2021 -> v.id.startsWith("emle_2021_")
                }
                val matchesSearch = trimmed.isEmpty() ||
                    v.title.lowercase().contains(trimmed) ||
                    v.clinicalVignette.lowercase().contains(trimmed) ||
                    v.examTracksCsv.lowercase().contains(trimmed) ||
                    v.id.lowercase().contains(trimmed)
                matchesSubject && matchesSource && matchesSearch
            }
            .sortedWith(compareByDescending<VignetteEntity> { it.createdAt }.thenBy { it.id })
    }

    private fun collectWebViews(view: View): List<WebView> {
        if (view is WebView) return listOf(view)
        if (view !is ViewGroup) return emptyList()
        val found = mutableListOf<WebView>()
        for (i in 0 until view.childCount) {
            found += collectWebViews(view.getChildAt(i))
        }
        return found
    }

    @Test
    fun qbankPagingSource_loadsFirstPageOnlyWithoutLoadingAllItems() = runBlocking {
        assertEquals(30, QBANK_PAGE_SIZE)
        assertEquals(10, QBANK_PREFETCH_DISTANCE)

        val baseTime = 1_700_000_000_000L
        val seeded = (1..95).map { index ->
            makeVignette(
                id = "step3_q_${index.toString().padStart(3, '0')}",
                title = "Cardiology Vignette $index",
                createdAt = baseTime + (95 - index) * 1_000L
            )
        }
        db.vignetteDao().insertAll(seeded)

        val fullList = db.vignetteDao().observeAllVignettes().first()
        assertEquals(95, fullList.size)

        val pagingSource = db.vignetteDao().pagingVignettesFiltered(
            subjectId = null,
            sourceKey = QBankSourceFilter.ALL.name,
            searchQuery = ""
        )
        val firstPage = pagingSource.load(
            PagingSource.LoadParams.Refresh(
                key = null,
                loadSize = QBANK_PAGE_SIZE,
                placeholdersEnabled = false
            )
        ) as PagingSource.LoadResult.Page

        assertEquals(30, firstPage.data.size)
        assertNull(firstPage.prevKey)
        assertEquals(30, firstPage.nextKey)
        assertEquals(fullList.take(30).map { it.id }, firstPage.data.map { it.id })

        val secondPage = pagingSource.load(
            PagingSource.LoadParams.Append(
                key = firstPage.nextKey!!,
                loadSize = QBANK_PAGE_SIZE,
                placeholdersEnabled = false
            )
        ) as PagingSource.LoadResult.Page

        assertEquals(30, secondPage.data.size)
        assertEquals(30, secondPage.prevKey)
        assertEquals(60, secondPage.nextKey)
        assertEquals(fullList.drop(30).take(30).map { it.id }, secondPage.data.map { it.id })
    }

    @Test
    fun qbankSqlSearchAndFilters_returnSameItemsAsFullQuery() = runBlocking {
        val baseTime = 1_700_000_000_000L
        val seeded = listOf(
            makeVignette("step3_1", SubjectTrack.INTERNAL_MEDICINE.id, "USMLE_3", "Acute STEMI", "Substernal pressure with ST elevation", baseTime + 9000),
            makeVignette("ermp_2022_01", SubjectTrack.INTERNAL_MEDICINE.id, "ERMP_2027", "Severe Malaria", "Plasmodium falciparum in Ethiopia", baseTime + 8000),
            // Decoy with 'X' instead of '_' to verify SQL uses literal INSTR matching, not LIKE wildcard '_'
            makeVignette("ermpX2022_decoy", SubjectTrack.INTERNAL_MEDICINE.id, "ERMP_2027", "Wildcard Decoy", "Should stay in STEP_3, not ERMP_2022", baseTime + 7500),
            makeVignette("ermp_2021_01", SubjectTrack.SURGERY.id, "ERMP_2027", "Acute Appendicitis", "RLQ tenderness and leukocytosis", baseTime + 7000),
            makeVignette("ermp_2020_01", SubjectTrack.PEDIATRICS.id, "ERMP_2027", "Bronchiolitis", "Infant with wheezing and RSV", baseTime + 6000),
            makeVignette("ermp_2019_01", SubjectTrack.GYNOBS.id, "ERMP_2027", "Preeclampsia", "Hypertension and proteinuria in pregnancy", baseTime + 5000),
            makeVignette("emle_2021_01", SubjectTrack.SURGERY.id, "ERMP_2027,EMLE", "Tension Pneumothorax", "Absent breath sounds and tracheal deviation", baseTime + 4000),
            makeVignette("ermp_2022_02", SubjectTrack.SURGERY.id, "ERMP_2027", "Perforated Peptic Ulcer", "Rigid abdomen and free air under diaphragm", baseTime + 3000)
        )
        db.vignetteDao().insertAll(seeded)

        val allItems = db.vignetteDao().observeAllVignettes().first()

        val testCases = listOf(
            Triple(null, QBankSourceFilter.ALL, ""),
            Triple(null, QBankSourceFilter.STEP_3, ""),
            Triple(null, QBankSourceFilter.ERMP_2022, ""),
            Triple(null, QBankSourceFilter.ERMP_2021, ""),
            Triple(null, QBankSourceFilter.ERMP_2020, ""),
            Triple(null, QBankSourceFilter.ERMP_2019, ""),
            Triple(null, QBankSourceFilter.EMLE_2021, ""),
            Triple(SubjectTrack.SURGERY.id, QBankSourceFilter.ALL, ""),
            Triple(SubjectTrack.INTERNAL_MEDICINE.id, QBankSourceFilter.ERMP_2022, ""),
            Triple(null, QBankSourceFilter.ALL, "pneumothorax"),
            Triple(null, QBankSourceFilter.ALL, "ETHIOPIA"),
            Triple(null, QBankSourceFilter.ALL, "emle"),
            Triple(null, QBankSourceFilter.ALL, "ermp_2022_"),
            Triple(null, QBankSourceFilter.ALL, "no_match_xyz")
        )

        for ((subjectId, source, query) in testCases) {
            val expectedIds = kotlinReferenceFilter(allItems, subjectId, source, query).map { it.id }
            val sqlFullIds = repository.queryVignettesFilteredOnce(subjectId, source, query).map { it.id }
            val pagedResult = db.vignetteDao()
                .pagingVignettesFiltered(subjectId, source.name, query.trim())
                .load(PagingSource.LoadParams.Refresh(null, loadSize = 50, placeholdersEnabled = false))
                as PagingSource.LoadResult.Page
            val pagedIds = pagedResult.data.map { it.id }

            assertEquals("SQL mismatch for ($subjectId, $source, '$query')", expectedIds, sqlFullIds)
            assertEquals("Paging mismatch for ($subjectId, $source, '$query')", expectedIds, pagedIds)
        }
    }

    @Test
    fun qbankCountsAndExistingData_attemptsNotesAndAnkiCardsRemainUnchanged() = runBlocking {
        val v1 = makeVignette("step3_keep_1", SubjectTrack.INTERNAL_MEDICINE.id, title = "DKA Management", createdAt = 100L)
        val v2 = makeVignette("ermp_2022_keep_2", SubjectTrack.SURGERY.id, title = "Trauma Survey", createdAt = 200L)
        db.vignetteDao().insertAll(listOf(v1, v2))

        val attempt = VignetteAttemptEntity(
            vignetteId = v1.id,
            subjectTrackId = v1.subjectTrackId,
            selectedOption = "A",
            isCorrect = true,
            timeSpentSeconds = 42,
            isUnanswered = false,
            attemptedAt = 1_700_000_010_000L
        )
        db.vignetteAttemptDao().upsertAttempt(attempt)

        val note = NotebookNoteEntity(
            id = "note_keep_1",
            notebookId = "nb_im",
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            title = "Hyperkalemia Protocol",
            speakerFaculty = "Dr. Test",
            examFocus = "ERMP 2027",
            primaryTopics = "Electrolytes",
            auditFlag = "VERIFIED",
            confidenceTag = "HIGH",
            cleanedMarkdown = "Stabilize cardiac membrane with IV calcium.",
            auditCorrectionNote = "",
            isBookmarked = true,
            createdAt = 1_700_000_020_000L
        )
        db.notebookNoteDao().insert(note)

        val card = AnkiCardEntity(
            id = "card_keep_1",
            track = AnkiCardTrack.CLOZE_TSV.name,
            subjectTrackId = SubjectTrack.INTERNAL_MEDICINE.id,
            front = "First-line for anaphylaxis: {{c1::IM epinephrine}}",
            back = "IM epinephrine 0.3–0.5 mg [CHECK]",
            extra = "Mid-outer thigh",
            confidenceTag = "HIGH",
            isMastered = false,
            createdAt = 1_700_000_030_000L
        )
        db.ankiCardDao().insert(card)

        // Read via new SQL count & paging APIs
        assertEquals(2, repository.observeTotalVignetteCount().first())
        val sourceCounts = repository.observeSourceVignetteCounts().first()
        assertEquals(2, sourceCounts[QBankSourceFilter.ALL])
        assertEquals(1, sourceCounts[QBankSourceFilter.STEP_3])
        assertEquals(1, sourceCounts[QBankSourceFilter.ERMP_2022])
        assertEquals(1, repository.observeFilteredAttemptedCount(null, QBankSourceFilter.ALL, "").first())
        assertEquals(1, repository.observeFilteredAttemptedCount(SubjectTrack.INTERNAL_MEDICINE.id, QBankSourceFilter.STEP_3, "DKA").first())
        assertEquals(0, repository.observeFilteredAttemptedCount(SubjectTrack.SURGERY.id, QBankSourceFilter.ERMP_2022, "").first())

        val uiData = buildAnkiStudioUiData(db.ankiCardDao().getAllOnce(), emptyMap())
        assertEquals(1, uiData.clozeTrackCards.size)

        // Verify all existing records are unchanged
        assertEquals(attempt, db.vignetteAttemptDao().getAllOnce().single())
        assertEquals(note, db.notebookNoteDao().getAllOnce().single())
        assertEquals(card, db.ankiCardDao().getById(card.id))
    }

    @Test
    fun ankiPlainTextFormatter_stripsHtmlReplacesImagesAndMasksCloze() {
        val frontHtml = """<div><b>Diagnosis:</b> {{c1::Graves disease::autoimmune}} seen with <img src="media/thyroid%20scan.png?v=2"> and [sound:bruit.mp3]</div>"""
        val maskedFront = AnkiPlainTextFormatter.formatFrontPlainText(frontHtml, maskCloze = true)
        assertFalse(maskedFront.contains("<b>"))
        assertFalse(maskedFront.contains("<img"))
        assertFalse(maskedFront.contains("Graves disease"))
        assertTrue(maskedFront.contains("[...]"))
        assertTrue(maskedFront.contains("[Image: thyroid scan.png]"))
        assertTrue(maskedFront.contains("[Audio: bruit.mp3]"))

        val backPlain = AnkiPlainTextFormatter.formatBackPlainText(frontHtml)
        assertFalse(backPlain.contains("{{c1::"))
        assertTrue(backPlain.contains("Graves disease"))
        assertTrue(backPlain.contains("[Image: thyroid scan.png]"))
        assertEquals(listOf("thyroid scan.png"), AnkiPlainTextFormatter.extractImageFileNames(frontHtml))
    }

    @Test
    fun ankiListRows_containNoWebViewRenderPlainTextAndOpenWebViewOnlyInFullScreen() {
        val importedCard = AnkiCardEntity(
            id = "import_deck_endo_1",
            track = AnkiCardTrack.VIGNETTE_BASIC_HTML.name,
            subjectTrackId = "Endocrinology Deck",
            front = """<div><b>Hyperthyroid</b> case {{c1::propylthiouracil}}<br><img src="thyroid.png"></div>""",
            back = """<div>First-line in <i>1st trimester</i> pregnancy.</div>""",
            extra = "endocrine",
            confidenceTag = "HIGH",
            createdAt = 1_700_000_000_000L
        )
        val savedState = AnkiDeckImportUiState.Saved(
            summary = AnkiDeckImportSummary(
                deckName = "Endocrinology Deck",
                totalSaved = 1,
                skippedCount = 0,
                skippedAudioVideoCount = 1,
                skippedMediaDetails = listOf(
                    SkippedMediaDetail(
                        fileName = "heart_sound.mp3",
                        sizeBytes = 2048L,
                        reason = "Audio or video file",
                        isImage = false
                    )
                ),
                sourceFormat = AnkiDeckSourceFormat.APKG
            )
        )

        var rootView: View? = null
        composeRule.setContent {
            rootView = androidx.compose.ui.platform.LocalView.current
            MedMasteryTheme {
                AnkiStudioScreen(
                    cards = listOf(importedCard),
                    verifiedKeys = emptySet(),
                    ankiGenState = AiTaskState.Idle,
                    onToggleMastered = {},
                    onToggleVerified = { _, _ -> },
                    onDeleteCard = {},
                    onGenerateFastAnkiPair = { _, _ -> },
                    deckImportState = savedState
                )
            }
        }
        composeRule.waitForIdle()

        // Verify zero WebViews in the Android view hierarchy before tapping any card
        assertNotNull(rootView)
        assertEquals("List screen must not instantiate any WebView", 0, collectWebViews(rootView!!).size)

        // Verify flattened skipped media item renders inside parent anki_list
        composeRule.onNodeWithTag("anki_list")
            .performScrollToNode(hasTestTag("anki_deck_saved_skipped_media_item_0"))
        composeRule.onNodeWithTag("anki_deck_saved_skipped_media_item_0").assertIsDisplayed()

        // Scroll to imported card row and verify native plain text + zero WebView nodes
        composeRule.onNodeWithTag("anki_list")
            .performScrollToNode(hasTestTag("anki_card_import_deck_endo_1"))
        composeRule.onNodeWithTag("anki_card_import_deck_endo_1").performScrollTo().assertIsDisplayed()
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("anki_card_front_webview_import_deck_endo_1", useUnmergedTree = true)
                .fetchSemanticsNodes().size
        )
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("anki_card_back_webview_import_deck_endo_1", useUnmergedTree = true)
                .fetchSemanticsNodes().size
        )
        composeRule.onNodeWithTag("anki_card_front_text_import_deck_endo_1", useUnmergedTree = true)
            .assertIsDisplayed()

        val frontText = AnkiPlainTextFormatter.formatFrontPlainText(importedCard.front, maskCloze = true)
        assertTrue(frontText.contains("[Image: thyroid.png]"))
        assertTrue(frontText.contains("[...]"))

        // Tapping opens full-screen dialog which renders WebView
        composeRule.onNodeWithTag("anki_card_import_deck_endo_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("anki_card_front_webview_import_deck_endo_1", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("anki_fullscreen_reveal_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("anki_card_back_webview_import_deck_endo_1", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("anki_fullscreen_close_button").performClick()
        composeRule.waitForIdle()
    }
}
