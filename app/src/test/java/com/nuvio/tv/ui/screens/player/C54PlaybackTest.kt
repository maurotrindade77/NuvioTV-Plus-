package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.mediaserver.ServerPlayback
import com.nuvio.tv.data.mediaserver.ServerTrack
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class C54PlaybackTest {
    private val controller = mockk<PlayerRuntimeController>(relaxed = true)
    private val server = mockk<ServerPlayback>(relaxed = true)
    private var current = "addon"
    private var registered: String? = null
    private var reported: String? = null
    private val state = MutableStateFlow(PlayerUiState(isPlaying = true, isBuffering = false))

    init {
        every { controller.currentStreamUrl } answers { current }
        every { controller.reportedServerUrl } answers { reported }
        every { controller.reportedServerUrl = any() } answers { reported = firstArg() }
        every { controller.serverPlayback } returns server
        every { controller._uiState } returns state
        every { controller._playbackTimeline } returns MutableStateFlow(PlaybackTimelineState(currentPosition = 123L))
        every { controller.serverAudioChosenByUser } returns true
        every { server.isServerSource(any()) } answers { firstArg<String>() == registered }
        every { server.audioTracks(any()) } answers {
            if (firstArg<String?>() == null) emptyList() else listOf(ServerTrack(1, "PT", "pt", true))
        }
        every { server.burnInSubtitles(any()) } returns emptyList()
    }

    @Test
    fun addonTicksAvoidEmptyTrackRefreshAndNullSnapshots() {
        repeat(12) { controller.reportServerPlayback() }
        verify(exactly = 12) { server.isServerSource("addon") }
        verify(exactly = 0) { server.audioTracks(any()) }
        verify(exactly = 0) { server.burnInSubtitles(any()) }
        verify(exactly = 0) { server.onPlaybackSnapshot(any(), any(), any(), any(), any()) }
        verify(exactly = 0) { server.stop(any()) }
    }

    @Test
    fun lateRegistrationIsDiscoveredAndSnapshotsKeepTheirCadence() {
        controller.reportServerPlayback()
        registered = current
        repeat(3) { controller.reportServerPlayback() }
        assertTrue(state.value.isServerStream)
        assertEquals("PT", state.value.serverAudioTracks.single().name)
        verify(exactly = 1) { server.audioTracks("addon") }
        verify(exactly = 3) { server.onPlaybackSnapshot("addon", 123L, true, false, false) }
    }

    @Test
    fun switchBackToAddonStopsServerAndClearsTracksOnce() {
        registered = current
        controller.reportServerPlayback()
        current = "other"
        repeat(3) { controller.reportServerPlayback() }
        assertFalse(state.value.isServerStream)
        assertTrue(state.value.serverAudioTracks.isEmpty())
        verify(exactly = 1) { server.stop("addon") }
        verify(exactly = 1) { server.audioTracks(null) }
        verify(exactly = 1) { server.onPlaybackSnapshot("addon", 123L, true, false, false) }
    }

    @Test
    fun stoppedSessionLeavesNoStaleSubtitleEvenIfFlagAlreadyCleared() {
        val before = state.value
        state.value = before.copy(serverSubtitleTracks = listOf(TrackInfo(0, "English", "en")))
        repeat(3) { controller.reportServerPlayback() }
        assertEquals(before, state.value)
        verify(exactly = 1) { server.burnInSubtitles(null) }
    }

    @Test
    fun switchingServersReplacesTracksWithoutLosingFinalSnapshot() {
        registered = current
        controller.reportServerPlayback()
        current = "replacement"
        registered = current
        state.value = state.value.copy(isPlaying = false, playbackEnded = true)
        controller.reportServerPlayback()
        verify(exactly = 1) { server.stop("addon") }
        verify(exactly = 1) { server.audioTracks("replacement") }
        verify(exactly = 1) { server.onPlaybackSnapshot("replacement", 123L, false, false, true) }
    }
}
