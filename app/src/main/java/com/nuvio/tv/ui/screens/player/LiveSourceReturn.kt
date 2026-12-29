package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** In-memory only. Never replay credentials from a stale response or select by display name. */
class LiveSourceReturn internal constructor(state: PlayerUiState) {
    private val profile = state.selectorProfile
    private val channel = state.channelRoute
    private val video = state.currentVideoId
    private val origin = state.playingOrigin
    private val addon = state.currentStreamAddonName
    private val previous = state.currentStreamUrl

    internal fun resolve(state: PlayerUiState): Stream? {
        if (state.channelRoute != channel || state.selectorProfile != profile || state.currentVideoId != video ||
            previous.isNullOrBlank() || previous == state.currentStreamUrl) return null
        return state.sourceAllStreams.singleOrNull {
            it.getStreamUrl() == previous && (if (origin != null) it.addonSourceKey == origin else it.addonName == addon)
        }
    }
}

internal fun PlayerRuntimeController.warnLiveSwitch(option: LiveSourceReturn?) {
    if (option == null) return // No unsolicited action during automatic recovery.
    val message = context.getString(if (option.resolve(_uiState.value) != null)
        R.string.live_scene_return_hint else R.string.live_scene_unconfirmed)
    hideStreamSourceIndicatorJob?.cancel()
    _uiState.update {
        it.copy(liveSourceReturn = option, showStreamSourceIndicator = true, streamSourceIndicatorText = message)
    }
    hideStreamSourceIndicatorJob = scope.launch {
        delay(5500)
        _uiState.update { it.copy(showStreamSourceIndicator = false) }
    }
}

internal fun PlayerUiState.confirmLiveChange(stream: Stream): Boolean =
    isLive && isPlaying && !isBuffering && error == null &&
        !currentStreamUrl.isNullOrBlank() && currentStreamUrl != stream.getStreamUrl()
