@file:OptIn(ExperimentalWasmJsInterop::class)

package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable

/** The browser's share sheet where there is one (phones, Safari); otherwise copy to the clipboard. */
private fun shareText(text: String): Unit = js(
    """(() => {
        if (navigator.share) {
            navigator.share({ text: text }).catch(() => {});
        } else if (navigator.clipboard) {
            navigator.clipboard.writeText(text).then(() => alert('Copied to the clipboard.'));
        }
    })()"""
)

@Composable
actual fun rememberShare(): ((text: String) -> Unit)? = ::shareText
