package com.frankegan.recipe_box.data

/** Where each platform keeps the signed-in session between launches, as a JSON string. */
interface SessionStore {
    fun load(): String?
    fun save(value: String?)
}

class InMemorySessionStore : SessionStore {
    private var value: String? = null
    override fun load() = value
    override fun save(value: String?) { this.value = value }
}
