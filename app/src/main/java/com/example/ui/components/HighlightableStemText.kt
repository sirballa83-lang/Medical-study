package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.StemClauseSplitter

/**
 * Renders a clinical vignette stem with optional one-hand sentence highlighting.
 * - When [highlightMode] is false, uses SelectionContainer so text copying works normally,
 *   while still displaying any previously highlighted sentences inline.
 * - When [highlightMode] is true, splits the stem into tappable sentences/clauses with
 *   minimum 48.dp touch targets for comfortable thumb highlighting on narrow phones.
 */
@Composable
fun HighlightableStemText(
    stem: String,
    highlightMode: Boolean,
    highlightedIndices: Set<Int>,
    onToggleHighlight: (Int) -> Unit,
    modifier: Modifier = Modifier,
    clauseTagPrefix: String = "stem_clause"
) {
    val segments = remember(stem) { StemClauseSplitter.splitIntoSegments(stem) }
    val highlightBg = MaterialTheme.colorScheme.secondaryContainer
    val highlightFg = MaterialTheme.colorScheme.onSecondaryContainer

    if (!highlightMode) {
        SelectionContainer(modifier = modifier) {
            if (highlightedIndices.isEmpty()) {
                Text(
                    text = stem,
                    style = MaterialTheme.typography.bodyLarge
                )
            } else {
                val annotated = remember(segments, highlightedIndices, highlightBg, highlightFg) {
                    buildAnnotatedString {
                        segments.forEachIndexed { idx, clause ->
                            if (idx > 0) append(" ")
                            if (idx in highlightedIndices) {
                                withStyle(
                                    SpanStyle(
                                        background = highlightBg,
                                        color = highlightFg,
                                        fontWeight = FontWeight.Medium
                                    )
                                ) {
                                    append(clause)
                                }
                            } else {
                                append(clause)
                            }
                        }
                    }
                }
                Text(
                    text = annotated,
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        }
    } else {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(R.string.qbank_highlight_active_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
                fontWeight = FontWeight.Medium
            )
            segments.forEachIndexed { idx, clause ->
                val isHighlighted = idx in highlightedIndices
                Surface(
                    onClick = { onToggleHighlight(idx) },
                    shape = MaterialTheme.shapes.small,
                    color = if (isHighlighted) {
                        highlightBg
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    },
                    border = if (isHighlighted) {
                        BorderStroke(1.5.dp, MaterialTheme.colorScheme.secondary)
                    } else {
                        BorderStroke(1.dp, Color.Transparent)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("${clauseTagPrefix}_$idx")
                ) {
                    Text(
                        text = clause,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (isHighlighted) highlightFg else MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (isHighlighted) FontWeight.Medium else FontWeight.Normal,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}
