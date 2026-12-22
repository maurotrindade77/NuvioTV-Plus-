package com.nuvio.tv.ui.screens.player

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.update
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class C32PlaybackRouteTest {
    private val fixture = ProductionPlaybackRecoveryTest()
    @get:Rule val compose = fixture.compose

    @Test(timeout = 90_000)
    fun manualNextCancelsPendingJobsReturnsAndUsesConfirmedSourceOnly() {
        fixture.episodeConfirmation { controller, episode ->
            with(controller) {
                val now = episode.copy(id = requireNotNull(currentVideoId), episode = 1)
                metaVideos = listOf(now, episode)
                val info = NextEpisodeInfo(episode.id, 1, 2, episode.title, null, null, null, true, unairedMessage = null)
                nextEpisodeVideo = episode
                _uiState.update {
                    it.copy(nextEpisode = info, postPlayMode = PostPlayMode.AutoPlay(info, countdownSec = 1),
                        streamAutoPlayNextEpisodeEnabled = true, streamAutoPlayPreferBingeGroupForNextEpisode = true)
                }
                val pending = scope.launch { awaitCancellation() }
                val preload = scope.launch { awaitCancellation() }
                nextEpisodeAutoPlayJob = pending
                nextEpisodePreloadJob = preload
                onEvent(PlayerEvent.OnChooseNextSources("stale"))
                assertTrue(pending.isActive && preload.isActive)
                onEvent(PlayerEvent.OnChooseNextSources(episode.id))
                assertTrue(pending.isCancelled && preload.isCancelled)
                assertEquals(episode.id, uiState.value.manualNextVideoId)
                assertNull(uiState.value.postPlayMode)
                resetPostPlayStateAfterPlaybackEnded()
                assertNull(nextEpisodeAutoPlayJob)
                assertEquals(now.id, currentVideoId)
            }
        }
    }
}
