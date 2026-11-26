@file:OptIn(ExperimentalWasmJsInterop::class)

package com.frankegan.recipe_box

import com.frankegan.recipe_box.data.SessionStore

// Small bridges to browser APIs, written as JavaScript expressions.

/** The page's own address, e.g. "https://recipes.example.com". The server serves the app, so the API is here too. */
fun pageOrigin(): String = js("window.location.origin")

private fun storageGet(key: String): String? = js("window.localStorage.getItem(key)")
private fun storageSet(key: String, value: String): Unit = js("window.localStorage.setItem(key, value)")
private fun storageRemove(key: String): Unit = js("window.localStorage.removeItem(key)")

/** Keeps the session in the browser's local storage so a refresh doesn't sign you out. */
class BrowserSessionStore : SessionStore {
    override fun load(): String? = storageGet(KEY)
    override fun save(value: String?) = if (value == null) storageRemove(KEY) else storageSet(KEY, value)

    private companion object {
        const val KEY = "recipe-box-session"
    }
}
