package com.nuvio.tv.ui.screens.player

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import com.nuvio.tv.R
import com.nuvio.tv.core.player.usenetFailureExplanation
import com.nuvio.tv.core.player.usenetFailureKind
import com.nuvio.tv.core.network.CloudflareDns
import com.nuvio.tv.core.network.MediaRedirectFailure
import com.nuvio.tv.core.network.MediaRedirectStop
import com.nuvio.tv.core.util.findCause
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val MAX_STARTUP_AUTO_RETRIES = 2
private const val MAX_AUTO_RETRIES = 2
private const val RETRY_DELAY_MS = 1_500L
private const val STABLE_PROGRESS_RESET_DELAY_MS = 5_000L

internal fun PlayerRuntimeController.showRecoveryOverlay() {
    _uiState.update { state ->
        state.copy(
            error = null,
            isBuffering = true,
            showLoadingOverlay = true,
            loadingMessage = context.getString(R.string.player_loading_buffering),
            showPauseOverlay = false
        )
    }
}

internal fun PlayerRuntimeController.attemptStartupRecovery(
    error: PlaybackException,
    detailedError: String
): Boolean {
    if (currentVideoTrackIsLikelyVc1 ||
        Vc1VideoFormatHeuristics.isLikelyVc1(streamName = _uiState.value.currentStreamName ?: streamName)
    ) {
        return false
    }
    if (hasRenderedFirstFrame) return false
    if (!isRetryablePlaybackError(error)) return false
    if (startupRetryCount >= MAX_STARTUP_AUTO_RETRIES) return false

    val intent = RecoveryIntent(this)
    val attempt = startupRetryCount
    startupRetryCount++

    Log.w(
        PlayerRuntimeController.TAG,
        "Startup recovery ${attempt + 1}/$MAX_STARTUP_AUTO_RETRIES after ${RETRY_DELAY_MS}ms for: $detailedError"
    )

    errorRetryJob?.cancel()
    errorRetryJob = scope.launch {
        _uiState.update {
            it.copy(
                error = null,
                isBuffering = true,
                showLoadingOverlay = it.loadingOverlayEnabled,
                loadingMessage = context.getString(R.string.player_loading_buffering),
                showPauseOverlay = false
            )
        }

        delay(RETRY_DELAY_MS)
        if (!intent.current() || hasRenderedFirstFrame || _exoPlayer?.isPlaying == true) return@launch
        val paused = userPausedManually

        releasePlayer(flushPlaybackState = false)
        reinitializeCurrentStream(startPaused = paused)
    }
    return true
}

/**
 * Determines whether the given [PlaybackException] is transient and worth retrying.
 *
 * Retryable errors include source/IO errors, parsing glitches, and unexpected runtime
 * exceptions that commonly occur after pause/resume or seek on flaky streams.
 * Decoder-init and DRM errors are considered fatal.
 */
internal fun isRetryablePlaybackError(error: PlaybackException): Boolean {
    if (error.findCause<MediaRedirectFailure>() != null || error.findCause<MediaIntervalFailure>() != null) return false
    return when (error.errorCode) {
        // --- Source / IO errors (the 2xxx range) ---
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE, -> true

        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
            val httpCause = error.findCause<HttpDataSource.InvalidResponseCodeException>()
            if (httpCause != null) {
                !isPermanentHttpStatus(httpCause.responseCode)
            } else {
                true
            }
        }
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,

        // --- Decoder errors (often transient after pause/resume on some hardware) ---
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> true

        // --- Behind-the-scenes / unexpected errors (often IllegalStateException / NPE) ---
        PlaybackException.ERROR_CODE_UNSPECIFIED -> {
            val cause = error.cause
            cause is IllegalStateException || cause is NullPointerException
        }

        else -> false
    }
}

/** HTTP statuses a retry of the same request gets again, so retrying only delays the error. */
internal fun isPermanentHttpStatus(code: Int): Boolean =
    code == 400 || code == 401 || code == 403 || code == 404 || code == 410

