package com.frankegan.recipe_box.importer

import java.net.URI
import java.net.URLDecoder

object Urls {
    private val trackingParams = setOf(
        "fbclid", "gclid", "gbraid", "wbraid", "msclkid", "dclid", "yclid", "mc_cid", "mc_eid",
        "igshid", "srsltid", "_ga", "_gl", "ref", "ref_src", "si", "share", "s", "cmpid",
    )

    /**
     * The URL we cache and save: https or http only, lowercase host without "www.",
     * no fragment, trailing slash or tracking parameters, and the remaining
     * parameters sorted. Returns null if it isn't a web address.
     */
    fun clean(url: String): String? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotEmpty() } ?: return null
        val port = if (uri.port == -1 || uri.port == defaultPort(scheme)) "" else ":${uri.port}"
        val path = uri.rawPath.orEmpty().trimEnd('/')
        val query = uri.rawQuery
            ?.split("&")
            ?.filter { it.isNotEmpty() }
            ?.map { it.split("=", limit = 2) }
            ?.filterNot { (key) -> isTracking(decode(key).lowercase()) }
            ?.sortedBy { it.joinToString("=") }
            ?.joinToString("&") { it.joinToString("=") }
            ?.takeIf { it.isNotEmpty() }
        return "$scheme://$host$port$path" + (query?.let { "?$it" } ?: "")
    }

    /** The cleaned address when [input] is a single web address rather than recipe text, else null. */
    fun link(input: String): String? = input.trim().takeIf { text ->
        (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) &&
            text.none { it.isWhitespace() }
    }?.let(::clean)

    private fun isTracking(key: String) = key.startsWith("utm_") || key in trackingParams
    private fun defaultPort(scheme: String) = if (scheme == "https") 443 else 80
    private fun decode(text: String) = runCatching { URLDecoder.decode(text, Charsets.UTF_8) }.getOrDefault(text)

}
