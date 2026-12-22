package eu.kanade.tachiyomi.ui.deeplink

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.net.toUri
import java.net.URI
import kotlin.time.Duration.Companion.seconds

/** Opening a link directly is a guess; past this, searching the extension is quicker for the user. */
internal val directOpenTimeout = 3.seconds

private val linkRegex = Regex("""https?://\S+""")

/** Host (lowercase, no "www.") and path+query of the first link in [text], which may be share-sheet text. */
internal fun parseLink(text: String): Pair<String, String>? {
    val uri = linkRegex.find(text)?.value?.let { runCatching { URI(it) }.getOrNull() } ?: return null
    val host = uri.host?.lowercase()?.removePrefix("www.") ?: return null
    val path = uri.rawPath.orEmpty() + (uri.rawQuery?.let { "?$it" } ?: "")
    if (path.isEmpty() || path == "/") return null
    return host to path
}

/** Whether [host] is the site of [baseUrl], ignoring the ending, since these sites often move to another one. */
internal fun isSameSite(baseUrl: String, host: String): Boolean =
    runCatching { URI(baseUrl).host?.lowercase()?.removePrefix("www.")?.substringBeforeLast('.') }.getOrNull() ==
        host.substringBeforeLast('.')

/** Packages that declare they open the link in [text]. Most extensions do, for every address of their site. */
internal fun Context.getLinkHandlerPackages(text: String): Set<String> {
    val url = linkRegex.find(text)?.value ?: return emptySet()
    val intent = Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
    return packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        .mapTo(HashSet()) { it.activityInfo.packageName }
}
