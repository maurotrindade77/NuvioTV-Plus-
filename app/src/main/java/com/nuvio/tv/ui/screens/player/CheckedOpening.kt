package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Only an explicit checked switch owns this barrier. A deadline may race the Media3
 * playback thread. Once either decision wins it cannot be reversed by a late callback.
 */
internal class CheckedOpening(
    val until: Long,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val current: () -> Boolean
) {
    @Volatile var decision = "WAIT"
        private set

    fun stillCurrent() = current()

    @Synchronized fun reject(reason: String) {
        if (decision == "WAIT") decision = reason
    }

    @Synchronized fun pending(): Boolean {
        if (decision == "WAIT") {
            if (!current()) decision = "CHANGED"
            else if (now() >= until) decision = "EXPIRED"
        }
        return decision == "WAIT"
    }

    // Only inspect the observer after the Media3 attempt has installed it.
    @Synchronized fun attach(observerInstalled: Boolean, ownsAttempt: Boolean): Boolean {
        if (!pending()) return false
        if (!ownsAttempt) reject("CHANGED")
        else if (!observerInstalled) reject("NO_OBSERVER")
        return pending()
    }

    @Synchronized fun confirm(verified: Boolean, requestedUs: Long, actualUs: Long): Boolean {
        if (!pending()) return false
        decision = when {
            !verified -> "UNPROVEN"
            actualUs != requestedUs || actualUs < 0 -> "POSITION"
            else -> "OPEN"
        }
        return decision == "OPEN"
    }
}

/** Only the current screen can offer a second, explicit choice. No URL is persisted here. */
class InterruptedSwitch internal constructor(
    state: PlayerUiState,
    private val previous: LiveSourceReturn?,
    private val target: Stream
) {
    private val profile = state.selectorProfile
    private val generation = state.sourceGeneration
    private val video = state.currentVideoId

    internal fun resolve(state: PlayerUiState, back: Boolean): Stream? {
        if (state.selectorProfile != profile || state.sourceGeneration != generation ||
            state.currentVideoId != video || state.currentStreamUrl != target.url) return null
        if (back) return previous?.resolve(state)
        return state.sourceAllStreams.singleOrNull { it.getStreamUrl() == target.url && it === target }
    }
}

internal fun PlayerRuntimeController.resumeInterruptedSwitch(choice: InterruptedSwitch, back: Boolean) {
    val state = _uiState.value
    if (state.interruptedSwitch !== choice || isInBackground || isReleasingPlayer) return
    val stream = choice.resolve(state, back) ?: return
    _uiState.update { it.copy(interruptedSwitch = null, error = null) }
    currentLog()?.sourceRequested()
    currentLog()?.observation(if (back) "SCENE INTERRUPTED RETURN" else "SCENE INTERRUPTED DIRECT")
    commitLiveSelection(stream, null)
}

internal fun PlayerRuntimeController.watchCheckedOpening(
    gate: CheckedOpening, attempt: Long, previous: LiveSourceReturn?, target: Stream
) {
    val serial = commandSerial
    val snapshot = _uiState.value
    scope.launch {
        while (gate.pending()) delay((gate.until - SystemClock.elapsedRealtime()).coerceIn(1L, 40L))
        if (attempt != playbackHttpConsent.generation || currentStreamUrl != target.url || isReleasingPlayer) return@launch
        val state = _uiState.value
        if (state.selectorProfile != snapshot.selectorProfile || state.currentVideoId != snapshot.currentVideoId ||
            state.sourceGeneration != snapshot.sourceGeneration || state.currentStreamUrl != target.url) return@launch
        if (gate.decision == "OPEN") {
            if (serial == commandSerial && gate.stillCurrent()) {
                _uiState.update { it.copy(liveSourceReturn = previous) }
                currentLog()?.observation("SCENE OPEN remainingMs=" + (gate.until - SystemClock.elapsedRealtime()))
                persistSelectedStreamForReuse(target, currentStreamUrl, currentHeaders)
                persistStreamRouteState(target, isTorrent = false)
            }
            return@launch
        }
        currentLog()?.observation("SCENE BLOCK reason=${gate.decision}")
        currentLog()?.abortTiming()
        val choice = InterruptedSwitch(_uiState.value, previous, target)
        cancelFirstFrameWatchdog()
        cancelStreamFallback()
        endHttpPlaybackSource()
        releasePlayer(flushPlaybackState = false)
        _uiState.update {
            it.copy(
                showLoadingOverlay = false, isBuffering = false, isPlaying = false,
                pendingSeekPosition = null, showSourcesPanel = false,
                interruptedSwitch = choice.takeIf { serial == commandSerial && !isInBackground &&
                    gate.decision != "CHANGED" },
                error = context.getString(R.string.live_checked_interrupted)
            )
        }
    }
}
