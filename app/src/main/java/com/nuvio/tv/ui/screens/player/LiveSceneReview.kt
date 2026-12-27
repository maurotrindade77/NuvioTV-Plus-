package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.exoplayer.hls.HlsManifest
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.player.HlsSceneAudit.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal class LiveSceneOffer(val stream: Stream, val proof: HlsSceneAudit.Evidence,
                              val until: Long, val valid: () -> Boolean)

/** Owned by the confirmation dialog. No player, no seek and no waiting for a result on OK. */
internal suspend fun PlayerRuntimeController.reviewLiveScene(target: Stream, update: (Status) -> Unit) {
    update(Status.UNAVAILABLE)
    val origin = currentStreamUrl.toHttpUrlOrNull() ?: return
    val url = target.url?.toHttpUrlOrNull() ?: return
    val hints = target.behaviorHints
    if (com.nuvio.tv.BuildConfig.FLAVOR != "full" || target.getStreamUrl() != target.url ||
        !url.encodedPath.endsWith(".m3u8",true) || !HlsSceneProbe.allowed(origin,url) ||
        currentHeaders.isNotEmpty() || currentStreamResponseHeaders.isNotEmpty() ||
        hints?.proxyHeaders != null || hints?.clearKeys != null || target.clientResolve != null ||
        target.serverTarget != null || target.infoHash != null || playbackRecoverySession.userLiveDelay) return
    val player = _exoPlayer ?: return
    val attempt = exoHttpAttempt ?: return
    val overlap = attempt.hls?.repair?.overlap ?: return
    val manifest = player.currentManifest as? HlsManifest ?: return
    val from = overlap.origin(manifest,player.currentPosition) ?: return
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
    if (!valid() || attempt.sceneProbe != null) return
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
                while (!work.isCompleted && probe.active() && valid()) delay(50)
                if (!work.isCompleted) probe.cancel()
                work.await()
            } finally {
                probe.cancel()
            }
        }
        if (!valid()) return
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
        if (outcome == Status.UNIQUE && proof != null && probe.immutable &&
            manifest.multivariantPlaylist.variants.size == 1) {
            offered = LiveSceneOffer(target,proof,until,::fresh)
            liveSceneOffer = offered
        }
        update(outcome)
    } finally {
        if (attempt.sceneProbe === probe) attempt.sceneProbe = null
        if (currentLog() === log && _exoPlayer === player && !isReleasingPlayer) {
            log?.observation("SCENE $outcome calls=${probe.requests} bytes=${probe.bytes} " +
                "ms=${SystemClock.elapsedRealtime()-probe.started} bufferMs=$startBuffer/${player.totalBufferedDuration} " +
                "variants=${manifest.multivariantPlaylist.variants.size} eligible=${offered != null}")
        }
    }
    try {
        while (valid() && SystemClock.elapsedRealtime()-probe.started < HlsSceneProbe.MAX_MS) {
            val m = player.currentManifest as? HlsManifest ?: break
            val current = overlap.origin(m,player.currentPosition) ?: break
            if (!from.same(current) || offered?.valid?.invoke() == false) break
            delay(100)
        }
        if (outcome == Status.UNIQUE || outcome == Status.SHORT_TAIL) update(Status.EXPIRED)
    } finally {
        if (liveSceneOffer === offered) liveSceneOffer = null
    }
}
