package com.frankegan.recipe_box

import android.content.Context
import com.frankegan.recipe_box.data.SavedString

/** Keeps a string in app-private storage under [key]. */
class AndroidSavedString(context: Context, private val key: String) : SavedString {
    // The file is still called "session", where the session has always been kept.
    private val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)
    override fun load(): String? = prefs.getString(key, null)
    override fun save(value: String?) = prefs.edit().putString(key, value).apply()
}
