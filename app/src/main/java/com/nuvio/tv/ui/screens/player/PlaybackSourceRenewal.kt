package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.nuvio.tv.core.util.findCause
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import com.nuvio.tv.R
import com.nuvio.tv.core.debrid.DirectDebridPlayableResult
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.repository.AddonSourceRenewal
import com.nuvio.tv.domain.repository.RejectedAddonSource
import com.nuvio.tv.domain.repository.StreamRepository
import java.io.IOException
import java.security.MessageDigest
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal enum class RejectedMediaResource(val label: Int) {
    ENTRY(R.string.player_404_media),
    MANIFEST(R.string.player_404_manifest),
    INITIALIZATION(R.string.player_404_segment),
    SEGMENT(R.string.player_404_segment),
    KEY(R.string.player_404_key),
    UNKNOWN(R.string.player_404_unknown);

    val canRenewSource get() = this == ENTRY || this == MANIFEST
}

/** The same exception travels from the loader policy to the player's fatal error callback. */
internal class PlaybackLoadFailures {
    private val types = WeakHashMap<InvalidResponseCodeException, Int>()

    @Synchronized fun record(failure: InvalidResponseCodeException, dataType: Int) {
        if (types.size >= 32) types.clear()
        types[failure] = dataType
    }

    @Synchronized fun classify(failure: InvalidResponseCodeException, source: String, adaptive: Boolean): RejectedMediaResource {
        val type = types.remove(failure)
        return when {
            type == C.DATA_TYPE_MANIFEST -> RejectedMediaResource.MANIFEST
            type == C.DATA_TYPE_DRM -> RejectedMediaResource.KEY
            !adaptive && failure.dataSpec.uri.toString() == source -> RejectedMediaResource.ENTRY
            adaptive && type == C.DATA_TYPE_MEDIA_INITIALIZATION -> RejectedMediaResource.INITIALIZATION
            adaptive && type == C.DATA_TYPE_MEDIA -> RejectedMediaResource.SEGMENT
            failure.dataSpec.uri.toString() == source && type == null -> RejectedMediaResource.ENTRY
            else -> RejectedMediaResource.UNKNOWN
        }
    }
}

internal class SourceRenewalBudget {
    private var used = false
    private var retryAfter = 0L
    private var seekGeneration = 0L

    fun canRetry(now: Long) = now >= retryAfter

    fun reserve(manual: Boolean, now: Long): Boolean {
        if (!canRetry(now) || (used && !manual)) return false
        used = true
        return true
    }

    fun defer(now: Long, delayMs: Long) {
        retryAfter = maxOf(retryAfter, now + delayMs.coerceIn(0, Long.MAX_VALUE - now))
    }

    fun seek() { seekGeneration++ }

    fun progressMark(positionMs: Long) = positionMs to seekGeneration

    fun observeStableProgress(mark: Pair<Long, Long>, positionMs: Long) {
        if (hasStableProgress(mark, positionMs)) used = false
    }

    fun hasStableProgress(mark: Pair<Long, Long>, positionMs: Long): Boolean =
        seekGeneration == mark.second && positionMs - mark.first >= 2_000L

    fun reset() { used = false; retryAfter = 0L; seekGeneration++ }
}

internal data class RenewalResume(val position: Long?, val paused: Boolean)

private val recoveryIncidentIds = AtomicLong()

internal data class PlaybackRecoveryFailure(
    val message: String,
    val resource: RejectedMediaResource?,
    val status: Int?,
    val renew: Boolean,
    val renewBeforeReopening: Boolean,
    val canReopen: Boolean,
    val retryAfterMs: Long? = null,
    val stalledAtPosition: Long? = null,
    val liveWindow: Boolean = false,
    val freshRepresentation: Boolean = false,
    val liveMiss: LiveSegmentMiss? = null,
    val retainedVod: RetainedVodProof? = null,
)

// Media3 can prepare a failed, idle player with its existing item. Keep the
// full reset available for the last two attempts, without changing the budget.
internal fun PlaybackRecoveryFailure.canRetryLiveSegment(
    attempt: Int, sameTransport: Boolean, liveHls: Boolean, resumeMs: Long?,
): Boolean = attempt in 2..3 && sameTransport && liveHls && resumeMs == null &&
    status == 404 && resource == RejectedMediaResource.SEGMENT && canReopen &&
    !liveWindow && stalledAtPosition == null && !renewBeforeReopening

/** A successful prepare can end an incident, but cannot refund that source's requests. */
internal class PlaybackRecoverySession {
    val renewals = PlaybackRenewals()
    var episode = EpisodeOpening()
        private set
    var lookup: LivePlaylistLookup? = null
    val liveWindow = LiveWindowRecoveryBudget()
    // Remains spent across READY, URL rotations and replacement HTTP attempts.
    var retainedVodUsed = false
        private set

    fun reserveRetainedVod(): Boolean {
        if (retainedVodUsed) return false
        retainedVodUsed = true
        return true
    }

    private var restartedFile = false
    fun reserveFileRestart(): Boolean {
        if (restartedFile) return false
        restartedFile = true
        return true
    }
    var userLiveDelay = false
    var hlsBudget = HlsRepairBudget()
        private set
    var continuity = PlaybackSourceContinuity()
        private set
    var playbackNetwork: Network? = null
    private var lastLookupMs: Long? = null
    private var serverDeadlineMs = 0L
    private val attemptedUrls = hashSetOf<String>()

    fun lookupWaitMs(now: Long): Long =
        lastLookupMs?.let { (60_000L - (now - it)).coerceAtLeast(0L) } ?: 0L

    fun reserveLookup(now: Long): Boolean {
        if (lookupWaitMs(now) > 0 || serverWaitMs(now) > 0) return false
        lastLookupMs = now
        return true
    }

    fun deferForServer(now: Long, delayMs: Long?) {
        if (delayMs != null) {
            serverDeadlineMs = maxOf(serverDeadlineMs, now + delayMs.coerceIn(0L, Long.MAX_VALUE - now))
        }
    }

    fun serverWaitMs(now: Long): Long = (serverDeadlineMs - now).coerceAtLeast(0L)

