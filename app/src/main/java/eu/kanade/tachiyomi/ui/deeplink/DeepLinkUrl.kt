package eu.kanade.tachiyomi.ui.deeplink

import java.net.URI

private val linkRegex = Regex("""https?://\S+""")

/** Host (lowercase, no "www.") and path+query of the first link in [text], which may be share-sheet text. */
internal fun parseLink(text: String): Pair<String, String>? {
    val uri = linkRegex.find(text)?.value?.let { runCatching { URI(it) }.getOrNull() } ?: return null
    val host = uri.host?.lowercase()?.removePrefix("www.") ?: return null
    val path = uri.rawPath.orEmpty() + (uri.rawQuery?.let { "?$it" } ?: "")
    if (path.isEmpty() || path == "/") return null
    return host to path
}

internal fun isSameSite(baseUrl: String, host: String): Boolean =
    runCatching { URI(baseUrl).host?.lowercase()?.removePrefix("www.") == host }.getOrDefault(false)
