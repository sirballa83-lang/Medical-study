package com.example.data.model

enum class AppSearchGroup(val label: String) {
    QBANK("QBank questions"),
    NOTES("Notebook notes"),
    LIBRARY_PAGES("Library pages"),
    ANKI("Anki cards"),
    TUTOR("Tutor messages")
}

const val APP_SEARCH_GROUP_PAGE_SIZE = 50

sealed interface AppSearchTarget {
    data class QBank(
        val vignetteId: String,
        val subjectTrackId: String
    ) : AppSearchTarget

    data class NotebookNote(
        val noteId: String,
        val notebookId: String,
        val sourceDocumentId: String,
        val sourcePage: Int
    ) : AppSearchTarget

    data class LibraryPage(
        val documentId: String,
        val pageNumber: Int
    ) : AppSearchTarget

    data class AnkiCard(
        val cardId: String,
        val trackName: String,
        val isImportedDeck: Boolean,
        val deckSlug: String
    ) : AppSearchTarget

    data class TutorMessage(
        val messageId: Long
    ) : AppSearchTarget
}

data class AppSearchResultItem(
    val key: String,
    val group: AppSearchGroup,
    val title: String,
    val subtitle: String,
    val snippet: String,
    val target: AppSearchTarget
)

data class AppSearchGroupState(
    val group: AppSearchGroup,
    val items: List<AppSearchResultItem> = emptyList(),
    val totalCount: Int = 0,
    val hasMore: Boolean = false,
    val isLoadingMore: Boolean = false
)

data class AppSearchUiState(
    val query: String = "",
    val isSearching: Boolean = false,
    val hasSearched: Boolean = false,
    val groups: Map<AppSearchGroup, AppSearchGroupState> = emptyMap(),
    val lastElapsedMs: Long = 0L
) {
    val totalMatchCount: Int
        get() = groups.values.sumOf { it.totalCount }
}

sealed interface SearchIndexRebuildState {
    data object Idle : SearchIndexRebuildState
    data object Rebuilding : SearchIndexRebuildState
    data class Completed(val indexedCount: Int) : SearchIndexRebuildState
    data class Error(val message: String) : SearchIndexRebuildState
}
