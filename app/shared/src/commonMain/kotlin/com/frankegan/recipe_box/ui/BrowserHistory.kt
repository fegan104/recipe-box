package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable

/**
 * Keeps the browser's history in step with the app's screen stack, so the browser's
 * back and forward buttons move through screens. [depth] is how many screens are
 * stacked above the first; [onBack] pops one, and [onForward] reopens the one last
 * gone back from, returning false if there isn't one. Does nothing outside the browser.
 */
@Composable
expect fun SyncBrowserHistory(depth: Int, onBack: () -> Unit, onForward: () -> Boolean)
