package com.frankegan.recipe_box.data

/** A string each platform keeps on the device between launches, like the signed-in session as JSON. */
interface SavedString {
    fun load(): String?
    fun save(value: String?)
}
