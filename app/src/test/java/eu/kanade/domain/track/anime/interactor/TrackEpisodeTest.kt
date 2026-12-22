package eu.kanade.domain.track.anime.interactor

import eu.kanade.domain.track.anime.store.DelayedAnimeTrackingStore
import eu.kanade.tachiyomi.data.track.BaseTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.track.anime.interactor.GetAnimeTracks
import tachiyomi.domain.track.anime.model.AnimeTrack
import java.io.IOException

class TrackEpisodeTest {

    @Test
    fun progressIsQueuedWhenTheTrackerFails() = runTest {
        val track = AnimeTrack(
            id = 7, animeId = 1, trackerId = 3, remoteId = 1, libraryId = null, title = "", lastEpisodeSeen = 1.0,
            totalEpisodes = 12, status = 0, score = 0.0, remoteUrl = "", startDate = 0, finishDate = 0, private = false,
        )
        val tracker = mockk<BaseTracker> {
            every { isLoggedIn } returns true
            coEvery { animeService.refresh(any()) } throws IOException("server error")
        }
        val store = mockk<DelayedAnimeTrackingStore>(relaxed = true)
        val trackEpisode = TrackEpisode(
            getTracks = mockk<GetAnimeTracks> { coEvery { await(1) } returns listOf(track) },
            trackerManager = mockk<TrackerManager> { every { get(3) } returns tracker },
            insertTrack = mockk(),
            delayedTrackingStore = store,
        )

        trackEpisode.await(mockk(), animeId = 1, episodeNumber = 2.0, setupJobOnFailure = false)

        verify { store.addAnime(7, 2.0) }
    }
}