/**
 * Audio-track failures that the safe-audio → audio-disabled fallback ladder can recover from.
 *
 * - [PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED] (5001): the AudioTrack could not be
 *   created (e.g. the requested passthrough/offload encoding is not actually accepted by the sink).
 * - [PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED] (5002): a write to the AudioTrack
 *   failed, most commonly with `AudioTrack.ERROR_DEAD_OBJECT` (-6) when an HDMI/audio-route
 *   renegotiation invalidates an E-AC-3/AC-3 passthrough or offload track mid-playback.
 *
 * Both are remedied by re-selecting audio with tunneling/passthrough off and the channel count
 * constrained to the device's capabilities (safe-audio mode), or by dropping audio entirely — so
 * a write failure must take the same recovery path as an init failure rather than landing on the
 * fatal error screen.
 *
 * [combinedMessage] is the concatenated exception/cause messages; the string checks are a safety
 * net for devices that surface the same failure under a generic error code.
 */
internal fun isAudioTrackFailure(errorCode: Int, combinedMessage: String): Boolean {
    if (errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED) return true
    if (errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED) return true
    return combinedMessage.contains("audiotrack init failed", ignoreCase = true) ||
        combinedMessage.contains("audiotrack write failed", ignoreCase = true)
}

internal fun httpStatusExplanation(context: android.content.Context, code: Int): String {
    return when (code) {
        401, 410 -> context.getString(com.nuvio.tv.R.string.player_error_stream_expired)
        404 -> "\n\n" + context.getString(R.string.player_404_unknown)
        429 -> context.getString(com.nuvio.tv.R.string.player_error_stream_rate_limited)
        in 500..599 -> context.getString(com.nuvio.tv.R.string.player_error_stream_unavailable)
        in 400..499 -> context.getString(com.nuvio.tv.R.string.player_error_stream_blocked)
        else -> ""
    }
}

