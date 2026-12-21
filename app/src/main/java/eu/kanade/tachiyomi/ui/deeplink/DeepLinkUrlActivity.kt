package eu.kanade.tachiyomi.ui.deeplink

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.ui.main.MainActivity
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Opens any web link (e.g. picked in a link-handler app) as a deep link search, anime or manga by site. */
class DeepLinkUrlActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val url = intent.dataString
        if (url != null) {
            val host = parseLink(url)?.first
            val isAnime = host != null && Injekt.get<AnimeSourceManager>().getAll()
                .filterIsInstance<AnimeHttpSource>()
                .any { isSameSite(it.baseUrl, host) }
            startActivity(
                Intent(this, MainActivity::class.java)
                    .setAction(Intent.ACTION_SEND)
                    .putExtra(Intent.EXTRA_TEXT, url)
                    .putExtra(
                        MainActivity.INTENT_SEARCH_TYPE,
                        (if (isAnime) DeepLinkScreenType.ANIME else DeepLinkScreenType.MANGA).toString(),
                    )
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        finish()
    }
}
