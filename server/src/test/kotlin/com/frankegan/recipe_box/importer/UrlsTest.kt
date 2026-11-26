package com.frankegan.recipe_box.importer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UrlsTest {
    @Test
    fun stripsTrackingAndNoise() {
        assertEquals(
            "https://example.com/recipes/pancakes",
            Urls.clean("https://WWW.Example.com/recipes/pancakes/?utm_source=pinterest&utm_medium=social&fbclid=abc#comments"),
        )
        assertEquals("https://example.com/r?a=1&id=42", Urls.clean("https://example.com/r?id=42&gclid=x&a=1&srsltid=y"))
        assertEquals("http://example.com:8080/r", Urls.clean("http://example.com:8080/r"))
        assertEquals("https://example.com", Urls.clean("https://example.com:443/"))
    }

    @Test
    fun rejectsNonWebAddresses() {
        assertNull(Urls.clean("ftp://example.com/file"))
        assertNull(Urls.clean("javascript:alert(1)"))
        assertNull(Urls.clean("not a url"))
    }

    @Test
    fun tellsLinksFromText() {
        assertTrue(Urls.isLink("  https://example.com/pancakes "))
        assertFalse(Urls.isLink("Pancakes\n1 cup flour\nhttps://example.com"))
        assertFalse(Urls.isLink("1 cup flour"))
    }
}
