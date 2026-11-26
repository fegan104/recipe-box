package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable

@Composable
actual fun rememberPrint(): ((jobName: String, html: String) -> Unit)? = null
