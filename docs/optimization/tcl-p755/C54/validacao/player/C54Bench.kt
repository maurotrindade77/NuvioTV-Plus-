package bench.c54
import com.nuvio.tv.ui.screens.player.PlayerUiState
import com.nuvio.tv.ui.screens.player.TrackInfo
import com.nuvio.tv.data.mediaserver.ServerTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

class ServerStub {
    var checks = 0
    var queries = 0
    fun stop(url: String?) {}
    fun isServerSource(url: String): Boolean { checks++; return false }
    fun audioTracks(url: String?): List<ServerTrack> { queries++; return emptyList() }
    fun burnInSubtitles(url: String?): List<ServerTrack> { queries++; return emptyList() }
    fun onPlaybackSnapshot(url: String?, positionMs: Long, isPlaying: Boolean, isLoading: Boolean, isEnded: Boolean) {}
}
class Tick(val currentPosition: Long)
class PlayerRuntimeController {
    var reportedServerUrl: String? = null
    val currentStreamUrl = "addon"
    val serverPlayback = ServerStub()
    val _uiState = MutableStateFlow(PlayerUiState(isPlaying = true, isBuffering = false))
    val _playbackTimeline = MutableStateFlow(Tick(300L))
    val serverAudioChosenByUser = true
    fun applyPreferredServerAudio(tracks: List<TrackInfo>) = Unit
}

internal fun PlayerRuntimeController.reportServerPlayback() {
    val url = currentStreamUrl
    val previous = reportedServerUrl
    if (url != previous) {
        if (previous != null) serverPlayback.stop(previous)
        val active = url.takeIf(serverPlayback::isServerSource)
        // Both engines call this every 500 ms. A regular add-on URL never equals
        // null, so avoid rebuilding empty track lists and copying PlayerUiState
        // on every tick. Still check the registry for late session registration
        // and clear any tracks left behind by stopServerPlayback().
        if (active == null && previous == null) {
            val state = _uiState.value
            if (!state.isServerStream && state.serverAudioTracks.isEmpty() &&
                state.serverSubtitleTracks.isEmpty()
            ) return
        }
        reportedServerUrl = active
        refreshServerTracks()
    }
    val active = reportedServerUrl ?: return
    val state = _uiState.value
    serverPlayback.onPlaybackSnapshot(
        url = active,
        positionMs = _playbackTimeline.value.currentPosition,
        isPlaying = state.isPlaying,
        isLoading = state.isBuffering,
        isEnded = state.playbackEnded
    )
}

private fun PlayerRuntimeController.refreshServerTracks() {
    val audioTracks = serverPlayback.audioTracks(reportedServerUrl).map { it.toTrackInfo() }
    val subtitleTracks = serverPlayback.burnInSubtitles(reportedServerUrl).map { it.toTrackInfo() }
    _uiState.update {
        it.copy(
            serverAudioTracks = audioTracks,
            serverSubtitleTracks = subtitleTracks,
            isServerStream = reportedServerUrl != null
        )
    }
    if (!serverAudioChosenByUser) applyPreferredServerAudio(audioTracks)
}

private fun ServerTrack.toTrackInfo() = TrackInfo(index = index, name = label, language = language, isSelected = selected)


fun main() {
    val c = PlayerRuntimeController()
    val bean = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    val tid = Thread.currentThread().id
    repeat(25000) { c.reportServerPlayback() }
    repeat(5) {
        c.serverPlayback.queries=0
        c.serverPlayback.checks=0
        val state = c._uiState.value
        val before = bean.getThreadAllocatedBytes(tid)
        val start = System.nanoTime()
        repeat(7200) { c.reportServerPlayback() }
        val elapsed = System.nanoTime()-start
        val allocated = bean.getThreadAllocatedBytes(tid)-before
        check(c._uiState.value === state)
        println("c54 ticks=7200 checks=${c.serverPlayback.checks} trackQueries=${c.serverPlayback.queries} bytes=$allocated elapsedNs=$elapsed")
    }
}
