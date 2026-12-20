package com.example.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Returns true while the on-screen keyboard (IME) inset is visible.
 * Uses [WindowInsets.ime] so it works consistently with [enableEdgeToEdge]
 * and does not require experimental layout APIs.
 */
@Composable
fun isImeVisible(): Boolean {
    val density = LocalDensity.current
    return WindowInsets.ime.getBottom(density) > 0
}

/**
 * Scrolls the nearest scrollable ancestor when this composable (or a focused child
 * such as a text field paired with its submit button) gains focus, and again as the
 * keyboard inset changes so the field stays visible above the IME.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.bringIntoViewOnFocus(): Modifier = composed {
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    var hasFocus by remember { mutableStateOf(false) }

    LaunchedEffect(hasFocus, bringIntoViewRequester, imeInsets, density) {
        if (hasFocus) {
            snapshotFlow { imeInsets.getBottom(density) }
                .distinctUntilChanged()
                .collect {
                    bringIntoViewRequester.bringIntoView()
                }
        }
    }

    this
        .bringIntoViewRequester(bringIntoViewRequester)
        .onFocusChanged { focusState ->
            hasFocus = focusState.isFocused || focusState.hasFocus
        }
}
