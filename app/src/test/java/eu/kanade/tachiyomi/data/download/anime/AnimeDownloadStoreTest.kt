package eu.kanade.tachiyomi.data.download.anime

import android.content.Context
import android.content.SharedPreferences
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import tachiyomi.domain.entries.anime.interactor.GetAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.items.episode.interactor.GetEpisode
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.source.anime.service.AnimeSourceManager

class AnimeDownloadStoreTest {

    @Test
    fun restoreKeepsTheQueueUntilSourcesAreLoaded() = runTest {
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        val preferences = mockk<SharedPreferences> {
            every { all } returns mapOf("2" to """{"animeId":1,"episodeId":2,"order":0}""")
            every { edit() } returns editor
        }
        val context = mockk<Context> { every { getSharedPreferences(any(), any()) } returns preferences }
        val loaded = MutableStateFlow(false)
        val source = mockk<AnimeHttpSource>()
        val sourceManager = mockk<AnimeSourceManager> {
            every { isInitialized } returns loaded
            every { get(SOURCE_ID) } answers { source.takeIf { loaded.value } }
        }
        val getAnime = mockk<GetAnime> {
            coEvery { await(1) } returns Anime.create().copy(id = 1, source = SOURCE_ID)
        }
        val getEpisode = mockk<GetEpisode> { coEvery { await(2) } returns Episode.create().copy(id = 2) }
        val store = AnimeDownloadStore(context, sourceManager, Json, getAnime, getEpisode)

        val restored = async { store.restore() }
        runCurrent()
        assertFalse(restored.isCompleted)
        verify(exactly = 0) { editor.clear() }

        loaded.value = true
        assertEquals(listOf(2L), restored.await().map { it.episode.id })
    }

    private companion object {
        const val SOURCE_ID = 5L
    }
}