internal fun PlaybackException.findInvalidResponseCodeException(): HttpDataSource.InvalidResponseCodeException? {
    var current: Throwable? = cause
    while (current != null) {
        if (current is HttpDataSource.InvalidResponseCodeException) return current
        current = current.cause
    }
    return null
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun PlaybackException.toDisplayMessage(context: android.content.Context): String {
    findCause<MediaRedirectFailure>()?.let { return it.toDisplayMessage(context) }
    if (findCause<CloudflareDns.LookupFailure>() != null) {
        return context.getString(com.nuvio.tv.R.string.dns_resolution_error)
    }
    val responseException = findInvalidResponseCodeException()
    if (responseException != null) {
        val code = responseException.responseCode
        val statusText = responseException.responseMessage?.takeIf { it.isNotBlank() }
        // A stream the Usenet engine gave up on says why instead of reading as an expired link.
        val providerHint = usenetFailureExplanation(usenetFailureKind(responseException.headerFields))
            ?.let(context::getString) ?: httpStatusExplanation(context, code)
        return buildString {
            append("HTTP $code")
            statusText?.let { append(" $it") }
            append(" [$errorCodeName]")
            append(providerHint)
        }
    }

    // Check for unrecognized format (provider returned non-video content)
    val isUnrecognizedFormat = findCause<androidx.media3.exoplayer.source.UnrecognizedInputFormatException>() != null
    if (isUnrecognizedFormat) {
        return context.getString(com.nuvio.tv.R.string.player_error_source_invalid_content, errorCodeName)
    }

    val decoderInit = findCause<MediaCodecRenderer.DecoderInitializationException>()
    if (decoderInit != null) {
        val decoderMessage = decoderInit.message?.trim()?.takeIf { it.isNotBlank() }
            ?: decoderInit.diagnosticInfo?.trim()?.takeIf { it.isNotBlank() }
        return if (decoderMessage != null) {
            "$decoderMessage [$errorCodeName]"
        } else {
            errorCodeName
        }
    }

    val meaningfulMessage = findMostRelevantCauseMessage() ?: cause?.message ?: message
    return if (meaningfulMessage != null) {
        "$meaningfulMessage [$errorCodeName]"
    } else {
        errorCodeName
    }
}

internal fun MediaRedirectFailure.toDisplayMessage(
    context: android.content.Context,
    effectiveMode: com.nuvio.tv.data.local.PlaybackHttpMode? = null,
    currentGeneration: Long? = null,
): String {
    val reasonResource = when (reason) {
        MediaRedirectStop.MISSING_LOCATION -> R.string.player_redirect_missing_location
        MediaRedirectStop.INVALID_LOCATION -> R.string.player_redirect_invalid_location
        MediaRedirectStop.DOWNGRADE, MediaRedirectStop.INSECURE_RESOURCE -> {
            if (effectiveMode == com.nuvio.tv.data.local.PlaybackHttpMode.ALLOW) R.string.player_redirect_http_context
            else R.string.player_redirect_insecure
        }
        MediaRedirectStop.LOOP -> R.string.player_redirect_loop
        MediaRedirectStop.LIMIT -> R.string.player_redirect_limit
        MediaRedirectStop.UNSAFE_METHOD -> R.string.player_redirect_unsafe_method
        MediaRedirectStop.TLS -> R.string.player_redirect_tls
    }
    val originResource = when (changedOrigin) {
        true -> R.string.player_redirect_origin_changed
        false -> R.string.player_redirect_same_origin
        null -> R.string.player_redirect_origin_unknown
    }
    val details = context.getString(
        R.string.player_redirect_details,
        status?.let { "HTTP $it" } ?: context.getString(R.string.player_redirect_no_response),
        context.getString(if (hasLocation) R.string.player_redirect_location_present else R.string.player_redirect_location_absent),
        "${fromScheme.uppercase()} → ${toScheme?.uppercase() ?: "?"}",
        context.getString(originResource),
        followedHops,
    )
    val modeDetails = httpAccess?.let {
        if (currentGeneration == null) "" else "\n" + context.getString(
            R.string.player_redirect_http_context_details, effectiveMode?.name ?: "?", currentGeneration, it.safeDetails()
        )
    }.orEmpty()
    return "${context.getString(reasonResource)}\n$details$modeDetails"
}

internal fun PlayerRuntimeController.presentTerminalPlaybackError(
    message: String,
    offerMpv: Boolean = false,
    httpPlaybackOffer: Long? = null,
    retryPlaybackNotFound: Boolean = false,
    retryLiveWindow: Boolean = false,
) {
    attemptDiagnostics.close(terminal = true)
    cancelNextEpisodeAutoPlayOnFatalError()
    _uiState.update {
        it.copy(
            error = message,
            httpPlaybackOffer = httpPlaybackOffer,
            canRetryPlaybackNotFound = retryPlaybackNotFound,
            canRetryLiveWindow = retryLiveWindow,
            isRenewingPlaybackSource = false,
            isBuffering = false,
            showSwitchToMpvErrorAction = offerMpv,
            showLoadingOverlay = false,
            showPauseOverlay = false,
            loadingIssueReportVisible = false,
            loadingIssueElapsedMs = 0L,
            playbackEnded = false,
            postPlayMode = null,
        )
    }
}

internal fun Throwable.toDisplayMessage(context: android.content.Context, fallback: String? = null): String {
    val meaningfulMessage = findMostRelevantCauseMessage()
    return meaningfulMessage
        ?: message?.takeIf { it.isNotBlank() }
        ?: fallback
        ?: context.getString(com.nuvio.tv.R.string.player_error_playback_fallback)
}

private fun Throwable.findMostRelevantCauseMessage(): String? {
    val candidates = buildList {
        var current: Throwable? = this@findMostRelevantCauseMessage
        while (current != null) {
            current.message
                ?.trim()
                ?.takeIf {
                    it.isNotBlank() &&
                        !it.equals("Playback error", ignoreCase = true) &&
                        !it.equals("Source error", ignoreCase = true) &&
                        !it.equals("Unexpected runtime error", ignoreCase = true)
                }
                ?.let(::add)
            current = current.cause
        }
    }
    return candidates.firstOrNull()
}

/**
 * Attempts an automatic retry of the current stream, preserving the playback position.
 *
 * The first retry re-prepares the current player, and the second retry fully rebuilds it,
 * so recovery stays on the loading overlay until playback succeeds or finally fails.
 *
 * Returns `true` if a retry was scheduled, `false` if the error should be shown to the user.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun PlayerRuntimeController.attemptAutoRetry(
    error: PlaybackException,
    detailedError: String
): Boolean {
    if (currentVideoTrackIsLikelyVc1 ||
        Vc1VideoFormatHeuristics.isLikelyVc1(streamName = _uiState.value.currentStreamName ?: streamName)
    ) {
        return false
    }
    if (!isRetryablePlaybackError(error)) return false
    if (errorRetryCount >= MAX_AUTO_RETRIES) return false

    val intent = RecoveryIntent(this)
    val attempt = errorRetryCount
    errorRetryCount++
    recordPlaybackRecoveryAction(TraceRecoveryAction.GENERIC_RETRY, RETRY_DELAY_MS)

    Log.w(
        PlayerRuntimeController.TAG,
        "Auto-retry ${attempt + 1}/$MAX_AUTO_RETRIES after ${RETRY_DELAY_MS}ms for: $detailedError"
    )

    // Capture the current position so we can resume after re-init.
    val savedPosition = _exoPlayer?.currentPosition?.takeIf { it > 0L } ?: 0L
    val isFirstAttempt = attempt == 0

    errorRetryJob?.cancel()
    errorRetryJob = scope.launch {
        _uiState.update {
            it.copy(
                error = null,
                showLoadingOverlay = if (isFirstAttempt) false else it.loadingOverlayEnabled,
                showPauseOverlay = false
            )
        }

        delay(RETRY_DELAY_MS)
        if (!intent.current() || _exoPlayer?.isPlaying == true) return@launch
        val paused = userPausedManually

        if (isFirstAttempt) {
            // Lightweight recovery: re-prepare the same source without destroying the player.
            val player = _exoPlayer
            if (player != null) {
                if (savedPosition > 0L) {
                    val parameters = player.seekParameters
                    try {
                        player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
                        player.seekTo(savedPosition)
                    } finally {
                        player.setSeekParameters(parameters)
                    }
                }
                openExoRecoveryAttempt()
                player.prepare()
                // Only resume playback if the user hadn't paused.
                player.playWhenReady = !paused
            } else {
                releasePlayer(flushPlaybackState = false)
                if (savedPosition > 0L) {
                    _uiState.update { it.copy(pendingSeekPosition = savedPosition) }
                }
                reinitializeCurrentStream(startPaused = paused)
            }
        } else {
            // Full teardown — clears any corrupt decoder/internal state.
            releasePlayer(flushPlaybackState = false)
            if (savedPosition > 0L) {
                _uiState.update { it.copy(pendingSeekPosition = savedPosition) }
            }
            reinitializeCurrentStream(startPaused = paused)
        }
    }
    return true
}

/**
 * Resets the retry counter. Call this whenever playback enters a healthy state
 * (first frame rendered, or user-initiated retry).
 */
internal fun PlayerRuntimeController.resetErrorRetryState() {
    startupRetryCount = 0
    errorRetryCount = 0
    parsingErrorProbeAttempted = false
    pendingAudioPcmFallbackRebuild = false
    errorRetryJob?.cancel()
    errorRetryJob = null
}

internal fun PlayerRuntimeController.scheduleStableProgressReset() {
    stableProgressResetJob?.cancel()
    val observedPlayer = _exoPlayer ?: return
    val progress = sourceRenewalBudget.progressMark(observedPlayer.recoveryProgressPosition())
    val continuity = playbackRecoverySession.continuity
    val generation = playbackHttpConsent.generation
    stableProgressResetJob = scope.launch {
        delay(if (continuity.continuousLive) 12_000L else STABLE_PROGRESS_RESET_DELAY_MS)
        val player = _exoPlayer ?: return@launch
        if (player === observedPlayer && generation == playbackHttpConsent.generation &&
            player.playbackState == Player.STATE_READY && player.isPlaying &&
            continuity.confirmsPlayback(player.isCurrentMediaItemLive, player.isCurrentMediaItemDynamic, player.duration)
        ) {
            // Seconds of steady playback confirm a tunneled stream really decodes.
            tunneledFirstFrameAssumed = false
            val position = player.recoveryProgressPosition()
            sourceRenewalBudget.observeStableProgress(progress, position)
            if (sourceRenewalBudget.hasStableProgress(progress, position)) {
                val windowRecovered = playbackRecoverySession.liveWindow.hasRecovery
                playbackRecoverySession.liveWindow.reset()
                playbackRecoverySession.playbackNetwork = currentPlaybackNetwork(context)
                if (playbackRecovery != null) {
                    recordLoadingDiagnosticEvent("network_recovery", "stable_progress")
                    cancelPlaybackSourceRenewal()
                    _uiState.update { it.copy(showLoadingOverlay = false, loadingMessage = null) }
                } else if (windowRecovered) {
                    recordPlaybackRecoveryAction(TraceRecoveryAction.STABLE_PROGRESS)
                }
            }
            resetErrorRetryState()
        }
    }
}

private fun Player.recoveryProgressPosition(): Long {
    val position = currentPosition
    if (!isCurrentMediaItemLive || !isCurrentMediaItemDynamic) return position
    val timeline = currentTimeline
    val index = currentMediaItemIndex
    if (index !in 0 until timeline.windowCount) return position
    // HLS can advance while the playhead stays at the same offset in a sliding window.
    val window = timeline.getWindow(index, Timeline.Window())
    val start = window.windowStartTimeMs.takeUnless { it == C.TIME_UNSET } ?: window.positionInFirstPeriodMs
    return start + position
}

internal fun PlayerRuntimeController.cancelStableProgressReset() {
    stableProgressResetJob?.cancel()
    stableProgressResetJob = null
}

internal fun PlayerRuntimeController.refreshStableProgressResetGate() {
    if (!hasRenderedFirstFrame) return
    val player = _exoPlayer ?: return
    val healthy = player.playbackState == Player.STATE_READY && player.isPlaying
    if (healthy) {
        if (stableProgressResetJob?.isActive != true) {
            scheduleStableProgressReset()
        }
    } else {
        cancelStableProgressReset()
    }
}

/**
 * Silent PCM audio fallback for ERROR_CODE_AUDIO_TRACK_INIT_FAILED (5001).
 *
 * When the decoder is set to EXTENSION_RENDERER_MODE_ON (decoderPriority == 1,
 * the default) and tunneling is NOT active, audio passthrough may fail on certain devices/formats.
 * Instead of tearing down and re-building the entire player, we apply an
 * imperceptible speed change (1.00001×) which forces ExoPlayer to decode audio
 * through the software PCM pipeline — identical to what happens when the user
 * manually changes playback speed.
 *
 * This is a one-shot attempt per stream; if it fails again the normal retry
 * logic takes over.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun PlayerRuntimeController.tryAudioTrackPcmFallback(
    error: PlaybackException
): Boolean {
    if (error.errorCode != PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED) return false
    if (hasTriedAudioPcmFallback) return false
    if (cachedDecoderPriority != 1) return false // Only for EXTENSION_RENDERER_MODE_ON
    if (_uiState.value.tunnelingEnabled) return false

    hasTriedAudioPcmFallback = true
    pendingAudioPcmFallbackRebuild = true

    val player = _exoPlayer ?: return false
    val savedPosition = player.currentPosition.takeIf { it > 0L } ?: 0L
    val paused = userPausedManually

    Log.d(PlayerRuntimeController.TAG, "Audio track init failed (5001) — rebuilding player with PCM forcing, position=${savedPosition}ms")
    showRecoveryOverlay()

    errorRetryJob?.cancel()
    errorRetryJob = scope.launch {
        releasePlayer(flushPlaybackState = false)
        if (savedPosition > 0L) {
            _uiState.update { it.copy(pendingSeekPosition = savedPosition) }
        }
        reinitializeCurrentStream(startPaused = paused)
    }

    return true
}

/**
 * Takes the next step of [PlayerAudioFallbackPolicy] for an audio failure on the current stream.
 * Returns false once every step is in force, so the caller falls through to the rest of the chain.
 */
internal fun PlayerRuntimeController.tryNextAudioFallbackStep(positionMs: Long): Boolean {
    val step = PlayerAudioFallbackPolicy.nextStep(
        safeAudioActive = isSafeAudioModeActiveForCurrentPlayback,
        pcmForced = hasTriedAudioPcmFallback,
        audioDisabled = isAudioDisabledForCurrentPlayback
    ) ?: return false
    when (step) {
        PlayerAudioFallbackPolicy.Step.SAFE_AUDIO -> {
            safeAudioForcedStreamUrls.add(currentStreamUrl)
            retryCurrentStreamWithSafeAudioFallback(positionMs)
        }
        PlayerAudioFallbackPolicy.Step.FORCE_PCM -> {
            hasTriedAudioPcmFallback = true
            pendingAudioPcmFallbackRebuild = true
            retryCurrentStreamWithSafeAudioFallback(positionMs)
        }
        PlayerAudioFallbackPolicy.Step.DISABLE_AUDIO -> {
            pendingAudioPcmFallbackRebuild = true
            audioDisabledForcedStreamUrls.add(currentStreamUrl)
            retryCurrentStreamWithAudioDisabled(positionMs)
        }
    }
    return true
}

/**
 * DV7-to-HEVC decoder fallback for ERROR_CODE_DECODER_INIT_FAILED (4003).
 *
 * When decoderPriority == 1 (EXTENSION_RENDERER_MODE_ON) and the decoder
 * fails to initialise, this is often caused by Dolby Vision profile 7
 * content on devices without a DV decoder.  Enabling the DV7-to-HEVC
 * mapping allows the HEVC decoder to handle the stream instead.
 *
 * Unlike the PCM fallback this requires a full player rebuild because
 * the mapping is baked into the renderers factory at build time.
 * Tunneling state does not matter for this fallback.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun PlayerRuntimeController.tryDv7HevcFallback(
    error: PlaybackException
): Boolean {
    if (error.errorCode != PlaybackException.ERROR_CODE_DECODER_INIT_FAILED) return false
    if (hasTriedDv7HevcFallback) return false
    if (cachedDecoderPriority != 1) return false
    // Skip if DV7-to-HEVC is already active — nothing more we can do.
    if (forceDv7ToHevc) return false

    hasTriedDv7HevcFallback = true
    forceDv7ToHevc = true

    val paused = userPausedManually
    val savedPosition = _exoPlayer?.currentPosition?.takeIf { it > 0L } ?: 0L

    Log.d(
        PlayerRuntimeController.TAG,
        "Decoder init failed (4003) — retrying with DV7-to-HEVC mapping, position=${savedPosition}ms"
    )

    resetErrorRetryState()

    // Show loading overlay with fallback info instead of error screen.
    errorRetryJob = scope.launch {
        showRecoveryOverlay()

        releasePlayer(flushPlaybackState = false)
        if (savedPosition > 0L) {
            _uiState.update { it.copy(pendingSeekPosition = savedPosition) }
        }
        reinitializeCurrentStream(startPaused = paused)
    }
    return true
}

internal fun PlayerRuntimeController.tryParsingErrorProbeFallback(
    error: PlaybackException,
    detailedError: String,
    allowEngineFailover: Boolean,
    savedPosition: Long = 0L,
    paused: Boolean = userPausedManually
): Boolean {
    if (currentVideoTrackIsLikelyVc1 ||
        Vc1VideoFormatHeuristics.isLikelyVc1(streamName = _uiState.value.currentStreamName ?: streamName)
    ) {
        return false
    }
    if (error.findCause<HlsPlaylistTracker.PlaylistResetException>() != null) return false
    val isSourceOrParsingError = error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
        error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
        error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ||
        error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
        error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
        error.findCause<androidx.media3.exoplayer.source.UnrecognizedInputFormatException>() != null ||
        error.cause?.toString()?.contains("UnrecognizedInputFormatException") == true

    if (!isSourceOrParsingError) return false
    if (parsingErrorProbeAttempted) return false
    val mediaHttp = exoHttpAttempt?.takeIf(playbackHttpConsent::isCurrent) ?: return false
    parsingErrorProbeAttempted = true
    val intent = RecoveryIntent(this)
    val httpAttempt = playbackHttpConsent.generation

    val previousMimeType = currentStreamMimeType
    Log.w(
        PlayerRuntimeController.TAG,
        "Source/parsing error [${error.errorCode}] detected (previous mimeType=$previousMimeType). " +
            "Probing stream format..."
    )

    errorRetryJob?.cancel()
    errorRetryJob = scope.launch {
        if (!intent.current() || httpAttempt != playbackHttpConsent.generation || _exoPlayer?.isPlaying == true) return@launch
        showRecoveryOverlay()
        val probedMime = PlayerMediaSourceFactory.probeNetworkMimeType(
            url = currentStreamUrl,
            headers = currentHeaders,
            httpAccess = mediaHttp.access,
        )
        if (!intent.current() || httpAttempt != playbackHttpConsent.generation || _exoPlayer?.isPlaying == true) return@launch

        // Skip the larger Blu-ray probe once MIME recovery has identified an adaptive manifest.
        val adaptiveManifest = probedMime == MimeTypes.APPLICATION_M3U8 || probedMime == MimeTypes.APPLICATION_MPD ||
            probedMime == MimeTypes.APPLICATION_SS
        if (!adaptiveManifest && currentStreamBluray == null && !BlurayPlaylistResolver.isLikelyBdavM2tsUrl(currentStreamUrl)) {
            val bluray = PlayerMediaSourceFactory.probeBlurayLayout(url = currentStreamUrl, headers = currentHeaders)
            if (!intent.current() || httpAttempt != playbackHttpConsent.generation || _exoPlayer?.isPlaying == true) return@launch
            if (bluray != null) {
                Log.i(PlayerRuntimeController.TAG, "Stream probe found Blu-ray ${bluray::class.simpleName}. Retrying playback...")
                currentStreamBluray = bluray
                releasePlayer(flushPlaybackState = false)
                if (savedPosition > 0L) {
                    _uiState.update { it.copy(pendingSeekPosition = savedPosition) }
                }
                initializePlayer(
                    currentStreamUrl,
                    currentHeaders,
                    overrideInternalPlayerEngine = runtimeInternalPlayerEngineOverride,
                    startPaused = paused
                )
                return@launch
            }
        }
        if (probedMime != null && probedMime != previousMimeType) {
            Log.i(
                PlayerRuntimeController.TAG,
                "Stream probe resolved mimeType=$probedMime (was $previousMimeType). Retrying playback..."
            )
            currentStreamMimeType = probedMime
            currentStreamResponseHeaders = emptyMap()
            releasePlayer(flushPlaybackState = false)
            if (savedPosition > 0L) {
                _uiState.update { it.copy(pendingSeekPosition = savedPosition) }
            }
            reinitializeCurrentStream(startPaused = paused)
        } else if (probedMime == null && previousMimeType == MimeTypes.APPLICATION_M3U8) {
            currentStreamMimeType = null
            currentStreamResponseHeaders = emptyMap()
            releasePlayer(flushPlaybackState = false)
            if (savedPosition > 0L) {
                _uiState.update { it.copy(pendingSeekPosition = savedPosition) }
            }
            reinitializeCurrentStream(startPaused = paused)
        } else {
            if (tryFallbackToNextSourceAfterError(detailedError)) {
                return@launch
            }
            if (maybeAutoSwitchInternalPlayerOnStartupError(detailedError = detailedError, allowEngineFailover = allowEngineFailover)) {
                return@launch
            }
            if (attemptAutoRetry(error, detailedError)) {
                return@launch
            }
            if (tryServerFallback()) {
                return@launch
            }
            val userFacingError = error.toDisplayMessage(context)
            if (tryNextStream(userFacingError)) return@launch
            _uiState.update {
                it.copy(
                    error = userFacingError,
                    isBuffering = false,
                    showLoadingOverlay = false,
                    showPauseOverlay = false
                )
            }
        }
    }
    return true
}