    // Keep exact cycle detection bounded. An exhausted history requires a new
    // manual source session. Keep only fingerprints of potentially signed links.
    fun useUrl(url: String): Boolean = attemptedUrls.size < MAX_TRACKED_URLS &&
        attemptedUrls.add(MessageDigest.getInstance("SHA-256").digest(url.encodeToByteArray())
            .joinToString("") { "%02x".format(it) })

    fun reset() {
        episode = EpisodeOpening()
        lookup?.cancel()
        lookup = null
        liveWindow.reset()
        hlsBudget = HlsRepairBudget()
        lastLookupMs = null
        serverDeadlineMs = 0L
        attemptedUrls.clear()
        userLiveDelay = false
        restartedFile = false
        retainedVodUsed = false
        continuity = PlaybackSourceContinuity()
        playbackNetwork = null
    }

    private companion object { const val MAX_TRACKED_URLS = 256 }
}

// A user pause cancels the waiting job, not the unconsumed seek. Track the
// media and the physical attempt separately from the job's RecoveryIntent.
internal class PendingVodRebuild(private val owner: PlayerRuntimeController, val target: Long) {
    private val profile = owner.profileId
    private val content = owner.contentId
    private val video = owner.currentVideoId
    private val season = owner.currentSeason
    private val episode = owner.currentEpisode
    private val source = owner.currentStreamUrl
    private val addon = owner.currentAddonSourceKey
    private var command = owner.commandSerial
    private var binding: Binding? = null

    private class Binding(c: PlayerRuntimeController) {
        private val player = c._exoPlayer
        private val generation = c.playbackHttpConsent.generation
        private val attempt = c.attemptDiagnostics.current(generation)?.id

        fun current(c: PlayerRuntimeController) = player === c._exoPlayer &&
            generation == c.playbackHttpConsent.generation &&
            attempt == c.attemptDiagnostics.current(generation)?.id
    }

    private fun pending(incident: PlaybackRecoveryIncident) = with(owner) {
        playbackRecovery === incident && incident.pendingVodRebuild === this@PendingVodRebuild &&
            incident.session === playbackRecoverySession && !incident.ready && !isInBackground &&
            incident.policy === deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy &&
            profile == profileId && content == contentId && video == currentVideoId &&
            season == currentSeason && episode == currentEpisode && source == currentStreamUrl &&
            addon == currentAddonSourceKey && target == incident.resumePosition &&
            target == _uiState.value.pendingSeekPosition && playerSettingsDataStore.currentUsageOwner(usageScope)
    }

    private fun sameAttempt(incident: PlaybackRecoveryIncident): Boolean {
        val bound = binding
        if (bound != null) return bound.current(owner)
        if (!incident.preparing) return false
        binding = Binding(owner)
        return true
    }

    fun matches(c: PlayerRuntimeController, incident: PlaybackRecoveryIncident) =
        c === owner && command == c.commandSerial && pending(incident) && sameAttempt(incident)

    // The event handler issues exactly one command before toggling incident.paused.
    // A seek, a skipped command, or a different player cannot renew this binding.
    fun onPauseChanged(incident: PlaybackRecoveryIncident) {
        if (owner.commandSerial == command + 1 && owner.userPausedManually == incident.paused &&
            pending(incident) && sameAttempt(incident)) command = owner.commandSerial
    }

    // Only the watchdog can explicitly transfer the validated intent across
    // releasePlayer(). The next wait belongs to the detached generation.
    fun afterTimeoutRelease(incident: PlaybackRecoveryIncident): Boolean {
        if (owner._exoPlayer != null || command != owner.commandSerial || !pending(incident)) return false
        binding = Binding(owner)
        return true
    }
}

internal class PlaybackRecoveryIncident(
    val policy: PlaybackHttpPolicy,
    resume: RenewalResume,
    initialUrl: String,
    var failure: PlaybackRecoveryFailure,
    val session: PlaybackRecoverySession = PlaybackRecoverySession(),
) {
    val id = recoveryIncidentIds.incrementAndGet()
    var attempts = 0
        private set
    var pendingVodRebuild: PendingVodRebuild? = null
    var resumePosition = resume.position
    var paused = resume.paused
        set(value) {
            if (field != value) pendingVodRebuild?.onPauseChanged(this)
            field = value
        }
    var preparing = false
    var ready = false
    var livePlaylist = false
    var preparedEquivalent = false
    val livePlan = LiveRecoveryPlan()

    init { session.useUrl(initialUrl.toHttpUrlOrNull()?.recoveryUrlKey() ?: initialUrl) }

    fun deferForServer(now: Long, delayMs: Long?) = session.deferForServer(now, delayMs)

    fun serverWaitMs(now: Long): Long = session.serverWaitMs(now)

    private val firstMiss = failure.liveMiss
    private var secondMiss: LiveSegmentMiss? = null
    private var movedWait = false

    // Keep both early recovery opportunities (2 s and 5 s). Only after a third
    // failure of that exact default segment, count the 5 s already waited toward
    // the next 15 s publication interval. Repay the 5 s if another retry follows.
    private fun eligibleMiss() = failure.liveMiss?.takeIf {
        !paused && !session.userLiveDelay && failure.retryAfterMs == null &&
            failure.canRetryLiveSegment(2, true, session.continuity.continuousLive, resumePosition)
    }

    private fun unchangedDefault() = secondMiss?.stillDefault(eligibleMiss()) == true

    fun delayMs(now: Long): Long = maxOf(
        when (attempts) {
            // A prepared match has already waited at least 2 s since the load error.
            0 -> if (preparedEquivalent && livePlaylist && !paused) 0L else 2_000L
            1 -> 5_000L
            2 -> if (unchangedDefault()) 10_000L else 15_000L
            3 -> if (movedWait && unchangedDefault()) 35_000L else 30_000L
            else -> 60_000L
        },
        serverWaitMs(now),
        if (failure.canReopen) 0L else session.lookupWaitMs(now)
    )

    fun nextAttempt(): Int {
        if (attempts == 1) {
            secondMiss = eligibleMiss()?.takeIf { it.advancedFrom(firstMiss) }
        } else if (attempts == 2) {
            movedWait = unchangedDefault()
        }
        if (attempts < Int.MAX_VALUE) attempts++
        return attempts
    }

    fun reserveLookup(now: Long): Boolean = session.reserveLookup(now)

    fun useReplacement(url: String): Boolean = session.useUrl(url)
}

