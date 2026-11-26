package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable

/** System back (Android's back gesture). Does nothing on the web. */
@Composable
expect fun BackHandler(enabled: Boolean, onBack: () -> Unit)
