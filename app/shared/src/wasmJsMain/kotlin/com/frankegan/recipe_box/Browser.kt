@file:OptIn(ExperimentalWasmJsInterop::class)

package com.frankegan.recipe_box

import com.frankegan.recipe_box.data.SavedString

// Small bridges to browser APIs, written as JavaScript expressions.

/** The page's own address, e.g. "https://recipes.example.com". The server serves the app, so the API is here too. */
fun pageOrigin(): String = js("window.location.origin")

private fun storageGet(key: String): String? = js("window.localStorage.getItem(key)")
private fun storageSet(key: String, value: String): Unit = js("window.localStorage.setItem(key, value)")
private fun storageRemove(key: String): Unit = js("window.localStorage.removeItem(key)")

/** Keeps a string in the browser's local storage under [key], so a refresh doesn't lose it. */
class BrowserSavedString(private val key: String) : SavedString {
    override fun load(): String? = storageGet(key)
    override fun save(value: String?) = if (value == null) storageRemove(key) else storageSet(key, value)
}
