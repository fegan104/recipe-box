@file:OptIn(ExperimentalWasmJsInterop::class)

package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

// Each history entry we add carries the screen depth it stands for, in history.state.depth.
private fun historyDepth(): Int = js("(window.history.state && window.history.state.depth) || 0")
private fun pushDepth(depth: Int): Unit = js("window.history.pushState({ depth: depth }, '')")
private fun goBy(delta: Int): Unit = js("window.history.go(delta)")

/** Calls [onPop] with the depth the browser moved to whenever back or forward is pressed. */
private fun listenForPops(onPop: (Int) -> Unit): JsAny = js(
    """(() => {
        const listener = (event) => onPop((event.state && event.state.depth) || 0);
        window.addEventListener('popstate', listener);
        return listener;
    })()"""
)
private fun stopListening(listener: JsAny): Unit = js("window.removeEventListener('popstate', listener)")

@Composable
actual fun SyncBrowserHistory(depth: Int, onBack: () -> Unit, onForward: () -> Boolean) {
    val appDepth by rememberUpdatedState(depth)
    val back by rememberUpdatedState(onBack)
    val forward by rememberUpdatedState(onForward)

    // The browser moved (back or forward): bring the app to the same depth.
    DisposableEffect(Unit) {
        val listener = listenForPops { browserDepth ->
            when {
                // Back: pop the app's screens to match.
                appDepth > browserDepth -> repeat(appDepth - browserDepth) { back() }
                // Forward: reopen the screens gone back from. If the app has none (say, after a reload), undo it.
                appDepth < browserDepth -> {
                    val reopened = (1..browserDepth - appDepth).takeWhile { forward() }.size
                    if (appDepth + reopened < browserDepth) goBy(appDepth + reopened - browserDepth)
                }
            }
        }
        onDispose { stopListening(listener) }
    }

    // The app moved (opened a screen, its own back arrow, sign-out, a reload): bring the browser to match.
    LaunchedEffect(depth) {
        val browserDepth = historyDepth()
        when {
            depth > browserDepth -> for (level in browserDepth + 1..depth) pushDepth(level)
            depth < browserDepth -> goBy(depth - browserDepth)
        }
    }
}
