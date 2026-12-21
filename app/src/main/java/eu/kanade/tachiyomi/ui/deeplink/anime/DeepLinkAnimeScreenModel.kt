package eu.kanade.tachiyomi.ui.deeplink.anime

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.entries.anime.model.toDomainAnime
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.animesource.online.ResolvableAnimeSource
import eu.kanade.tachiyomi.animesource.online.UriType
import eu.kanade.tachiyomi.ui.deeplink.isSameSite
import eu.kanade.tachiyomi.ui.deeplink.parseLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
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
    private val sourceManager: AnimeSourceManager = Injekt.get(),
    private val networkToLocalAnime: NetworkToLocalAnime = Injekt.get(),
    private val getEpisodeByUrlAndAnimeId: GetEpisodeByUrlAndAnimeId = Injekt.get(),
    private val getAnimeByUrlAndSourceId: GetAnimeByUrlAndSourceId = Injekt.get(),
    private val updateAnimeFromRemote: UpdateAnimeFromRemote = Injekt.get(),
) : StateScreenModel<DeepLinkAnimeScreenModel.State>(State.Loading) {

    init {
        screenModelScope.launchIO {
            val source = sourceManager.getAll()
                .filterIsInstance<ResolvableAnimeSource>()
                .firstOrNull { it.getUriType(query) != UriType.Unknown }

            val anime = if (source != null) {
                source.getAnime(query)?.let { getAnimeFromSAnime(it, source.id) }
            } else {
                guessAnimeFromLink(query)
            }

            val episode = if (source?.getUriType(query) == UriType.Episode && anime != null) {
                source.getEpisode(query)?.let { getEpisodeFromSEpisode(it, anime, source) }
            } else {
                null
            }

            mutableState.update {
                if (anime == null) {
                    State.NoResults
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
        return sourceManager.getAll()
            .filterIsInstance<AnimeHttpSource>()
            .filter { isSameSite(it.baseUrl, host) }
            .firstNotNullOfOrNull { source ->
                val details = try {
                    source.getAnimeDetails(SAnime.create().apply { url = path })
                        .takeIf { it.title.isNotBlank() }
                        ?.apply { url = path }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) { // extensions are external code; some throw LinkageErrors
                    null
                }
                details?.let { getAnimeFromSAnime(it, source.id) }
            }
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
        data object NoResults : State

        @Immutable
        data class Result(val anime: Anime, val episodeId: Long? = null) : State
    }
}
