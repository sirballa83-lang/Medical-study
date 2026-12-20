package com.example.ui.state

import androidx.compose.runtime.Immutable
import com.example.data.local.AnkiCardEntity
import com.example.data.local.AnkiDeckImporter
import com.example.data.local.AnkiImportedDeckRecord
import com.example.data.model.AnkiCardTrack
import com.example.data.model.AnkiDeckSourceFormat
import com.example.data.model.QBankSourceFilter

@Immutable
data class QBankSummaryStats(
    val totalCount: Int = 0,
    val subjectCounts: Map<String, Int> = emptyMap(),
    val sourceCounts: Map<QBankSourceFilter, Int> = emptyMap(),
    val filteredCount: Int = 0,
    val filteredAttemptedCount: Int = 0
)

@Immutable
data class AnkiDeckGroup(
    val deckSlug: String,
    val deckName: String,
    val cards: List<AnkiCardEntity>,
    val masteredCount: Int,
    val sourceFormat: AnkiDeckSourceFormat,
    val hasClozeCards: Boolean,
    val hasBasicCards: Boolean,
    val noteTypeLabel: String,
    val sourceBadge: String
)

@Immutable
data class AnkiStudioUiData(
    val importedDeckGroups: List<AnkiDeckGroup> = emptyList(),
    val clozeTrackCards: List<AnkiCardEntity> = emptyList(),
    val vignetteTrackCards: List<AnkiCardEntity> = emptyList(),
    val importedCardsCount: Int = 0
)

fun buildAnkiStudioUiData(
    cards: List<AnkiCardEntity>,
    importedDeckRecords: Map<String, AnkiImportedDeckRecord>
): AnkiStudioUiData {
    if (cards.isEmpty()) return AnkiStudioUiData()

    val deckBuckets = LinkedHashMap<String, MutableList<AnkiCardEntity>>()
    val clozeCards = ArrayList<AnkiCardEntity>()
    val vignetteCards = ArrayList<AnkiCardEntity>()
    var importedCount = 0

    for (card in cards) {
        if (card.id.startsWith("import_")) {
            importedCount++
        }
        if (card.id.startsWith("import_deck_")) {
            val deckName = card.subjectTrackId.ifBlank { "Imported Deck" }
            deckBuckets.getOrPut(deckName) { ArrayList() }.add(card)
        } else if (card.track == AnkiCardTrack.VIGNETTE_BASIC_HTML.name) {
            vignetteCards.add(card)
        } else if (card.track == AnkiCardTrack.CLOZE_TSV.name) {
            clozeCards.add(card)
        }
    }

    val groups = deckBuckets.entries.map { (deckName, deckCards) ->
        val slug = AnkiDeckImporter.toDeckSlug(deckName)
        val record = importedDeckRecords[slug]
        val sourceFormat = record?.sourceFormat ?: inferDeckSourceFormatFromCards(deckCards)
        val hasCloze = record?.hasClozeCards ?: deckCards.any { AnkiCardTrack.isClozeTrack(it.track) }
        val hasBasic = record?.hasBasicCards ?: deckCards.any { !AnkiCardTrack.isClozeTrack(it.track) }
        val noteTypeLabel = when {
            hasCloze && hasBasic -> "CLOZE & BASIC"
            hasCloze -> "CLOZE"
            hasBasic -> "BASIC"
            else -> "CARDS"
        }
        AnkiDeckGroup(
            deckSlug = slug,
            deckName = deckName,
            cards = deckCards,
            masteredCount = deckCards.count { it.isMastered },
            sourceFormat = sourceFormat,
            hasClozeCards = hasCloze,
            hasBasicCards = hasBasic,
            noteTypeLabel = noteTypeLabel,
            sourceBadge = "${sourceFormat.label} · $noteTypeLabel"
        )
    }

    return AnkiStudioUiData(
        importedDeckGroups = groups,
        clozeTrackCards = clozeCards,
        vignetteTrackCards = vignetteCards,
        importedCardsCount = importedCount
    )
}

fun inferDeckSourceFormatFromCards(cards: List<AnkiCardEntity>): AnkiDeckSourceFormat {
    val tracks = cards.mapNotNull { AnkiCardTrack.fromName(it.track) }
    return when {
        tracks.any { it == AnkiCardTrack.APKG_CLOZE || it == AnkiCardTrack.APKG_BASIC } ->
            AnkiDeckSourceFormat.APKG
        tracks.any { it == AnkiCardTrack.TSV_CLOZE || it == AnkiCardTrack.TSV_BASIC } ->
            AnkiDeckSourceFormat.TSV
        tracks.any { it == AnkiCardTrack.CSV_CLOZE || it == AnkiCardTrack.CSV_BASIC } ->
            AnkiDeckSourceFormat.CSV
        else -> AnkiDeckSourceFormat.APKG
    }
}
