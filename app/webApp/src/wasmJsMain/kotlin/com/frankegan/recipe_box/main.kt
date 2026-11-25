package com.frankegan.recipe_box

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.frankegan.recipe_box.data.InMemorySessionStore

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport {
        // The web app isn't set up yet: it needs CORS on the server and its own port.
        App(serverUrl = "http://localhost:8080/", sessionStore = InMemorySessionStore())
    }
}
