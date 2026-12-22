package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AnkiCardEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.LibraryStorageAndExtractor
import com.example.data.local.MedMasteryDatabase
import com.example.data.local.NotebookNoteEntity
import com.example.data.local.SOURCE_IMAGE_NOT_SEARCHABLE_LABEL
import com.example.data.local.SOURCE_MAX_BYTES
import com.example.data.local.SOURCE_MULTIPART_RAR_MESSAGE
import com.example.data.local.SOURCE_WARN_BYTES
import com.example.data.local.SourceFileCandidate
import com.example.data.local.SourceImportResult
import com.example.data.local.SourceIndexOutcome
import com.example.data.local.SourceIndexer
import com.example.data.local.SourceIndexingStatus
import com.example.data.local.SourceIndexingStatusStore
import com.example.data.local.SourceLibraryRepository
import com.example.data.local.TutorMessageEntity
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.needsLargeFileWarning
import com.example.ui.screens.SourceLibraryScreen
import com.example.ui.theme.MedMasteryTheme
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class SourceLibraryExtendedFormatsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var storageDir: File
    private lateinit var db: MedMasteryDatabase
    private lateinit var statusStore: SourceIndexingStatusStore
    private lateinit var repository: SourceLibraryRepository
    private lateinit var indexer: SourceIndexer

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        storageDir = File(context.cacheDir, "test_ext_formats_${System.nanoTime()}").apply {
            mkdirs()
        }
        db = Room.inMemoryDatabaseBuilder(context, MedMasteryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        statusStore = SourceIndexingStatusStore(context)
        statusStore.clearAll()
        repository = SourceLibraryRepository(
            dao = db.sourceDocumentDao(),
            storageDir = storageDir,
            contentResolver = context.contentResolver,
            freeSpaceProvider = { 20L * 1024L * 1024L * 1024L }
        )
        indexer = SourceIndexer(
            context = context,
            sourceDocumentDao = db.sourceDocumentDao(),
            sourceChunkDao = db.sourceChunkDao(),
            statusStore = statusStore
        )
    }

    @After
    fun tearDown() {
        statusStore.clearAll()
        db.close()
        storageDir.deleteRecursively()
    }

    @Test
    fun txt_md_json_csv_utf8_importAndIndexByPageSizedChunks(): Unit = runBlocking {
        val longTxt = buildString {
            repeat(80) { idx ->
                append("Paragraph $idx: Sepsis bundle requires blood cultures, lactate measurement, and broad-spectrum antibiotics. ")
            }
        }
        val samples = listOf(
            Triple("sepsis.txt", "text/plain", longTxt),
            Triple("ward_pearls.md", "text/markdown", "# Cardiology\nSTEMI thrombolysis window is 12 hours when PCI unavailable [CHECK]."),
            Triple("formulary.json", "application/json", """{"drug":"vancomycin","target":"MRSA","note":"Monitor trough concentration"}"""),
            Triple("electrolytes.csv", "text/csv", "ion,range\npotassium,3.5-5.0 mEq/L\nsodium,135-145 mEq/L")
        )

        for ((fileName, mime, body) in samples) {
            val bytes = ("\uFEFF" + body).toByteArray(StandardCharsets.UTF_8)
            val imported = (repository.importCandidate(
                candidate = SourceFileCandidate(
                    uri = Uri.parse("content://test/$fileName"),
                    name = fileName,
                    mimeType = mime,
                    sizeBytes = bytes.size.toLong()
                ),
                streamOpener = { ByteArrayInputStream(bytes) }
            ) as SourceImportResult.Imported).entity

            val outcome = indexer.indexSource(imported)
            assertTrue("Expected Indexed for $fileName, got $outcome", outcome is SourceIndexOutcome.Indexed)
            val indexed = outcome as SourceIndexOutcome.Indexed
            assertTrue(indexed.pageCount >= 1)
            assertTrue(indexed.chunkCount >= 1)
        }

        // Long TXT spans multiple logical pages
        val txtChunks = db.sourceChunkDao().getBySourceId(
            db.sourceDocumentDao().getAllOnce().first { it.name == "sepsis.txt" }.id
        )
        assertTrue("Expected multiple logical pages for long TXT", txtChunks.maxOf { it.pageNumber } >= 2)

        assertTrue(indexer.search("lactate").any { it.sourceName == "sepsis.txt" })
        assertTrue(indexer.search("thrombolysis").any { it.sourceName == "ward_pearls.md" })
        assertTrue(indexer.search("vancomycin").any { it.sourceName == "formulary.json" })
        assertTrue(indexer.search("potassium").any { it.sourceName == "electrolytes.csv" })
    }

    @Test
    fun docx_extractsBodyTextOnly_fromWordDocumentXml(): Unit = runBlocking {
        val documentXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:background><w:t>BACKGROUND_SHOULD_NOT_INDEX</w:t></w:background>
              <w:body>
                <w:p>
                  <w:r><w:t>Hyperkalemia emergency protocol: </w:t></w:r>
                  <w:r><w:t>calcium gluconate stabilizes myocardium.</w:t></w:r>
                </w:p>
                <w:p>
                  <w:r><w:delText>DELETED_SHOULD_NOT_INDEX</w:delText></w:r>
                  <w:r><w:t>Regular insulin plus dextrose shifts potassium.</w:t></w:r>
                </w:p>
              </w:body>
              <w:outside><w:t>OUTSIDE_BODY_SHOULD_NOT_INDEX</w:t></w:outside>
            </w:document>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val docxBytes = buildZipBytes(
            mapOf(
                "word/header1.xml" to "<w:hdr><w:t>HEADER_SHOULD_NOT_INDEX</w:t></w:hdr>".toByteArray(StandardCharsets.UTF_8),
                "word/document.xml" to documentXml
            )
        )

        val entity = (repository.importCandidate(
            candidate = SourceFileCandidate(
                uri = Uri.parse("content://test/electrolyte_manual.docx"),
                name = "electrolyte_manual.docx",
                mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                sizeBytes = docxBytes.size.toLong()
            ),
            streamOpener = { ByteArrayInputStream(docxBytes) }
        ) as SourceImportResult.Imported).entity

        val outcome = indexer.indexSource(entity)
        assertTrue(outcome is SourceIndexOutcome.Indexed)

        assertTrue(indexer.search("calcium gluconate").isNotEmpty())
        assertTrue(indexer.search("myocardium").isNotEmpty())
        assertTrue(indexer.search("dextrose").isNotEmpty())
        assertTrue(indexer.search("HEADER_SHOULD_NOT_INDEX").isEmpty())
        assertTrue(indexer.search("BACKGROUND_SHOULD_NOT_INDEX").isEmpty())
        assertTrue(indexer.search("DELETED_SHOULD_NOT_INDEX").isEmpty())
        assertTrue(indexer.search("OUTSIDE_BODY_SHOULD_NOT_INDEX").isEmpty())
    }

    @Test
    fun zip_indexesTextLikeEntriesOnly_andReportsSkippedEntries(): Unit = runBlocking {
        val zipBytes = buildZipBytes(
            mapOf(
                "docs/step2.txt" to "DKA management starts with normal saline infusion.".toByteArray(StandardCharsets.UTF_8),
                "docs/cardio.md" to "## Heart Failure\nSGLT2 inhibitors reduce mortality.".toByteArray(StandardCharsets.UTF_8),
                "data/labs.json" to """{"troponin":"elevated","diagnosis":"NSTEMI"}""".toByteArray(StandardCharsets.UTF_8),
                "data/doses.csv" to "drug,route\nepinephrine,IM".toByteArray(StandardCharsets.UTF_8),
                "web/algorithm.html" to "<html><head><style>.h{color:red}</style><script>var secretToken=1;</script></head><body><h1>Anaphylaxis</h1><p>Give intramuscular epinephrine promptly.</p></body></html>".toByteArray(StandardCharsets.UTF_8),
                "media/cxr.png" to byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47),
                "raw/chapter.pdf" to "%PDF-1.4\nbinary".toByteArray(StandardCharsets.UTF_8),
                "bin/payload.dat" to byteArrayOf(1, 2, 3, 4)
            )
        )

        val entity = (repository.importCandidate(
            candidate = SourceFileCandidate(
                uri = Uri.parse("content://test/er_bundle.zip"),
                name = "er_bundle.zip",
                mimeType = "application/zip",
                sizeBytes = zipBytes.size.toLong()
            ),
            streamOpener = { ByteArrayInputStream(zipBytes) }
        ) as SourceImportResult.Imported).entity

        val outcome = indexer.indexSource(entity)
        assertTrue(outcome is SourceIndexOutcome.Indexed)
        val indexed = outcome as SourceIndexOutcome.Indexed
        assertEquals(
            setOf("media/cxr.png", "raw/chapter.pdf", "bin/payload.dat"),
            indexed.skippedEntries.toSet()
        )

        val record = statusStore.getRecord(entity.id)!!
        assertEquals(SourceIndexingStatus.INDEXED, record.status)
        assertTrue(record.message.contains("media/cxr.png"))
        assertTrue(record.message.contains("raw/chapter.pdf"))
        assertTrue(record.message.contains("bin/payload.dat"))

        assertTrue(indexer.search("DKA infusion").isNotEmpty())
        assertTrue(indexer.search("SGLT2").isNotEmpty())
        assertTrue(indexer.search("troponin").isNotEmpty())
        assertTrue(indexer.search("epinephrine").isNotEmpty())
        assertTrue(indexer.search("Anaphylaxis").isNotEmpty())
        assertTrue("Script block must not be indexed", indexer.search("secretToken").isEmpty())
    }

    @Test
    fun singlePartRar_indexesTextEntries_andMultiPartRarIsRefusedWithExactMessage(): Unit = runBlocking {
        // 1. Valid single-part RAR4 archive with text + skipped png
        val singleRarBytes = buildRar4StoredArchive(
            multiVolume = false,
            entries = listOf(
                "notes/stroke.txt" to "Ischemic stroke alteplase window is 4.5 hours [CHECK].".toByteArray(StandardCharsets.UTF_8),
                "notes/summary.html" to "<html><body><p>Check blood pressure before thrombolysis.</p></body></html>".toByteArray(StandardCharsets.UTF_8),
                "images/ct_head.png" to byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A)
            )
        )

        val singleImported = (repository.importCandidate(
            candidate = SourceFileCandidate(
                uri = Uri.parse("content://test/neuro_notes.rar"),
                name = "neuro_notes.rar",
                mimeType = "application/vnd.rar",
                sizeBytes = singleRarBytes.size.toLong()
            ),
            streamOpener = { ByteArrayInputStream(singleRarBytes) }
        ) as SourceImportResult.Imported).entity

        val rarOutcome = indexer.indexSource(singleImported)
        assertTrue("Expected Indexed for single-part RAR, got $rarOutcome", rarOutcome is SourceIndexOutcome.Indexed)
        val rarIndexed = rarOutcome as SourceIndexOutcome.Indexed
        assertEquals(listOf("images/ct_head.png"), rarIndexed.skippedEntries)
        assertTrue(indexer.search("alteplase").isNotEmpty())
        assertTrue(indexer.search("thrombolysis").isNotEmpty())

        // 2. Multi-part RAR filenames refused immediately
        for (multiName in listOf("Harrison.part1.rar", "Harrison.part2.rar", "Harrison.r00")) {
            val refused = repository.importCandidate(
                candidate = SourceFileCandidate(
                    uri = Uri.parse("content://test/$multiName"),
                    name = multiName,
                    mimeType = "application/vnd.rar",
                    sizeBytes = 512L
                ),
                streamOpener = { error("Must not open multi-part RAR stream by filename") }
            )
            assertTrue(refused is SourceImportResult.RefusedUnsupported)
            val err = refused as SourceImportResult.RefusedUnsupported
            assertTrue(err.isRar)
            assertEquals(SOURCE_MULTIPART_RAR_MESSAGE, err.message)
        }

        // 3. RAR4 file with MHD_VOLUME flag in header (even without .part1 suffix) is refused
        val multiHeaderRarBytes = buildRar4StoredArchive(
            multiVolume = true,
            entries = listOf("part.txt" to "Split content".toByteArray(StandardCharsets.UTF_8))
        )
        val refusedHeader = repository.importCandidate(
            candidate = SourceFileCandidate(
                uri = Uri.parse("content://test/split_unnamed.rar"),
                name = "split_unnamed.rar",
                mimeType = "application/vnd.rar",
                sizeBytes = multiHeaderRarBytes.size.toLong()
            ),
            streamOpener = { ByteArrayInputStream(multiHeaderRarBytes) }
        )
        assertTrue(refusedHeader is SourceImportResult.RefusedUnsupported)
        assertEquals(
            SOURCE_MULTIPART_RAR_MESSAGE,
            (refusedHeader as SourceImportResult.RefusedUnsupported).message
        )
    }

    @Test
    fun pdf_and_apkg_stillIndexText(): Unit = runBlocking {
        // Real PDF
        LibraryStorageAndExtractor.ensurePdfBoxInitialized(context)
        val pdfBytes = ByteArrayOutputStream().also { out ->
            PDDocument().use { pdf ->
                val page = PDPage()
                pdf.addPage(page)
                PDPageContentStream(pdf, page).use { stream ->
                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA, 12f)
                    stream.newLineAtOffset(50f, 700f)
                    stream.showText("Addisonian crisis requires immediate hydrocortisone.")
                    stream.endText()
                }
                pdf.save(out)
            }
        }.toByteArray()

        val pdfEntity = (repository.importCandidate(
            candidate = SourceFileCandidate(
                uri = Uri.parse("content://test/endocrine.pdf"),
                name = "endocrine.pdf",
                mimeType = "application/pdf",
                sizeBytes = pdfBytes.size.toLong()
            ),
            streamOpener = { ByteArrayInputStream(pdfBytes) }
        ) as SourceImportResult.Imported).entity

        assertTrue(indexer.indexSource(pdfEntity) is SourceIndexOutcome.Indexed)
        assertTrue(indexer.search("hydrocortisone").isNotEmpty())

        // Real APKG
        val sqliteFile = File(storageDir, "temp_anki.sqlite")
        SQLiteDatabase.openOrCreateDatabase(sqliteFile, null).use { sdb ->
            sdb.execSQL("CREATE TABLE col (id INTEGER PRIMARY KEY, decks TEXT NOT NULL, models TEXT NOT NULL)")
            sdb.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, mid INTEGER NOT NULL, tags TEXT NOT NULL, flds TEXT NOT NULL)")
            sdb.execSQL("CREATE TABLE cards (id INTEGER PRIMARY KEY, nid INTEGER NOT NULL, did INTEGER NOT NULL)")
            sdb.execSQL(
                "INSERT INTO col VALUES (1, ?, ?)",
                arrayOf("""{"1":{"name":"Renal"}}""", """{"10":{"name":"Basic","type":0}}""")
            )
            sdb.execSQL(
                "INSERT INTO notes VALUES (1, 10, 'nephrology', ?)",
                arrayOf("First-line for membranous nephropathy?\u001FRituximab or cyclophosphamide [CHECK]")
            )
            sdb.execSQL("INSERT INTO cards VALUES (101, 1, 1)")
        }
        val apkgBytes = buildZipBytes(mapOf("collection.anki2" to sqliteFile.readBytes()))

        val apkgEntity = (repository.importCandidate(
            candidate = SourceFileCandidate(
                uri = Uri.parse("content://test/renal_cards.apkg"),
                name = "renal_cards.apkg",
                mimeType = "application/octet-stream",
                sizeBytes = apkgBytes.size.toLong()
            ),
            streamOpener = { ByteArrayInputStream(apkgBytes) }
        ) as SourceImportResult.Imported).entity

        assertTrue(indexer.indexSource(apkgEntity) is SourceIndexOutcome.Indexed)
        assertTrue(indexer.search("membranous").isNotEmpty())
    }

    @Test
    fun png_and_jpg_areStored_andShownAsNotSearchableOcrNotAddedYet(): Unit = runBlocking {
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val jpgBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)

        val pngEntity = (repository.importCandidate(
            candidate = SourceFileCandidate(
                uri = Uri.parse("content://test/ecg_strip.png"),
                name = "ecg_strip.png",
                mimeType = "image/png",
                sizeBytes = pngBytes.size.toLong()
            ),
            streamOpener = { ByteArrayInputStream(pngBytes) }
        ) as SourceImportResult.Imported).entity

        val jpgEntity = (repository.importCandidate(
            candidate = SourceFileCandidate(
                uri = Uri.parse("content://test/cxr_pa.jpg"),
                name = "cxr_pa.jpg",
                mimeType = "image/jpeg",
                sizeBytes = jpgBytes.size.toLong()
            ),
            streamOpener = { ByteArrayInputStream(jpgBytes) }
        ) as SourceImportResult.Imported).entity

        assertTrue(File(pngEntity.storedPath).exists())
        assertTrue(File(jpgEntity.storedPath).exists())

        val pngOutcome = indexer.indexSource(pngEntity)
        val jpgOutcome = indexer.indexSource(jpgEntity)
        assertTrue(pngOutcome is SourceIndexOutcome.Skipped)
        assertTrue(jpgOutcome is SourceIndexOutcome.Skipped)
        assertEquals(SOURCE_IMAGE_NOT_SEARCHABLE_LABEL, (pngOutcome as SourceIndexOutcome.Skipped).reason)
        assertEquals(SOURCE_IMAGE_NOT_SEARCHABLE_LABEL, (jpgOutcome as SourceIndexOutcome.Skipped).reason)
        assertEquals(SourceIndexingStatus.NOT_SEARCHABLE, statusStore.getRecord(pngEntity.id)?.status)
        assertEquals(SourceIndexingStatus.NOT_SEARCHABLE, statusStore.getRecord(jpgEntity.id)?.status)
        assertTrue(db.sourceChunkDao().getBySourceId(pngEntity.id).isEmpty())
        assertTrue(db.sourceChunkDao().getBySourceId(jpgEntity.id).isEmpty())

        composeRule.setContent {
            MedMasteryTheme {
                SourceLibraryScreen(
                    onBack = {},
                    repositoryOverride = repository,
                    statusStoreOverride = statusStore
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("source_library_item_status_${pngEntity.id}")
            .assertIsDisplayed()
            .assertTextContains(SOURCE_IMAGE_NOT_SEARCHABLE_LABEL, substring = true)
        composeRule.onNodeWithTag("source_library_item_status_${jpgEntity.id}")
            .assertIsDisplayed()
            .assertTextContains(SOURCE_IMAGE_NOT_SEARCHABLE_LABEL, substring = true)
    }

    @Test
    fun fileSizeLimits_andExistingDataRemainUntouched(): Unit = runBlocking {
        // Seed existing data across tables
        db.ankiCardDao().insert(
            AnkiCardEntity(
                id = "anki_keep",
                track = "CLOZE_TSV",
                subjectTrackId = "internal_medicine",
                front = "Keep front",
                back = "Keep back",
                extra = "",
                confidenceTag = "HIGH",
                isMastered = false,
                isAiGenerated = false,
                createdAt = 1000L
            )
        )
        db.documentDao().insertDocument(
            DocumentEntity(
                id = "lib_keep",
                title = "Existing PDF",
                originalFileName = "existing.pdf",
                storedFileName = "existing.pdf",
                mimeType = "application/pdf",
                subjectTrackId = "internal_medicine",
                pageCount = 1,
                characterCount = 100,
                fileSizeBytes = 500L,
                hasExtractableText = true,
                importedAt = 1000L
            )
        )
        db.notebookNoteDao().insert(
            NotebookNoteEntity(
                id = "note_keep",
                notebookId = "nb_1",
                subjectTrackId = "internal_medicine",
                title = "Existing Note",
                speakerFaculty = "",
                examFocus = "",
                primaryTopics = "",
                auditFlag = "",
                confidenceTag = "HIGH",
                cleanedMarkdown = "Body",
                auditCorrectionNote = "",
                isBookmarked = false,
                isUserIngested = false,
                createdAt = 1000L
            )
        )
        db.vignetteAttemptDao().upsertAttempt(
            VignetteAttemptEntity(
                vignetteId = "vig_keep",
                subjectTrackId = "internal_medicine",
                selectedOption = "A",
                isCorrect = true,
                timeSpentSeconds = 30,
                isUnanswered = false,
                attemptedAt = 1000L
            )
        )
        db.tutorMessageDao().insert(
            TutorMessageEntity(
                role = "user",
                content = "Existing tutor prompt",
                modeLabel = "Tutor",
                groundingSources = "",
                createdAt = 1000L
            )
        )

        val existingBytes = "Pre-existing source note".toByteArray(StandardCharsets.UTF_8)
        val existingSource = (repository.importCandidate(
            candidate = SourceFileCandidate(
                uri = Uri.parse("content://test/existing.txt"),
                name = "existing.txt",
                mimeType = "text/plain",
                sizeBytes = existingBytes.size.toLong()
            ),
            streamOpener = { ByteArrayInputStream(existingBytes) }
        ) as SourceImportResult.Imported).entity

        // > 1 GB warning threshold & > 3 GB refusal for new formats
        assertTrue(needsLargeFileWarning(SOURCE_WARN_BYTES + 10L))
        val over3Gb = repository.importCandidate(
            candidate = SourceFileCandidate(
                uri = Uri.parse("content://test/huge.docx"),
                name = "huge.docx",
                mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                sizeBytes = SOURCE_MAX_BYTES + 1L
            ),
            streamOpener = { error("Must not open stream > 3 GB") }
        )
        assertTrue(over3Gb is SourceImportResult.RefusedTooLarge)

        // All existing records remain untouched
        assertEquals(existingSource.id, db.sourceDocumentDao().getById(existingSource.id)?.id)
        assertEquals(1, db.ankiCardDao().getAllOnce().size)
        assertEquals(1, db.documentDao().getAllDocumentsOnce().size)
        assertEquals(1, db.notebookNoteDao().getAllOnce().size)
        assertEquals(1, db.vignetteAttemptDao().getAllOnce().size)
        assertEquals(1, db.tutorMessageDao().getAllOnce().size)
    }

    private fun buildZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun buildRar4StoredArchive(
        multiVolume: Boolean,
        entries: List<Pair<String, ByteArray>>
    ): ByteArray {
        val out = ByteArrayOutputStream()
        // RAR4 signature
        out.write(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00))

        // Main archive header (13 bytes)
        val mainHeader = ByteArray(13)
        mainHeader[2] = 0x73
        val mainFlags = if (multiVolume) 0x0001 else 0x0000
        writeU16Le(mainHeader, 3, mainFlags)
        writeU16Le(mainHeader, 5, 13)
        writeRarBlockCrc(mainHeader)
        out.write(mainHeader)

        // File headers (STORE method = 0x30)
        for ((name, data) in entries) {
            val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
            val headSize = 32 + nameBytes.size
            val header = ByteArray(headSize)
            header[2] = 0x74
            writeU16Le(header, 3, 0x8000) // LONG_BLOCK flag for PACK_SIZE
            writeU16Le(header, 5, headSize)
            writeU32Le(header, 7, data.size.toLong()) // PACK_SIZE
            writeU32Le(header, 11, data.size.toLong()) // UNP_SIZE
            header[15] = 2 // HOST_OS = Win32
            writeU32Le(header, 16, crc32(data, 0, data.size)) // FILE_CRC
            writeU32Le(header, 20, 0L) // FTIME
            header[24] = 20 // UNP_VER = 2.0
            header[25] = 0x30 // METHOD = Store
            writeU16Le(header, 26, nameBytes.size) // NAME_SIZE
            writeU32Le(header, 28, 0x20L) // ATTR
            System.arraycopy(nameBytes, 0, header, 32, nameBytes.size)
            writeRarBlockCrc(header)
            out.write(header)
            out.write(data)
        }

        // End of archive header (7 bytes)
        val endHeader = ByteArray(7)
        endHeader[2] = 0x7B
        writeU16Le(endHeader, 3, 0x4000)
        writeU16Le(endHeader, 5, 7)
        writeRarBlockCrc(endHeader)
        out.write(endHeader)

        return out.toByteArray()
    }

    private fun writeRarBlockCrc(block: ByteArray) {
        val crc = crc32(block, 2, block.size - 2) and 0xFFFFL
        writeU16Le(block, 0, crc.toInt())
    }

    private fun crc32(data: ByteArray, offset: Int, length: Int): Long {
        val crc = CRC32()
        crc.update(data, offset, length)
        return crc.value
    }

    private fun writeU16Le(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun writeU32Le(buf: ByteArray, offset: Int, value: Long) {
        buf[offset] = (value and 0xFFL).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFFL).toByte()
        buf[offset + 2] = ((value ushr 16) and 0xFFL).toByte()
        buf[offset + 3] = ((value ushr 24) and 0xFFL).toByte()
    }
}
