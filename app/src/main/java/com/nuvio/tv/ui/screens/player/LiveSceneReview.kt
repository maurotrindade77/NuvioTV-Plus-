package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.exoplayer.hls.HlsManifest
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.player.HlsSceneAudit.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal class LiveSceneOffer(val stream: Stream, val proof: HlsSceneAudit.Evidence,
                              val until: Long, val valid: () -> Boolean)

internal class CheckedLiveSwitch(val positionMs: Long, val transfer: HlsSourceHandoff) {
    var accepted = false
}

/** Called synchronously from the dialog on the application thread. Do not
 * cancel recovery, change the session or release the player on rejection. */
internal fun PlayerRuntimeController.switchCheckedLiveSource(target: Stream): Boolean {
    val offer = liveSceneOffer
    fun keep(reason: String): Boolean {
        currentLog()?.observation("SCENE KEEP reason=$reason")
        return false
    }
    if (offer == null || offer.stream !== target || !offer.valid()) return keep("NO_CURRENT_OFFER")
    val state = _uiState.value
    val player = _exoPlayer ?: return keep("PLAYER")
    if (state.tunnelingEnabled || !player.isCurrentMediaItemSeekable ||
        streamFallbackResumePosition != null || playbackRecovery != null ||
        !LivePlaybackUiPolicy.isLiveContentType(contentType) || playbackRecoverySession.userLiveDelay ||
        target.url == currentStreamUrl || target.isTorrent()) return keep("MODE")
    val overlap = exoHttpAttempt?.hls?.repair?.overlap ?: return keep("ATTEMPT")
    val position = player.currentPosition
    val transfer = HlsSourceHandoff.capture(player,position,false,overlap) ?: return keep("WINDOW")
    val reverse = transfer.proof?.reverse ?: return keep("CAPTURE")
    if (!reverse.suggest(offer.proof,offer.until) || !offer.valid()) return keep("CHANGED")
    val now = SystemClock.elapsedRealtime()
    if (!HlsSceneProbe.canCommit(offer.until,now)) return keep("LOW_TIME")
    currentLog()?.observation("SCENE CHECKED remainingMs=" + (offer.until-now))
    currentLog()?.sourceRequested()
    incidents.invalidate("USER SOURCE")
    onUserInteraction()
    val checked = CheckedLiveSwitch(position,transfer)
    commitLiveSelection(target,offer,checked)
    return checked.accepted
}

internal fun PlayerRuntimeController.commitLiveSelection(target: Stream, offer: LiveSceneOffer?,
                                                         checked: CheckedLiveSwitch? = null) {
    val returning = _uiState.value.liveSourceReturn?.resolve(_uiState.value) === target
    if (_uiState.value.isLive) currentLog()?.observation(
        "SCENE SELECT return=$returning checked=${checked != null} offered=${offer != null}")
    if (checked == null) beginLiveSelection(target)
    switchToSourceStream(target, manual = true, review = offer, checked = checked)
}

internal fun PlayerRuntimeController.beginLiveSelection(target: Stream) {
    liveSceneOffer = null
    newPlaybackCommand(replace = true)
    markPlaybackAttempt(AttemptEvent.CONFIRM_SOURCE)
    beginStreamFallbackSession(target, _uiState.value.sourceFallbackCandidates())
}

