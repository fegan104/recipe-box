package com.frankegan.recipe_box

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport {
        // The Ktor server serves this app, so the API is on the same origin.
        App(serverUrl = pageOrigin() + "/", sessionStore = BrowserSessionStore())
    }
}