internal fun HttpUrl.recoveryUrlKey(): String = newBuilder().username("").password("").fragment(null).build().toString()

internal data class RenewedPlaybackSource(val replacement: Stream?, val lookup: AddonSourceRenewal)

internal suspend fun renewEquivalentPlaybackSource(
    repository: StreamRepository,
    request: RejectedAddonSource,
    identity: CachedSourceIdentity,
    resolve: suspend (Stream) -> Stream?,
): RenewedPlaybackSource = resolveEquivalentPlaybackSource(repository.renewRejectedSource(request), request, identity, resolve)

private suspend fun resolveEquivalentPlaybackSource(
    lookup: AddonSourceRenewal,
    request: RejectedAddonSource,
    identity: CachedSourceIdentity,
    resolve: suspend (Stream) -> Stream?,
): RenewedPlaybackSource {
    val found = if (lookup.networkResponse == false) null
        else findCachedSourceRefreshCandidate(lookup.streams, request.url, identity)
    val replacement = found?.let { candidate ->
        val unresolved = if (candidate.debridResolved) candidate.copy(url = null, externalUrl = null, debridResolved = false) else candidate
        resolve(unresolved)?.takeIf { stream ->
            val address = stream.getStreamUrl()?.toHttpUrlOrNull() ?: return@takeIf false
            address.recoveryUrlKey() != request.url.toHttpUrlOrNull()?.recoveryUrlKey()
        }
    }
    return RenewedPlaybackSource(replacement, lookup)
}

// A retry is an attempt to read the requested scene, not a progress confirmation.
// Scope this to a 502 at the entry of the same VOD. A replacement clip and a live
// stream have independent continuity rules.
private fun PlayerRuntimeController.failedEntryTarget(position: Long, duration: Long): Long? {
    val player = _exoPlayer ?: return null
    if (isShortPlaceholderDuration(duration) || player.isCurrentMediaItemLive) return null
    val target = vodSeek.recordRejectedRewind(player, position)
    if (target != null) return target.takeIf { duration <= 0L || it < duration }
    // A duplicate during backoff is still the same failure. The preparing flag
    // alone cannot identify it because scheduling the retry resets that flag.
    val previous = playbackRecovery ?: return null
    val outstanding = previous.pendingVodRebuild ?: return null
    if (position == 0L && !vodSeek.tracks(player) && previous.failure.status == 502 &&
        previous.failure.resource == RejectedMediaResource.ENTRY &&
        (duration <= 0L || outstanding.target < duration) && outstanding.matches(this, previous)) {
        return outstanding.target
    }
    previous.pendingVodRebuild = null
    return null
}

// prepare() retains an idle player's position. Recheck the current sample after
// waiting and only reapply the active rewind if the player still contradicts it.
private fun PlayerRuntimeController.restoreFailedRewind(player: ExoPlayer, target: Long) {
    if (player.isCurrentMediaItemLive || !player.isCurrentMediaItemSeekable) return
    val duration = player.duration
    if (isShortPlaceholderDuration(duration) || (duration > 0L && target >= duration)) return
    if (vodSeek.rejectedRewindTarget(player, player.currentPosition) != target) return
    val previous = player.seekParameters
    try {
        player.setSeekParameters(SeekParameters.PREVIOUS_SYNC)
        player.seekTo(target)
    } finally {
        player.setSeekParameters(previous)
    }
}

