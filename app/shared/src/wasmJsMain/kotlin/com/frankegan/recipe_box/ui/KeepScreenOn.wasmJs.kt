@file:OptIn(ExperimentalWasmJsInterop::class)

package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

// The Screen Wake Lock API, where the browser has it. The lock is kept on window so it can be released.
private fun requestWakeLock(): Unit = js(
    """(() => {
        if (navigator.wakeLock) {
            navigator.wakeLock.request('screen').then(lock => { window.recipeBoxWakeLock = lock; }).catch(() => {});
        }
    })()"""
)
private fun releaseWakeLock(): Unit = js(
    """(() => {
        if (window.recipeBoxWakeLock) { window.recipeBoxWakeLock.release(); window.recipeBoxWakeLock = null; }
    })()"""
)

@Composable
actual fun KeepScreenOn() {
    DisposableEffect(Unit) {
        requestWakeLock()
        onDispose { releaseWakeLock() }
    }
}
