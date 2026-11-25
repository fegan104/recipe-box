package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable

/** Opens the system share sheet with [text], or null where there isn't one (the web, for now). */
@Composable
expect fun rememberShare(): ((text: String) -> Unit)?
