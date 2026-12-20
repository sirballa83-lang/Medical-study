package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DocumentPageEntity

data class PdfPageSearchMatch(
    val pageNumber: Int,
    val snippet: String
)

fun searchStoredDocumentPages(
    pages: List<DocumentPageEntity>,
    query: String,
    radius: Int = 45
): List<PdfPageSearchMatch> {
    val normalizedQuery = query.trim().replace(Regex("\\s+"), " ")
    if (normalizedQuery.isEmpty()) return emptyList()
    return pages
        .sortedBy { it.pageNumber }
        .mapNotNull { page ->
            val normalizedText = page.text.replace(Regex("\\s+"), " ").trim()
            if (normalizedText.isEmpty()) return@mapNotNull null
            val idx = normalizedText.indexOf(normalizedQuery, ignoreCase = true)
            if (idx < 0) return@mapNotNull null
            val start = (idx - radius).coerceAtLeast(0)
            val end = (idx + normalizedQuery.length + radius).coerceAtMost(normalizedText.length)
            val window = normalizedText.substring(start, end).trim()
            val prefix = if (start > 0) "…" else ""
            val suffix = if (end < normalizedText.length) "…" else ""
            PdfPageSearchMatch(
                pageNumber = page.pageNumber,
                snippet = "$prefix$window$suffix"
            )
        }
}

fun buildBoldMatchSnippet(
    snippet: String,
    query: String
): AnnotatedString {
    val normalizedQuery = query.trim().replace(Regex("\\s+"), " ")
    if (normalizedQuery.isEmpty() || snippet.isEmpty()) {
        return AnnotatedString(snippet)
    }
    return buildAnnotatedString {
        append(snippet)
        var searchFrom = 0
        while (searchFrom < snippet.length) {
            val matchIdx = snippet.indexOf(normalizedQuery, startIndex = searchFrom, ignoreCase = true)
            if (matchIdx < 0) break
            addStyle(
                style = SpanStyle(fontWeight = FontWeight.Bold),
                start = matchIdx,
                end = matchIdx + normalizedQuery.length
            )
            searchFrom = matchIdx + normalizedQuery.length
        }
    }
}

@Composable
fun PdfPageSearchTopSection(
    hasStoredText: Boolean,
    query: String,
    matches: List<PdfPageSearchMatch>,
    currentMatchIndex: Int,
    isResultsExpanded: Boolean,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onPreviousMatch: () -> Unit,
    onNextMatch: () -> Unit,
    onToggleResultsExpanded: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("reader_pdf_search_bar"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (!hasStoredText) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(id = R.string.reader_search_no_text_layer),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reader_pdf_search_no_text_layer")
                    )
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_pdf_search_close")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(id = R.string.reader_search_close_cd)
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    placeholder = { Text(stringResource(id = R.string.reader_search_pdf_placeholder)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmitSearch() }),
                    modifier = Modifier
                        .weight(1f)
                        .bringIntoViewOnFocus()
                        .testTag("reader_pdf_search_input")
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_pdf_search_close")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(id = R.string.reader_search_close_cd)
                    )
                }
            }

            if (query.trim().isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (matches.isEmpty()) {
                        Text(
                            text = stringResource(id = R.string.reader_search_no_matches),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 4.dp)
                                .testTag("reader_pdf_search_count")
                        )
                    } else {
                        val safeIndex = currentMatchIndex.coerceIn(0, matches.lastIndex)
                        Text(
                            text = "${safeIndex + 1} of ${matches.size}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(start = 4.dp)
                                .testTag("reader_pdf_search_count")
                        )
                        TextButton(
                            onClick = onToggleResultsExpanded,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_pdf_search_toggle_results")
                        ) {
                            Text(if (isResultsExpanded) "Hide list" else "Results")
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    IconButton(
                        onClick = onPreviousMatch,
                        enabled = matches.isNotEmpty(),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_pdf_search_prev")
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowUp,
                            contentDescription = stringResource(id = R.string.reader_search_prev_match_cd)
                        )
                    }
                    IconButton(
                        onClick = onNextMatch,
                        enabled = matches.isNotEmpty(),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_pdf_search_next")
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = stringResource(id = R.string.reader_search_next_match_cd)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PdfPageSearchResultsOverlay(
    query: String,
    matches: List<PdfPageSearchMatch>,
    selectedMatchIndex: Int,
    onSelectMatch: (index: Int, match: PdfPageSearchMatch) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 320.dp)
            .testTag("reader_pdf_search_results")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (matches.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(id = R.string.reader_search_no_matches),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("reader_pdf_search_no_matches")
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reader_pdf_search_results_list"),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        items = matches,
                        key = { _, item -> item.pageNumber }
                    ) { index, match ->
                        val isSelected = index == selectedMatchIndex
                        Card(
                            onClick = { onSelectMatch(index, match) },
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reader_pdf_search_result_${match.pageNumber}")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Page ${match.pageNumber}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(
                                    text = buildBoldMatchSnippet(match.snippet, query),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider()
        }
    }
}
