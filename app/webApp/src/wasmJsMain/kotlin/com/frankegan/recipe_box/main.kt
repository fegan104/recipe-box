@file:OptIn(ExperimentalWasmJsInterop::class)

package com.frankegan.recipe_box

import com.frankegan.recipe_box.data.local.localDatabase
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport

/** Removes the static loading screen from index.html. */
private fun hideSplash(): Unit = js("document.getElementById('splash')?.remove()")

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val database = localDatabase()
    ComposeViewport {
        // The Ktor server serves this app, so the API is on the same origin.
        App(serverUrl = pageOrigin() + "/", session = BrowserSavedString("recipe-box-session"), lastBox = BrowserSavedString("recipe-box-last-box"), database = database)
        // Once the app has drawn its first frame, the loading screen can go.
        LaunchedEffect(Unit) { hideSplash() }
    }
}