/** Owned by the confirmation dialog. No player, no seek and no waiting for a result on OK. */
internal suspend fun PlayerRuntimeController.reviewLiveScene(target: Stream, update: (Status) -> Unit) {
    fun unavailable(reason: String) {
        // Only fixed reason codes. Do not include channel names, hosts, headers or addresses.
        currentLog()?.observation("SCENE UNAVAILABLE reason=$reason")
        update(Status.UNAVAILABLE)
    }
    val origin = currentStreamUrl.toHttpUrlOrNull() ?: return unavailable("SOURCE")
    val url = target.url?.toHttpUrlOrNull() ?: return unavailable("DESTINATION")
    val hints = target.behaviorHints
    if (com.nuvio.tv.BuildConfig.FLAVOR != "full" || target.getStreamUrl() != target.url ||
        !url.encodedPath.endsWith(".m3u8",true)) return unavailable("NOT_DIRECT_HLS")
    if (!origin.isHttps || !url.isHttps) return unavailable("HTTPS_REQUIRED")
    if (origin.host != url.host || origin.port != url.port) return unavailable("OTHER_ORIGIN")
    if (!HlsSceneProbe.allowed(origin,url)) return unavailable("URL_PARAMETERS")
    if (currentHeaders.isNotEmpty() || currentStreamResponseHeaders.isNotEmpty() ||
        hints?.proxyHeaders != null || hints?.clearKeys != null || target.clientResolve != null ||
        target.serverTarget != null || target.infoHash != null) return unavailable("CUSTOM_REQUEST")
    if (playbackRecoverySession.userLiveDelay) return unavailable("DELAY")
    val player = _exoPlayer ?: return unavailable("NO_PLAYER")
    val attempt = exoHttpAttempt ?: return unavailable("NO_ATTEMPT")
    val overlap = attempt.hls?.repair?.overlap ?: return unavailable("NO_OBSERVER")
    val manifest = player.currentManifest as? HlsManifest ?: return unavailable("NO_MANIFEST")
    val from = overlap.origin(manifest,player.currentPosition) ?: return unavailable("NO_CAPTURE")
    val before = _uiState.value
    val serial = commandSerial
    val audio = player.audioFormat
    val video = player.videoFormat
    val startBuffer = player.totalBufferedDuration
    fun valid(): Boolean {
        val state = _uiState.value
        if (_exoPlayer !== player || !playbackHttpConsent.isCurrent(attempt) || isInBackground ||
            isReleasingPlayer || userPausedManually || serial != commandSerial || !player.isPlaying ||
            !state.showSourcesPanel || !state.confirmLiveChange(target) || state.isRenewingPlaybackSource ||
            state.sourceGeneration != before.sourceGeneration || state.currentVideoId != before.currentVideoId ||
            state.selectorProfile != before.selectorProfile || state.currentStreamUrl != before.currentStreamUrl ||
            state.sourceAllStreams.singleOrNull { it.getStreamUrl() == target.url } !== target ||
            player.videoFormat != video || player.audioFormat != audio || player.totalBufferedDuration < 2500) return false
        return (player.currentManifest as? HlsManifest)?.let {
            it.mediaPlaylist.baseUri == manifest.mediaPlaylist.baseUri &&
                it.mediaPlaylist.discontinuitySequence == manifest.mediaPlaylist.discontinuitySequence
        } == true
    }
    if (startBuffer < 2500) return unavailable("LOW_BUFFER")
    if (!valid() || attempt.sceneProbe != null) return unavailable("CONTEXT")
    update(Status.CHECKING)
    val probe = HlsSceneProbe(url,PlayerPlaybackNetworking.playbackHttpClient)
    attempt.sceneProbe = probe
    var outcome = Status.CANCELLED
    var offered: LiveSceneOffer? = null
    val log = currentLog()
    try {
        val result = coroutineScope {
            val work = async(Dispatchers.IO) { probe.run(from) }
            try {
                while (!work.isCompleted && probe.active() && valid()) {
                    withTimeoutOrNull(50L) { work.join() }
                }
                if (!work.isCompleted) probe.cancel()
                work.await()
            } finally {
                probe.cancel()
            }
        }
        if (!valid()) return unavailable("CONTEXT_CHANGED")
        val proof = result.evidence
        val window = probe.publication
        val until = probe.started + HlsSceneProbe.MAX_MS
        fun fresh(): Boolean {
            if (SystemClock.elapsedRealtime() >= until || !valid()) return false
            val m = player.currentManifest as? HlsManifest ?: return false
            val current = overlap.origin(m,player.currentPosition) ?: return false
            return from.same(current) && (proof == null || window != null &&
                proof.current(window,current) && proof.safe(window,current.offsetUs))
        }
        outcome = if (fresh()) result.status else Status.EXPIRED
        if (outcome == Status.UNIQUE && !HlsSceneProbe.canCommit(until, SystemClock.elapsedRealtime()))
            outcome = Status.EXPIRED
        if (outcome == Status.UNIQUE && proof != null && probe.immutable &&
            manifest.multivariantPlaylist.variants.size == 1) {
            offered = LiveSceneOffer(target,proof,until,::fresh)
            liveSceneOffer = offered
        }
        update(if (outcome == Status.UNIQUE && offered == null) Status.RISK else outcome)
    } finally {
        if (attempt.sceneProbe === probe) attempt.sceneProbe = null
        if (currentLog() === log && _exoPlayer === player && !isReleasingPlayer) {
            log?.observation("SCENE $outcome calls=${probe.requests} bytes=${probe.bytes} limit=${probe.sizeRejected} " +
                "ms=${SystemClock.elapsedRealtime()-probe.started} bufferMs=$startBuffer/${player.totalBufferedDuration} " +
                "variants=${manifest.multivariantPlaylist.variants.size} eligible=${offered != null} " +
                "master=${probe.master} immutable=${probe.immutable}")
        }
    }
    try {
        while (valid() && SystemClock.elapsedRealtime()-probe.started < HlsSceneProbe.MAX_MS) {
            val m = player.currentManifest as? HlsManifest ?: break
            val current = overlap.origin(m,player.currentPosition) ?: break
            if (!from.same(current) || offered?.valid?.invoke() == false) break
            if (offered != null && !HlsSceneProbe.canCommit(offered.until, SystemClock.elapsedRealtime())) break
            delay(if (offered == null) 100L else (offered.until - SystemClock.elapsedRealtime() - 799L).coerceIn(1L, 50L))
        }
        if (outcome == Status.UNIQUE || outcome == Status.SHORT_TAIL) {
            currentLog()?.observation("SCENE LAPSED ageMs=" + (SystemClock.elapsedRealtime()-probe.started))
            update(Status.EXPIRED)
        }
    } finally {
        if (liveSceneOffer === offered) liveSceneOffer = null
    }
}
