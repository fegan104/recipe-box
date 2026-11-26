package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable

/**
 * Opens the system print dialog for an HTML page, where "Save as PDF" is one of
 * the printers. Null where printing isn't supported yet (the web, for now).
 */
@Composable
expect fun rememberPrint(): ((jobName: String, html: String) -> Unit)?
