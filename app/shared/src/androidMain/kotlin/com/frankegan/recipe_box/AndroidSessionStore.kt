package com.frankegan.recipe_box

import android.content.Context
import com.frankegan.recipe_box.data.SessionStore

/** Keeps the session in app-private storage. */
class AndroidSessionStore(context: Context) : SessionStore {
    private val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)
    override fun load(): String? = prefs.getString("session", null)
    override fun save(value: String?) = prefs.edit().putString("session", value).apply()
}
