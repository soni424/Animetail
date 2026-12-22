package eu.kanade.tachiyomi.ui.deeplink

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.ui.main.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.time.Duration.Companion.seconds

/** Opens any web link (e.g. picked in a link-handler app) as a deep link search, anime or manga by site. */
class DeepLinkUrlActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val url = intent.dataString
        if (url == null) {
            finish()
            return
        }
        lifecycleScope.launch {
            val type = if (isAnimeLink(url)) DeepLinkScreenType.ANIME else DeepLinkScreenType.MANGA
            startActivity(
                Intent(this@DeepLinkUrlActivity, MainActivity::class.java)
                    .setAction(Intent.ACTION_SEND)
                    .putExtra(Intent.EXTRA_TEXT, url)
                    .putExtra(MainActivity.INTENT_SEARCH_TYPE, type.toString())
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            finish()
        }
    }

    private suspend fun isAnimeLink(url: String): Boolean {
        val (host) = parseLink(url) ?: return false
        val sourceManager = Injekt.get<AnimeSourceManager>()
        // On a cold start the extensions are still loading and the source list is empty.
        withTimeoutOrNull(10.seconds) { sourceManager.isInitialized.first { it } }
        return sourceManager.getAll()
            .filterIsInstance<AnimeHttpSource>()
            .any { isSameSite(it.baseUrl, host) }
    }
}