internal fun PlayerRuntimeController.handleNetworkPlaybackFailure(
    error: PlaybackException,
    message: String,
    position: Long,
    live: Boolean,
    paused: Boolean,
    response: InvalidResponseCodeException?,
    resource: RejectedMediaResource?,
): Boolean {
    val http = currentStreamUrl.toHttpUrlOrNull()
    val rtsp = currentStreamUrl.startsWith("rtsp://", ignoreCase = true)
    if ((!rtsp && http == null) || PlayerMediaSourceFactory.isLoopbackUrl(currentStreamUrl)) return false
    val conflict = error.findCause<MediaIntervalFailure>()
    if (conflict != null) {
        // Never mix byte ranges from two representations. Only a clean reopen of the
        // same uncached item is eligible, once per source session, at a media time.
        if (playbackRecovery != null) cancelPlaybackSourceRenewal()
        if (conflict.reason != IntervalIssue.ETAG || live || rtsp || !hasRenderedFirstFrame ||
            mediaSourceFactory.vodCacheEnabled || mediaSourceFactory.useParallelConnections ||
            position !in 1L until (_exoPlayer?.duration ?: 0L) ||
            playbackRecoverySession.continuity.continuousLive ||
            !playbackRecoverySession.reserveFileRestart()) return false
        return startPlaybackRecovery(PlaybackRecoveryFailure(message, null, null, false, false, true,
            freshRepresentation = true), RenewalResume(position, paused))
    }
    val status = response?.responseCode
    val expiryHint = currentStreamUrl == linkCacheSourceUrl || currentStreamUrl.hasLikelyExpiringPlaybackCredentials()
    val renewable = http != null && !currentAddonSourceKey.isNullOrBlank() && resource != RejectedMediaResource.KEY &&
        when (status) {
            404 -> resource?.canRenewSource == true || resource == RejectedMediaResource.SEGMENT ||
                resource == RejectedMediaResource.INITIALIZATION || expiryHint
            401, 403, 410 -> shouldRefreshPlaybackLink(status, hasRenderedFirstFrame, expiryHint)
            null -> expiryHint && error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
            else -> false
        }
    val networkFailure = when (status) {
        404, 408, 429, in 500..504, in 506..599 -> status != 501
        null -> error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
            error.findCause<java.net.SocketTimeoutException>() != null ||
            error.findCause<java.net.SocketException>() != null ||
            error.findCause<java.net.UnknownHostException>() != null
        else -> false
    }
    val liveWindow = LiveWindowPlaybackRecovery.isLiveWindowFailure(error, live)
    val canReopen = (networkFailure && error.findCause<javax.net.ssl.SSLException>() == null) || liveWindow
    val renewFirst = renewable && (resource?.canRenewSource == true || status == 401 || status == 403 || status == 410 ||
        (status == null && !canReopen && error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
    if (!canReopen && !renewFirst) {
        if (playbackRecovery != null) cancelPlaybackSourceRenewal()
        return false
    }
    val segmentWait = if (response?.responseCode == 404 && resource == RejectedMediaResource.SEGMENT)
        playbackRecoverySession.hlsBudget.remaining(response, SystemClock.elapsedRealtime()) else null
    val retryAfter = segmentWait ?: response?.headerFields?.entries
        ?.firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }?.value?.firstOrNull()
        ?.let { com.nuvio.tv.core.network.sourceRetryAfterMs(it) }
    val liveMiss = if (response != null && status == 404 && resource == RejectedMediaResource.SEGMENT &&
        retryAfter == null && !liveWindow && !paused && !playbackRecoverySession.userLiveDelay &&
        playbackRecoverySession.continuity.continuousLive && playbackRecoverySession.hlsBudget.observedDirect(response)) {
        _exoPlayer?.let { player ->
            val manifest = player.currentManifest as? androidx.media3.exoplayer.hls.HlsManifest ?: return@let null
            LiveSegmentMiss.capture(manifest, response.dataSpec.uri.toString(), HlsSourceHandoff.defaultPosition(player))
        }
    } else null
    val failure = PlaybackRecoveryFailure(message, resource, status, renewable, renewFirst, canReopen, retryAfter,
        liveWindow = liveWindow, liveMiss = liveMiss)
    val continuity = playbackRecoverySession.continuity
    val resumePosition = if (live || continuity.continuousLive) null else {
        val duration = _exoPlayer?.duration ?: 0L
        val corrected = if (status == 502 && resource == RejectedMediaResource.ENTRY)
            failedEntryTarget(position, duration) else null
        when {
            continuity.isReplacedVod(duration) -> continuity.vodPositionMs
            corrected != null -> corrected
            duration > 0L && !isShortPlaceholderDuration(duration) -> position.coerceAtLeast(0L)
            else -> position.takeIf { it > 0L } ?: continuity.vodPositionMs
        }
    }
    val playlistFailure = resource == RejectedMediaResource.MANIFEST && status == 404 && renewable &&
        continuity.continuousLive && !paused && !playbackRecoverySession.userLiveDelay && !liveWindow &&
        hasRenderedFirstFrame && _exoPlayer?.currentManifest is androidx.media3.exoplayer.hls.HlsManifest
    val stage = playbackRecoverySession.lookup
    if (!playlistFailure || stage?.fault?.get() !== response || retryAfter != null ||
        !stage.token.valid() || stage.network != currentPlaybackNetwork(context) ||
        stage.policy !== deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy) cancelLiveLookup()
    return startPlaybackRecovery(failure, RenewalResume(resumePosition, paused), playlistFailure)
}

/** Called from the current ExoPlayer's real ENDED event before watch accounting. */
internal fun PlayerRuntimeController.handleUnexpectedPlaybackEnd(reason: PlaybackSourceContinuity.UnexpectedEnd) {
    val continuity = playbackRecoverySession.continuity
    val message = context.getString(R.string.player_source_ended_unexpectedly)
    val renewable = currentStreamUrl.toHttpUrlOrNull() != null &&
        !PlayerMediaSourceFactory.isLoopbackUrl(currentStreamUrl) && !currentAddonSourceKey.isNullOrBlank()
    val position = if (reason == PlaybackSourceContinuity.UnexpectedEnd.VOD_REPLACEMENT)
        continuity.vodPositionMs else null
    if (!renewable || !startPlaybackRecovery(
            PlaybackRecoveryFailure(message, null, null, renew = true, renewBeforeReopening = true, canReopen = false),
            RenewalResume(position, userPausedManually)
        )
    ) {
        cancelPlaybackSourceRenewal()
        cancelNextEpisodeAutoPlayOnFatalError()
        presentTerminalPlaybackError(message)
    }
}

internal fun PlayerRuntimeController.handleStalledPlayback(
    position: Long, live: Boolean, proof: RetainedVodProof? = null,
): Boolean {
    val url = currentStreamUrl
    val rtsp = url.startsWith("rtsp://", ignoreCase = true)
    if (!rtsp && (url.toHttpUrlOrNull() == null || PlayerMediaSourceFactory.isLoopbackUrl(url))) return false
    if (proof != null && (live || rtsp || playbackRecovery != null ||
            !validRetainedNetwork(proof.sample.network) || !playbackRecoverySession.reserveRetainedVod())) return false
    return startPlaybackRecovery(
        PlaybackRecoveryFailure(
            context.getString(R.string.player_source_stalled), null, null,
            retainedVod = proof,
            renew = proof == null && !rtsp && !currentAddonSourceKey.isNullOrBlank(),
            renewBeforeReopening = false,
            canReopen = true,
            stalledAtPosition = position,
        ),
        RenewalResume(position.takeUnless { live }, userPausedManually)
    )
}

internal fun PlayerRuntimeController.startPlaybackRecovery(
    failure: PlaybackRecoveryFailure,
    resume: RenewalResume,
): Boolean = startPlaybackRecovery(failure, resume, livePlaylist = false)

private fun PlayerRuntimeController.startPlaybackRecovery(
    failure: PlaybackRecoveryFailure,
    resume: RenewalResume,
    livePlaylist: Boolean,
): Boolean {
    val policy = deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy ?: return false
    val previous = playbackRecovery?.takeIf { it.policy === policy }
    previous?.pendingVodRebuild?.let { outstanding ->
        if (failure.status != 502 || failure.resource != RejectedMediaResource.ENTRY ||
            outstanding.target != resume.position) previous.pendingVodRebuild = null
    }
    if (previous != null && !previous.preparing && sourceRenewalJob?.isActive == true &&
        !(previous.failure.stalledAtPosition != null && failure.stalledAtPosition == null) &&
        (failure.canReopen || !previous.failure.canReopen)
    ) {
        previous.resumePosition = resume.position
        previous.deferForServer(SystemClock.elapsedRealtime(), failure.retryAfterMs)
        return true
    }
    val incident = previous ?: PlaybackRecoveryIncident(policy, resume, currentStreamUrl, failure, playbackRecoverySession)
    playbackRecovery = incident
    if (previous == null) incident.livePlaylist = livePlaylist
    val stage = playbackRecoverySession.lookup
    if (!livePlaylist || previous != null) cancelLiveLookup()
    else if (stage != null && stage.usable(SystemClock.elapsedRealtime())) {
        val ready = findCachedSourceRefreshCandidate(
            stage.reply?.streams.orEmpty(), currentStreamUrl, currentCachedSourceIdentity(stage.request.addonName)
        )
        incident.preparedEquivalent = ready?.url?.toHttpUrlOrNull()?.let { url ->
            url.recoveryUrlKey() != currentStreamUrl.toHttpUrlOrNull()?.recoveryUrlKey()
        } == true
    }
    incident.resumePosition = resume.position
    incident.failure = if (previous?.failure?.liveWindow == true) failure.copy(liveWindow = true) else failure
    incident.deferForServer(SystemClock.elapsedRealtime(), failure.retryAfterMs)
    schedulePlaybackRecovery(incident)
    return true
}

private fun PlayerRuntimeController.isCurrent(incident: PlaybackRecoveryIncident): Boolean =
    playbackRecovery === incident && deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy === incident.policy

private fun PlayerRuntimeController.schedulePlaybackRecovery(incident: PlaybackRecoveryIncident) {
    sourceRenewalJob?.cancel()
    sourceFallbackJob?.cancel()
    if (incident.failure.freshRepresentation && incident.attempts > 0) {
        endMediaRecovery(incident)
        return
    }
    if (!incident.failure.liveWindow && incident.attempts >= 5) {
        incidents.signal("LIMIT", true)
        endMediaRecovery(incident)
        return
    }
    if (incident.failure.liveWindow && !incident.session.liveWindow.canReopenAfterWait) {
        recordLoadingDiagnosticEvent("network_recovery", "terminal")
        cancelPlaybackSourceRenewal()
        _exoPlayer?.stop()
        presentTerminalPlaybackError(context.getString(R.string.player_error_live_window_recovery), retryLiveWindow = true)
        return
    }
    incident.preparing = false
    incident.ready = false
    val token = RecoveryIntent(this)
    val failedUrl = currentStreamUrl
    val failure = incident.failure
    val guard = if (failure.stalledAtPosition != null && incident.resumePosition != null &&
        incident.attempts == 0 && _exoPlayer?.playbackState == Player.STATE_BUFFERING) vodSample() else null
    // A live segment can arrive after the watchdog fires but before the scheduled
    // stop. Check again after every suspension, including connectivity changes.
    val liveGuard = if (failure.stalledAtPosition != null && incident.resumePosition == null &&
        incident.attempts == 0) _exoPlayer?.takeIf { it.playbackState == Player.STATE_BUFFERING }
            ?.let { it.currentPosition to it.totalBufferedDuration } else null
    val now = SystemClock.elapsedRealtime()
    val wait = incident.delayMs(now)
    if (failure.status == 404) {
        currentLog()?.wait404(incident.attempts + 1, now, wait, incident.serverWaitMs(now),
            failure.resource == RejectedMediaResource.SEGMENT && incident.session.continuity.continuousLive)
    }
    errorRetryJob?.cancel()
    cancelStableProgressReset()
    cancelStallWatchdog()
    cancelNextEpisodeAutoPlayOnFatalError()
    showRecoveryOverlay()
    _uiState.update { it.copy(canRetryPlaybackNotFound = false, isRenewingPlaybackSource = true) }
    recordLoadingDiagnosticEvent("network_recovery", "waiting",
        detail = "incident=${incident.id} attempt=${incident.attempts + 1L} delayMs=$wait " +
            "serverWaitMs=${incident.serverWaitMs(now)} resource=${failure.resource} status=${failure.status}",
        recoveryWaitMs = wait)
    val job = scope.launch(start = CoroutineStart.LAZY) {
        fun permitted(): Boolean {
            if (!isCurrent(incident) || !isActive) return false
            if (!token.valid() || incident.paused) {
                sourceRenewalJob = null
                return false
            }
            if (liveGuard != null) {
                val player = _exoPlayer ?: return false
                if (player.playbackState == Player.STATE_BUFFERING && player.playerError == null &&
                    (player.currentPosition - liveGuard.first >= 250 ||
                        player.totalBufferedDuration - liveGuard.second >= 250)) {
                    sourceRenewalJob = null
                    finishSpontaneousRefill()
                    currentLog()?.transport("LIVE REFILL")
                    maybeScheduleStallWatchdog()
                    return false
                }
            }
            if (guard != null) {
                val player = _exoPlayer ?: return false
                val update = vodSample() ?: return false
                if (player.playbackState != Player.STATE_BUFFERING || player.playerError != null ||
                    player.playbackSuppressionReason != 0 || pendingPreviewSeekPosition != null ||
                    !player.playWhenReady || update.changedFrom(guard)
                ) {
                    // No attempt is spent by this check. Never stop a player that is refilling.
                    cancelPlaybackSourceRenewal()
                    _uiState.update { it.copy(showLoadingOverlay = false,
                        isBuffering = player.playbackState == Player.STATE_BUFFERING) }
                    if (player.playbackState == Player.STATE_BUFFERING && player.playerError == null) {
                        offerVodChoice("REFILL")
                    }
                    return false
                }
            }
            val resumed = failure.stalledAtPosition != null && _exoPlayer?.let {
                it.playbackState == Player.STATE_READY && it.isPlaying
            } == true
            if (canContinueRecovery(true, resumed, false, false)) return true
            incidents.signal("SPONTANEOUS")
            cancelPlaybackSourceRenewal()
            _uiState.update { it.copy(showLoadingOverlay = false, isBuffering = false) }
            return false
        }
        delay(wait)
        if (!permitted()) return@launch
        val retained = failure.retainedVod
        fun withdraw() {
            cancelPlaybackSourceRenewal()
            _uiState.update { it.copy(showLoadingOverlay = false) }
            if (token.valid() && _exoPlayer?.playbackState == Player.STATE_BUFFERING) offerVodChoice("RESERVE_CHANGED")
        }
        if (retained != null) {
            val checkedAt = SystemClock.elapsedRealtime()
            val fresh = vodSample()?.let { retainedVodSample(it, checkedAt) }
            if (guard == null || incident.attempts != 0 || incident.resumePosition != retained.sample.media.position ||
                checkedAt - retained.at !in 0L..3_000L || fresh != retained.sample ||
                !validRetainedNetwork(retained.sample.network)) {
                withdraw()
                return@launch
            }
        }
        val localNetworkAllowed = failedUrl.startsWith("rtsp://", ignoreCase = true)
        val network = retained?.sample?.network ?: awaitPlaybackNetwork(context, localNetworkAllowed) { validatedPending ->
            if (permitted()) {
                val notice = context.getString(if (validatedPending) R.string.player_validating else R.string.player_offline)
                _uiState.update { it.copy(waitingForNetwork = true, loadingMessage = notice, showLoadingOverlay = true) }
            }
        }
        if (!permitted()) return@launch
        if (_uiState.value.waitingForNetwork) {
            _uiState.update { it.copy(waitingForNetwork = false, loadingMessage = null) }
        }
        fun networkChanged(): Boolean = !localNetworkAllowed && network != null &&
            network != currentPlaybackNetwork(context)
        fun deferStaleNetwork() {
            if (retained != null) {
                withdraw()
                return
            }
            sourceRenewalJob = null
            schedulePlaybackRecovery(incident)
        }
        while (permitted()) {
            val serverWait = incident.serverWaitMs(SystemClock.elapsedRealtime())
            if (serverWait == 0L) break
            if (retained != null) {
                withdraw()
                return@launch
            }
            delay(serverWait)
        }
        if (!permitted()) return@launch
        if (networkChanged()) {
            deferStaleNetwork()
            return@launch
        }
        // The UI may consume or replace a pending seek while this retry sleeps.
        // A superseding command owns its own destination, including a real zero.
        incident.pendingVodRebuild?.let { outstanding ->
            if (!outstanding.matches(this@schedulePlaybackRecovery, incident)) {
                incident.pendingVodRebuild = null
                if (incident.resumePosition == outstanding.target && _exoPlayer?.let { vodSeek.tracks(it) } != true) {
                    cancelPlaybackSourceRenewal()
                    return@launch
                }
            }
        }
        val stalledAt = failure.stalledAtPosition
        val attempt = incident.nextAttempt()
        val changedNetwork = network != null && incident.session.playbackNetwork?.let { it != network } == true
        val lookup = if (failure.renew && (failure.renewBeforeReopening || attempt > 1 || changedNetwork)) {
            renewPlaybackRecoverySource(incident, failedUrl)
        } else {
            null
        }
        if (!permitted()) return@launch
        if (lookup?.lookup?.retryAfterMs != null) {
            incident.deferForServer(SystemClock.elapsedRealtime(), lookup.lookup.retryAfterMs)
            sourceRenewalJob = null
            schedulePlaybackRecovery(incident)
            return@launch
        }
        // A lookup may have suspended on a former default network. Discard its
        // result, retaining both the lookup budget and any server deadline.
        if (networkChanged() || incident.serverWaitMs(SystemClock.elapsedRealtime()) > 0) {
            deferStaleNetwork()
            return@launch
        }
        val equivalent = lookup?.replacement?.takeIf {
            val url = it.getStreamUrl()?.toHttpUrlOrNull() ?: return@takeIf false
            incident.useReplacement(url.recoveryUrlKey())
        }
        val eligible = incident.livePlaylist && failure.status == 404 &&
            failure.resource?.canRenewSource == true && !failure.liveWindow && !incident.session.userLiveDelay &&
            !changedNetwork && network != null && incident.resumePosition == null && failure.retryAfterMs == null
        val candidate = if (eligible && lookup != null) {
            liveAlternative(lookup.lookup, currentCachedSourceIdentity(currentAddonName.orEmpty()), failedUrl, equivalent)
        } else null
        val fallback = incident.livePlan.select(SystemClock.elapsedRealtime(), network, equivalent, candidate,
            eligible, incident::useReplacement)
        val replacement = equivalent ?: fallback
        if (replacement == null && !failure.canReopen) {
            sourceRenewalJob = null
            if (lookup?.lookup?.retryable == true ||
                (lookup == null && incident.session.lookupWaitMs(SystemClock.elapsedRealtime()) > 0L)
            ) {
                schedulePlaybackRecovery(incident)
                return@launch
            }
            recordLoadingDiagnosticEvent("network_recovery", "terminal",
                detail = "incident=${incident.id} status=${failure.status}")
            endMediaRecovery(incident)
            return@launch
        }

        if (!permitted()) return@launch
        val existing = _exoPlayer
        // An unsuccessful refresh did not change the media item. Do not retire
        // a usable transport merely because the add-on returned no replacement.
        val retrySegment = replacement == null && existing != null && failure.canRetryLiveSegment(
            attempt, sameTransport = !changedNetwork && exoHttpAttempt?.transportCancelled == false,
            liveHls = incident.session.continuity.continuousLive &&
                existing.currentManifest is androidx.media3.exoplayer.hls.HlsManifest,
            resumeMs = incident.resumePosition,
        ) && existing.playbackState == Player.STATE_IDLE &&
            existing.playerError?.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        incident.preparing = true
        if (lookup != null && !retrySegment) {
            exoHttpAttempt?.cancelTransport()
            if (!isCurrent(incident) || !isActive || !token.valid()) return@launch
            _exoPlayer?.stop()
            if (!isCurrent(incident) || !isActive || !token.valid()) return@launch
        }
        if (failure.liveWindow) incident.session.liveWindow.reserveAfterWait()
        sourceRenewalJob = null
        // Re-read the same command after backoff. A bad sample can first appear
        // during the wait, even when the failure itself reported a plausible PTS.
        if (failure.status == 502 && failure.resource == RejectedMediaResource.ENTRY &&
            !incident.session.continuity.continuousLive && incident.resumePosition != null &&
            existing != null && !existing.isCurrentMediaItemLive) {
            val duration = existing.duration
            val target = vodSeek.rejectedRewindTarget(existing, existing.currentPosition)
            if (target != null && !isShortPlaceholderDuration(duration) && (duration <= 0L || target < duration)) {
                incident.resumePosition = target
            }
        }
        val resume = RenewalResume(incident.resumePosition, incident.paused)
        val decision = when {
            fallback != null -> "fallback"
            equivalent != null -> "renewed"
            else -> "reopen"
        }
        recordLoadingDiagnosticEvent("network_recovery", decision,
            detail = "incident=${incident.id} attempt=$attempt resource=${failure.resource} status=${failure.status}")
        fun logRecovery(action: String) {
            if (failure.status == 404) currentLog()?.recovery404(attempt, failure.resource, action)
            else if (failure.freshRepresentation) currentLog()?.transport("ETAG $action")
            else if (retained != null) currentLog()?.transport("STALL RESERVE $action")
            else if (stalledAt != null) currentLog()?.transport("STALL $action")
        }
        if (replacement != null) {
            logRecovery(if (fallback == null) "RENEW" else "FALLBACK")
            val autoSelected = autoSelectedSourceUrl == failedUrl
            linkCacheSourceUrl = null
            switchToSourceStream(replacement, renewalResume = resume)
            if (autoSelected) autoSelectedSourceUrl = currentStreamUrl
        } else {
            val player = _exoPlayer
            if (!failure.freshRepresentation && (attempt == 1 || retrySegment) && player != null && exoHttpAttempt?.transportCancelled != true &&
                liveWindowRecovery?.failed != true
            ) {
                logRecovery("PREPARE")
                // Keep the existing item and track overrides. Live uses its own window.
                if (stalledAt != null && lookup == null) {
                    player.stop()
                    if (!isCurrent(incident) || !isActive || !token.valid()) return@launch
                }
                if (resume.position == null && incident.session.continuity.continuousLive) {
                    incident.session.userLiveDelay = false
                    player.seekToDefaultPosition()
                } else if (resume.position != null && failure.status == 502 &&
                    failure.resource == RejectedMediaResource.ENTRY && !incident.session.continuity.continuousLive) {
                    restoreFailedRewind(player, resume.position)
                    if (!permitted()) return@launch
                }
                player.playWhenReady = !resume.paused
                if (!isCurrent(incident) || !isActive || !token.valid()) return@launch
                openExoRecoveryAttempt()
                player.prepare()
            } else {
                logRecovery("REBUILD")
                releasePlayer(flushPlaybackState = false, keepPlaybackRecovery = true)
                pendingResumeProgress = null
                _uiState.update { it.copy(pendingSeekPosition = resume.position) }
                incident.pendingVodRebuild = if (resume.position != null && failure.status == 502 &&
                    failure.resource == RejectedMediaResource.ENTRY && !incident.session.continuity.continuousLive)
                    PendingVodRebuild(this@schedulePlaybackRecovery, resume.position) else null
                reinitializeCurrentStream(startPaused = resume.paused, keepPlaybackRecovery = true)
            }
        }
        if (isCurrent(incident) && incident.preparing && sourceRenewalJob == null) {
            // The reopen creates a new attempt. A token from before prepare is stale here.
            val prepared = if (guard != null) RecoveryIntent(this@schedulePlaybackRecovery) else null
            val opening = if (prepared != null) vodSample() else null
            sourceRenewalJob = scope.launch {
                delay(30_000L)
                if (!isCurrent(incident) || !incident.preparing) return@launch
                sourceRenewalJob = null
                if (incident.paused || isInBackground) {
                    incident.preparing = false
                    return@launch
                }
                if (prepared != null && opening != null) {
                    val p = _exoPlayer
                    if (!prepared.valid() || p == null || p.playerError != null ||
                        !p.playWhenReady || p.playbackSuppressionReason != 0 ||
                        pendingPreviewSeekPosition != null || vodSample()?.changedFrom(opening) != false) {
                        incident.preparing = false
                        if (prepared.valid() && p != null && p.playbackState == Player.STATE_BUFFERING &&
                            p.playerError == null && p.playWhenReady && p.playbackSuppressionReason == 0 &&
                            pendingPreviewSeekPosition == null) {
                            cancelPlaybackSourceRenewal()
                            _uiState.update { it.copy(showLoadingOverlay = false) }
                            offerVodChoice("PREPARE_PROGRESS")
                        }
                        return@launch
                    }
                }
                if (retained != null) {
                    // Never turn one speculative re-prepare into an automatic retry chain.
                    cancelPlaybackSourceRenewal()
                    _uiState.update { it.copy(showLoadingOverlay = false) }
                    if (prepared?.valid() == true && _exoPlayer?.playbackState == Player.STATE_BUFFERING)
                        offerVodChoice("RESERVE_TIMEOUT")
                    return@launch
                }
                if (!failure.liveWindow || incident.session.liveWindow.canReopenAfterWait) {
                    val pending = incident.pendingVodRebuild
                    if (pending != null && !pending.matches(this@schedulePlaybackRecovery, incident)) {
                        cancelPlaybackSourceRenewal()
                        return@launch
                    }
                    releasePlayer(flushPlaybackState = false, keepPlaybackRecovery = true)
                    if (pending != null && !pending.afterTimeoutRelease(incident)) {
                        if (isCurrent(incident) && !incident.ready) cancelPlaybackSourceRenewal()
                        return@launch
                    }
                }
                schedulePlaybackRecovery(incident)
            }
        }
    }
    sourceRenewalJob = job
    job.start()
}

private suspend fun PlayerRuntimeController.renewPlaybackRecoverySource(
    incident: PlaybackRecoveryIncident,
    failedUrl: String,
): RenewedPlaybackSource? {
    val request = currentSourceStreamsRequest() ?: return null
    val addon = currentAddonName?.takeIf(String::isNotBlank) ?: return null
    val addonKey = currentAddonSourceKey?.takeIf(String::isNotBlank) ?: return null
    val lookup = RejectedAddonSource(profileId, request.type, request.videoId, request.season, request.episode,
        addon, addonKey, failedUrl)
    val stage = incident.session.lookup
    stage?.job?.join()
    val now = SystemClock.elapsedRealtime()
    val prepared = stage?.takeIf {
        it === incident.session.lookup && it.request == lookup && it.token.valid() &&
            incident.policy === it.policy && it.network == currentPlaybackNetwork(context) && it.usable(now)
    }?.reply
    cancelLiveLookup()
    if (prepared == null && !incident.reserveLookup(now)) return null
    if (prepared != null) currentLog()?.transport("HLS LOOKUP USED bufferMs=" + _exoPlayer?.totalBufferedDuration)
    val identity = currentCachedSourceIdentity(addon)
    val rejectedAt = System.currentTimeMillis()
    return try {
        val result = withTimeoutOrNull(12_000L) {
            streamCacheKey?.let { key ->
                try { streamLinkCacheDataStore.removeRejected(profileId, key, failedUrl, rejectedAt) }
                catch (_: IOException) { /* A persistence failure does not prevent network renewal. */ }
            }
            if (!isCurrent(incident)) return@withTimeoutOrNull null
            suspend fun resolve(candidate: Stream): Stream? {
                val result = directDebridResolver.resolveToPlayableStream(candidate, request.season, request.episode, forceRefresh = true)
                return (result as? DirectDebridPlayableResult.Success)?.stream
            }
            if (prepared == null) resolveEquivalentPlaybackSource(renewSelectedAddon(lookup), lookup, identity, ::resolve)
            else resolveEquivalentPlaybackSource(prepared, lookup, identity, ::resolve)
        }
        result ?: RenewedPlaybackSource(null, AddonSourceRenewal(retryable = true))
    } catch (e: CancellationException) {
        throw e
    } catch (_: javax.net.ssl.SSLException) {
        null
    } catch (_: IOException) {
        RenewedPlaybackSource(null, AddonSourceRenewal(retryable = true))
    }
}

internal fun PlayerRuntimeController.onPlaybackRecoveryReady() {
    val incident = playbackRecovery ?: return
    incident.pendingVodRebuild = null
    if (!incident.preparing) return
    incident.preparing = false
    incident.ready = true
    sourceRenewalJob?.cancel()
    sourceRenewalJob = null
    userPausedManually = incident.paused
}

private data class DefaultPlaybackNetwork(val network: Network?, val validated: Boolean)

private const val NETWORK_SAMPLE_INTERVAL_MS = 2_000L

// Android may report a transient connectivity service failure as a RuntimeException.
// Restrict this guard to framework reads, never callbacks or player operations.
private inline fun <T> connectivitySnapshot(read: () -> T): T? = try {
    read()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (denied: SecurityException) {
    throw denied
} catch (_: RuntimeException) {
    null
}

internal fun currentPlaybackNetwork(context: Context): Network? = try {
    connectivitySnapshot { context.getSystemService(ConnectivityManager::class.java)?.activeNetwork }
} catch (_: SecurityException) {
    null
}

internal suspend fun awaitPlaybackNetwork(
    context: Context,
    localNetworkAllowed: Boolean,
    onWait: (validating: Boolean) -> Unit = {},
): Network? {
    return try {
        val manager = connectivitySnapshot { context.getSystemService(ConnectivityManager::class.java) } ?: return null
        if (localNetworkAllowed) return connectivitySnapshot { manager.activeNetwork }

        fun sample() = connectivitySnapshot {
            val network = manager.activeNetwork
            val validated = network != null &&
                manager.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            DefaultPlaybackNetwork(network, validated)
        }
        suspend fun status(): DefaultPlaybackNetwork {
            sample()?.let { return it }
            // A failed read is not permission to spend an HTTP retry while offline.
            // Resample the whole route once, then retain the unavailable-service fallback.
            delay(NETWORK_SAMPLE_INTERVAL_MS)
            return checkNotNull(sample())
        }
        val initial = status()
        if (initial.validated) return initial.network

        // A callback only wakes the waiter. Some TVs miss a handoff notification,
        // or reject registration when Android's per-UID callback quota is full.
        // Recheck local system state only while this recovery is waiting. No HTTP,
        // DNS or source retries are needed to discover that connectivity returned.
        val wake = Channel<Unit>(Channel.CONFLATED)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { wake.trySend(Unit) }
            override fun onLost(network: Network) { wake.trySend(Unit) }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                wake.trySend(Unit)
            }
        }
        val registered = try {
            manager.registerDefaultNetworkCallback(callback)
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            // Includes the platform's hidden TooManyRequestsException.
            false
        }
        try {
            suspend fun awaitChange(previous: DefaultPlaybackNetwork): DefaultPlaybackNetwork {
                while (true) {
                    withTimeoutOrNull(NETWORK_SAMPLE_INTERVAL_MS) { wake.receive() }
                    val sampled = status()
                    if (sampled != previous) return sampled
                }
            }
            var current = status() // Close the race between the initial read and registration.
            var lastNotice: Boolean? = null
            while (!current.validated) {
                val pending = current.network != null
                if (pending != lastNotice) {
                    onWait(pending)
                    lastNotice = pending
                }
                if (!pending) {
                    current = awaitChange(current)
                    continue
                }
                // Keep the existing ten seconds for a local server on unvalidated
                // Wi-Fi. Duplicate notifications cannot extend this deadline.
                val change = withTimeoutOrNull(10_000L) { awaitChange(current) }
                if (change != null) {
                    current = change
                    continue
                }
                val latest = status()
                if (latest.network == current.network) return latest.network
                current = latest
            }
            current.network
        } finally {
            wake.close()
            if (registered) {
                try {
                    manager.unregisterNetworkCallback(callback)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: RuntimeException) {
                    // A callback already removed by the OS must not lose the verified result.
                }
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        // Connectivity state itself may be unavailable on this device.
        null
    }
}

internal fun PlayerRuntimeController.retryPlaybackNotFound() {
    // An explicit retry shares the same schedule, including server cooldowns.
    val incident = playbackRecovery ?: return
    if (isCurrent(incident) && !isInBackground && !incident.paused && sourceRenewalJob == null && !incident.preparing && !incident.ready &&
        _uiState.value.isRenewingPlaybackSource
    ) schedulePlaybackRecovery(incident)
}

internal fun PlayerRuntimeController.cancelPlaybackSourceRenewal() {
    cancelLiveLookup()
    sourceRenewalJob?.cancel()
    sourceRenewalJob = null
    playbackRecovery = null
    failedVod = null
    _uiState.update { it.copy(isRenewingPlaybackSource = false, waitingForNetwork = false,
        playbackWait = it.playbackWait.takeUnless { wait -> wait == PlaybackWait.FAILED },
        loadingMessage = if (it.waitingForNetwork) null else it.loadingMessage) }
}
