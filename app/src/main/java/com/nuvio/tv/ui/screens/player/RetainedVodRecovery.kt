package com.nuvio.tv.ui.screens.player

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.media3.common.Player

/** Main thread, one observation window per uninterrupted BUFFERING interval. */
internal class RetainedVodProbe {
    private var since = 0L
    private var last = 0L
    private var previous: RetainedVodSample? = null

    fun observe(now: Long, sample: RetainedVodSample?): Boolean {
        if (sample == null || sample != previous || now - last !in 0..2_500L) since = now
        last = now
        previous = sample
        return sample != null && now - since >= PlayerRuntimeController.STALL_WATCHDOG_THRESHOLD_MS
    }
}

/** No URLs or track metadata. A change to any counter vetoes the intervention. */
internal data class RetainedVodSample(
    val media: VodSample,
    val received: Long?,
    val videoQueued: Int,
    val audioQueued: Int,
    val dropped: Int,
    val audioTrack: Int,
    val subtitleTrack: Int,
    val sidecarGeneration: Long,
    val speed: Float,
    val network: Network,
    val addonTrack: Int = 0,
    val assIdentity: Int = 0,
)

internal data class RetainedVodProof(val sample: RetainedVodSample, val at: Long)

internal fun VodSample.hasUsableReserve(rebufferMs: Int, speed: Float, received: Long?): Boolean {
    val reserve = ahead ?: return false
    if (position <= 0L || duration <= position || duration - position <= 15_000L ||
        buffered > duration || total != reserve || speed !in 0.1f..4f ||
        (video ?: 0) <= 0 || (audio ?: 0) <= 0 || (readEdge <= 0L && (received ?: 0L) <= 0L)
    ) return false
    // Require headroom beyond restart, in playout time. Never treat residual bytes as a full buffer.
    return reserve >= maxOf(5_000L, rebufferMs.toLong() + 1_000L) * maxOf(1f, speed)
}

internal fun PlayerRuntimeController.retainedVodSample(media: VodSample, now: Long): RetainedVodSample? {
    val p = _exoPlayer ?: return null
    val session = playbackRecoverySession
    val network = session.playbackNetwork ?: return null
    val http = exoHttpAttempt ?: return null
    if (!hasRenderedFirstFrame || isInBackground || userPausedManually || isTorrentStream ||
        livePlaybackLatched || LivePlaybackUiPolicy.isLiveContentType(contentType) ||
        session.continuity.continuousLive || p.isCurrentMediaItemLive || p.isCurrentMediaItemDynamic ||
        !p.isCurrentMediaItemSeekable || p.isPlayingAd || p.isTunnelingEnabled ||
        p.playbackState != Player.STATE_BUFFERING || p.isPlaying || p.isLoading || !p.playWhenReady ||
        p.playbackSuppressionReason != 0 || p.playerError != null ||
        !playbackHttpConsent.isCurrent(http) || http.policy !== deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy ||
        session.serverWaitMs(now) != 0L || !sourceRenewalBudget.canRetry(now) ||
        pendingPreviewSeekPosition != null || pendingResumeProgress != null || vodSeek.awaiting(p) ||
        pendingSeekTelemetryAwaitingFirstFrame || externalAss?.download?.isActive == true ||
        // A loaded sidecar keeps its rendering ticker alive throughout playback.
        (sidecarSubtitleJob?.isActive == true && sidecarTimedCues.isEmpty()) ||
        subtitleTimingRefreshJob?.isActive == true || automaticSubtitleSyncJob?.isActive == true ||
        pendingAudioSelectionAfterSubtitleRefresh != null || pendingAudioPcmFallbackRebuild
    ) return null
    val ui = _uiState.value
    if (ui.pendingSeekPosition != null || ui.showSourcesPanel || ui.showEpisodesPanel ||
        ui.showAudioOverlay || ui.showSubtitleOverlay || ui.showSubtitleTimingDialog || ui.subtitleAutoSyncLoading
    ) return null
    val received = usageVisit?.receivedBytes()
    val speed = p.playbackParameters.speed
    val settings = currentPlayerSettingsForReport
    val restart = if (settings.bufferEngineEnabled) settings.bufferSettings.bufferForPlaybackAfterRebufferMs else 5000
    if (!media.hasUsableReserve(restart, speed, received)) return null
    val video = p.videoDecoderCounters ?: return null
    val audio = p.audioDecoderCounters ?: return null
    return RetainedVodSample(media, received, video.queuedInputBufferCount, audio.queuedInputBufferCount,
        video.droppedBufferCount, ui.selectedAudioTrackIndex, ui.selectedSubtitleTrackIndex,
        activeSidecarGeneration, speed, network, System.identityHashCode(ui.selectedAddonSubtitle),
        System.identityHashCode(externalAss))
}

internal fun PlayerRuntimeController.validRetainedNetwork(network: Network): Boolean = try {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    manager?.activeNetwork == network &&
        manager.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
} catch (_: SecurityException) {
    false
}
