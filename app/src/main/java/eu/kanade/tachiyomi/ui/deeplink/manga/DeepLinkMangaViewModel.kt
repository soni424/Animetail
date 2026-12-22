package eu.kanade.tachiyomi.ui.deeplink.manga

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.domain.entries.manga.model.toSManga
import eu.kanade.domain.items.chapter.interactor.SyncChaptersWithSource
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.source.MangaSource
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.online.ResolvableSource
import eu.kanade.tachiyomi.source.online.UriType
import eu.kanade.tachiyomi.ui.deeplink.directOpenTimeout
import eu.kanade.tachiyomi.ui.deeplink.getLinkHandlerPackages
import eu.kanade.tachiyomi.ui.deeplink.isSameSite
import eu.kanade.tachiyomi.ui.deeplink.parseLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.entries.manga.interactor.GetMangaByUrlAndSourceId
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.items.chapter.interactor.GetChapterByUrlAndMangaId
import tachiyomi.domain.items.chapter.model.Chapter
import tachiyomi.domain.source.manga.service.MangaSourceManager

@AssistedInject
class DeepLinkMangaViewModel(
    @Assisted query: String,
    private val context: Context,
    private val sourceManager: MangaSourceManager,
    private val extensionManager: MangaExtensionManager,
    private val sourcePreferences: SourcePreferences,
    private val networkToLocalManga: NetworkToLocalManga,
    private val getChapterByUrlAndMangaId: GetChapterByUrlAndMangaId,
    private val getMangaByUrlAndSourceId: GetMangaByUrlAndSourceId,
    private val syncChaptersWithSource: SyncChaptersWithSource,
) : ViewModel() {

    val state: StateFlow<DeepLinkMangaViewModel.State>
        field = MutableStateFlow<DeepLinkMangaViewModel.State>(State.Loading)

    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    interface Factory : ManualViewModelAssistedFactory {
        fun create(query: String): DeepLinkMangaViewModel
    }

    init {
        viewModelScope.launchIO {
            val source = sourceManager.getCatalogueSources()
                .filterIsInstance<ResolvableSource>()
                .firstOrNull { it.getUriType(query) != UriType.Unknown }

            val manga = if (source != null) {
                source.getManga(query)?.let { getMangaFromSManga(it, source.id) }
            } else {
                withTimeoutOrNull(directOpenTimeout) { guessMangaFromLink(query) }
            }

            val extensionPackage = if (manga == null) getExtensionPackageForLink(query) else null

            val chapter = if (source?.getUriType(query) == UriType.Chapter && manga != null) {
                source.getChapter(query)?.let { getChapterFromSChapter(it, manga, source) }
            } else {
                null
            }

            state.update {
                if (manga == null) {
                    State.NoResults(extensionPackage)
                } else {
                    if (chapter == null) {
                        State.Result(manga)
                    } else {
                        State.Result(manga, chapter.id)
                    }
                }
            }
        }
    }

    // shortcut: assumes the extension keys manga by the link's path, as most site-scraping ones do;
    // extensions keyed by an id fail here and the caller falls back to global search.
    private suspend fun guessMangaFromLink(query: String): Manga? {
        val (host, path) = parseLink(query) ?: return null
        val enabledLanguages = sourcePreferences.enabledLanguages.get()
        val disabledSources = sourcePreferences.disabledMangaSources.get()
        // One attempt only: an extension can have a source per language (Hitomi has 27), all keyed the same way.
        val source = sourceManager.getCatalogueSources()
            .filterIsInstance<HttpSource>()
            .filter { it.lang in enabledLanguages && "${it.id}" !in disabledSources && isSameSite(it.baseUrl, host) }
            .minByOrNull { it.lang }
            ?: return null
        val details = try {
            source.getMangaDetails(SManga.create().apply { url = path })
                .takeIf { it.title.isNotBlank() }
                ?.apply { url = path }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) { // extensions are external code; some throw LinkageErrors
            null
        }
        return details?.let { getMangaFromSManga(it, source.id) }
    }

    // Global search defaults to pinned sources, which may not include the extension the link belongs to.
    private suspend fun getExtensionPackageForLink(query: String): String? {
        val (host) = parseLink(query) ?: return null
        val handlers = context.getLinkHandlerPackages(query)
        val extensions = extensionManager.getLoadedExtensions()
        val extension = extensions.find { it.pkgName in handlers }
            ?: extensions.find {
                it.sources.any { source -> source is HttpSource && isSameSite(source.baseUrl, host) }
            }
        return extension?.pkgName
    }

    private suspend fun getChapterFromSChapter(sChapter: SChapter, manga: Manga, source: MangaSource): Chapter? {
        val localChapter = getChapterByUrlAndMangaId.await(sChapter.url, manga.id)

        if (localChapter != null) return localChapter
        val sourceChapters = source.getChapterList(manga.toSManga())
        syncChaptersWithSource.await(sourceChapters, manga, source, false)
        return getChapterByUrlAndMangaId.await(sChapter.url, manga.id)
    }

    private suspend fun getMangaFromSManga(sManga: SManga, sourceId: Long): Manga {
        return getMangaByUrlAndSourceId.await(sManga.url, sourceId)
            ?: networkToLocalManga.await(sManga.toDomainManga(sourceId))
    }

    sealed interface State {
        @Immutable
        data object Loading : State

        @Immutable
        data class NoResults(val extensionPackage: String?) : State

        @Immutable
        data class Result(val manga: Manga, val chapterId: Long? = null) : State
    }
}
