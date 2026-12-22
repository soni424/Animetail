package eu.kanade.tachiyomi.ui.deeplink.anime

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.entries.anime.model.toDomainAnime
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.animesource.online.ResolvableAnimeSource
import eu.kanade.tachiyomi.animesource.online.UriType
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.ui.deeplink.directOpenTimeout
import eu.kanade.tachiyomi.ui.deeplink.getLinkHandlerPackages
import eu.kanade.tachiyomi.ui.deeplink.isSameSite
import eu.kanade.tachiyomi.ui.deeplink.parseLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import mihon.domain.source.interactor.UpdateAnimeFromRemote
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.entries.anime.interactor.GetAnimeByUrlAndSourceId
import tachiyomi.domain.entries.anime.interactor.NetworkToLocalAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.items.episode.interactor.GetEpisodeByUrlAndAnimeId
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class DeepLinkAnimeScreenModel(
    query: String = "",
    private val context: Context = Injekt.get<Application>(),
    private val sourceManager: AnimeSourceManager = Injekt.get(),
    private val extensionManager: AnimeExtensionManager = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val networkToLocalAnime: NetworkToLocalAnime = Injekt.get(),
    private val getEpisodeByUrlAndAnimeId: GetEpisodeByUrlAndAnimeId = Injekt.get(),
    private val getAnimeByUrlAndSourceId: GetAnimeByUrlAndSourceId = Injekt.get(),
    private val updateAnimeFromRemote: UpdateAnimeFromRemote = Injekt.get(),
) : StateScreenModel<DeepLinkAnimeScreenModel.State>(State.Loading) {

    init {
        screenModelScope.launchIO {
            sourceManager.isInitialized.first { it }
            val source = sourceManager.getAll()
                .filterIsInstance<ResolvableAnimeSource>()
                .firstOrNull { it.getUriType(query) != UriType.Unknown }

            val anime = if (source != null) {
                source.getAnime(query)?.let { getAnimeFromSAnime(it, source.id) }
            } else {
                withTimeoutOrNull(directOpenTimeout) { guessAnimeFromLink(query) }
            }

            val extensionPackage = if (anime == null) getExtensionPackageForLink(query) else null

            val episode = if (source?.getUriType(query) == UriType.Episode && anime != null) {
                source.getEpisode(query)?.let { getEpisodeFromSEpisode(it, anime, source) }
            } else {
                null
            }

            mutableState.update {
                if (anime == null) {
                    State.NoResults(extensionPackage)
                } else {
                    if (episode == null) {
                        State.Result(anime)
                    } else {
                        State.Result(anime, episode.id)
                    }
                }
            }
        }
    }

    // shortcut: assumes the extension keys anime by the link's path, as most site-scraping ones do;
    // extensions keyed by an id fail here and the caller falls back to global search.
    private suspend fun guessAnimeFromLink(query: String): Anime? {
        val (host, path) = parseLink(query) ?: return null
        val enabledLanguages = sourcePreferences.enabledLanguages.get()
        val disabledSources = sourcePreferences.disabledAnimeSources.get()
        // One attempt only: an extension can have a source per language (Hitomi has 27), all keyed the same way.
        val source = sourceManager.getAll()
            .filterIsInstance<AnimeHttpSource>()
            .filter { it.lang in enabledLanguages && "${it.id}" !in disabledSources && isSameSite(it.baseUrl, host) }
            .minByOrNull { it.lang }
            ?: return null
        val details = try {
            source.getAnimeDetails(SAnime.create().apply { url = path })
                .takeIf { it.title.isNotBlank() }
                ?.apply { url = path }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) { // extensions are external code; some throw LinkageErrors
            null
        }
        return details?.let { getAnimeFromSAnime(it, source.id) }
    }

    // Global search defaults to pinned sources, which may not include the extension the link belongs to.
    private suspend fun getExtensionPackageForLink(query: String): String? {
        val (host) = parseLink(query) ?: return null
        val handlers = context.getLinkHandlerPackages(query)
        val extensions = extensionManager.getLoadedExtensions()
        val extension = extensions.find { it.pkgName in handlers }
            ?: extensions.find {
                it.sources.any { source -> source is AnimeHttpSource && isSameSite(source.baseUrl, host) }
            }
        return extension?.pkgName
    }

    private suspend fun getEpisodeFromSEpisode(sEpisode: SEpisode, anime: Anime, source: AnimeSource): Episode? {
        val localEpisode = getEpisodeByUrlAndAnimeId.await(sEpisode.url, anime.id)

        if (localEpisode != null) return localEpisode
        updateAnimeFromRemote.awaitEpisodesUpdate(anime, fetchEpisodes = true).getOrNull()
        return getEpisodeByUrlAndAnimeId.await(sEpisode.url, anime.id)
    }

    private suspend fun getAnimeFromSAnime(sAnime: SAnime, sourceId: Long): Anime {
        return getAnimeByUrlAndSourceId.await(sAnime.url, sourceId)
            ?: networkToLocalAnime.await(sAnime.toDomainAnime(sourceId))
    }

    sealed interface State {
        @Immutable
        data object Loading : State

        @Immutable
        data class NoResults(val extensionPackage: String?) : State

        @Immutable
        data class Result(val anime: Anime, val episodeId: Long? = null) : State
    }
}
