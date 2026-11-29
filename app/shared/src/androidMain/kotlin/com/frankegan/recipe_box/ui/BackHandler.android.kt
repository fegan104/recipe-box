package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable
import kotlinx.coroutines.CancellationException

@Composable
actual fun PredictiveBackHandler(enabled: Boolean, onProgress: (Float) -> Unit, onCancel: () -> Unit, onBack: () -> Unit) =
    androidx.activity.compose.PredictiveBackHandler(enabled) { gesture ->
        try {
            gesture.collect { onProgress(it.progress) }
            onBack()
        } catch (e: CancellationException) {
            onCancel()
            throw e
        }
    }
