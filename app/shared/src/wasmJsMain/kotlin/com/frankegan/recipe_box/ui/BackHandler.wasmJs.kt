package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable

@Composable
actual fun PredictiveBackHandler(enabled: Boolean, onProgress: (Float) -> Unit, onCancel: () -> Unit, onBack: () -> Unit) = Unit
