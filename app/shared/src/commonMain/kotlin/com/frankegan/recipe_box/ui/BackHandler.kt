package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable

/**
 * System back (Android's back gesture). While the user swipes, [onProgress] gets how far (0 to 1),
 * so the screen can peek at the one underneath; then [onBack] if they let go, or [onCancel] if they
 * swipe it back. Does nothing on the web, where the browser's own back button is used.
 */
@Composable
expect fun PredictiveBackHandler(enabled: Boolean, onProgress: (Float) -> Unit, onCancel: () -> Unit, onBack: () -> Unit)
