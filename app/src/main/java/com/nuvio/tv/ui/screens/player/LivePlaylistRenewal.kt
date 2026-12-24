package com.nuvio.tv.ui.screens.player

import android.net.Network
import android.os.SystemClock
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.hls.HlsManifest
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.repository.AddonSourceRenewal
import com.nuvio.tv.domain.repository.RejectedAddonSource
import java.io.IOException
import java.lang.ref.WeakReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Delay the single lookup until the end of the reserve. A successful playlist
 * reload, channel switch or exit in the meantime costs no add-on request. */
internal fun liveLookupDelay(aheadMs: Long): Long? =
    (aheadMs - 9_000L).coerceAtLeast(2_000L).takeIf { aheadMs >= 5_000L }

internal fun AddonSourceRenewal.isFreshLiveReply() =
    networkResponse == true && httpStatus in 200..299 && retryAfterMs == null && !retryable

/** Only direct, distinguishable sources in this installation's reply for this item.
 * Never send the old source's credentials to an alternative. */
internal fun liveAlternative(
    lookup: AddonSourceRenewal, original: CachedSourceIdentity, failedUrl: String, equivalent: Stream?,
): Stream? {
    if (!lookup.isFreshLiveReply() || original.addonKey.isNullOrBlank() ||
        !original.infoHash.isNullOrBlank()) return null
    val failed = failedUrl.toHttpUrlOrNull() ?: return null
    val renewed = equivalent?.getStreamUrl()?.toHttpUrlOrNull()?.recoveryUrlKey()
    return lookup.streams.firstOrNull { other ->
        if (other.addonSourceKey != original.addonKey || other === equivalent ||
            other.externalUrl != null || other.serverTarget != null || other.clientResolve != null ||
            other.debridResolved || other.infoHash != null || other.nzbUrl != null ||
            other.youTubeIdToResolve() != null || other.pluginSourceName != null) return@firstOrNull false
        val url = other.url?.toHttpUrlOrNull() ?: return@firstOrNull false
        if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            PlayerMediaSourceFactory.isLoopbackUrl(url.toString()) ||
            url.recoveryUrlKey() == failed.recoveryUrlKey() || url.recoveryUrlKey() == renewed) return@firstOrNull false
        val differentName = !original.streamName.isNullOrBlank() && !other.name.isNullOrBlank() &&
            original.streamName != original.addonName && other.name != original.addonName &&
            !original.streamName.trim().equals(other.name.trim(), true)
        val differentDescription = !original.description.isNullOrBlank() && !other.description.isNullOrBlank() &&
            !original.description.trim().equals(other.description.trim(), true)
        (differentName || differentDescription) &&
            findCachedSourceRefreshCandidate(listOf(other), failedUrl, original) == null
    }
}

internal class LiveRecoveryPlan {
    private var alternate: Stream? = null
    private var storedAt = 0L
    private var origin: Network? = null
    private var triedOriginal = false
    private var switched = false

    fun clearCandidate() { alternate = null; origin = null }

    fun select(
        now: Long, network: Network?, equivalent: Stream?, candidate: Stream?,
        eligible: Boolean, accept: (String) -> Boolean,
    ): Stream? {
        if (!eligible || switched) {
            clearCandidate()
            return null
        }
        if (candidate != null) {
            alternate = candidate
            storedAt = now
            origin = network
        }
        // The first failure always results in an equivalent renewal or a reopen.
        val maySwitch = triedOriginal && equivalent == null
        triedOriginal = true
        if (!maySwitch) return null
        val fallback = alternate ?: return null
        val valid = origin == network && now - storedAt in 0L..30_000L
        clearCandidate()
        val key = fallback.url?.toHttpUrlOrNull()?.recoveryUrlKey() ?: return null
        if (!valid || !accept(key)) return null
        switched = true
        return fallback
    }
}

/** Volatile, tied to the exact load failure. Never start a second player, prepare,
 * seek, stop, or persist a new selection while the original is still playing. */
internal class LivePlaylistLookup(
    error: InvalidResponseCodeException, val playlist: HlsManifest, val policy: PlaybackHttpPolicy,
    val network: Network, val token: RecoveryIntent, val request: RejectedAddonSource,
) {
    val fault = WeakReference(error)
    var job: Job? = null
    var expiry: Job? = null
    fun cancel() {
        job?.cancel()
        expiry?.cancel()
    }
    var reply: AddonSourceRenewal? = null
    var receivedAt = 0L
    fun usable(now: Long) = reply?.isFreshLiveReply() == true && now - receivedAt in 0L..15_000L
}

internal fun PlayerRuntimeController.cancelLiveLookup() {
    playbackRecoverySession.lookup?.cancel()
    playbackRecoverySession.lookup = null
}

internal fun PlayerRuntimeController.onAppliedLivePlaylist(manifest: HlsManifest) {
    val old = playbackRecoverySession.lookup?.playlist?.mediaPlaylist ?: return
    val current = manifest.mediaPlaylist
    if (current.baseUri != old.baseUri || current.mediaSequence != old.mediaSequence ||
        current.segments.size != old.segments.size || current.trailingParts.size != old.trailingParts.size ||
        current.hasEndTag) cancelLiveLookup()
}

internal fun PlayerRuntimeController.onLivePlaylistRejected(
    error: InvalidResponseCodeException, finalUri: String, aheadMs: Long,
) {
    val session = playbackRecoverySession
    if (error.responseCode != 404 || !session.continuity.continuousLive || playbackRecovery != null ||
        session.userLiveDelay || session.lookup != null || !hasRenderedFirstFrame ||
        error.headerFields.keys.any { it.equals("Retry-After", true) }) return
    val waitMs = liveLookupDelay(aheadMs) ?: return
    val player = _exoPlayer ?: return
    val manifest = player.currentManifest as? HlsManifest ?: return
    val uri = error.dataSpec.uri.toString()
    if (uri != currentStreamUrl && uri != manifest.mediaPlaylist.baseUri &&
        finalUri != manifest.mediaPlaylist.baseUri) return
    val network = currentPlaybackNetwork(context) ?: return
    val policy = deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy ?: return
    val request = rejectedLiveRequest() ?: return
    val stage = LivePlaylistLookup(error, manifest, policy, network, RecoveryIntent(this), request)
    fun valid() = stage.token.valid() && playbackRecovery == null && player.isPlaying &&
        !session.userLiveDelay && currentPlaybackNetwork(context) == network &&
        deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy === policy
    if (!valid()) return
    session.lookup = stage
    stage.job = scope.launch {
        try {
            delay(waitMs)
            if (!valid() || player.totalBufferedDuration < 1_000L ||
                !session.reserveLookup(SystemClock.elapsedRealtime())) return@launch
            currentLog()?.transport("HLS LOOKUP bufferMs=" + player.totalBufferedDuration)
            val result = withTimeoutOrNull(12_000L) { streamRepository.renewRejectedSource(request) } ?: return@launch
            val now = SystemClock.elapsedRealtime()
            if (session.lookup !== stage) return@launch
            session.deferForServer(now, result.retryAfterMs)
            if (!stage.token.valid() || !result.isFreshLiveReply()) return@launch
            stage.reply = result
            stage.receivedAt = now
            stage.expiry = this@onLivePlaylistRejected.scope.launch {
                delay(15_001L)
                if (session.lookup === stage) session.lookup = null
            }
            currentLog()?.transport("HLS LOOKUP READY bufferMs=" + player.totalBufferedDuration)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            // Recovery still owns the original item and the existing retry schedule.
        } finally {
            if (stage.reply == null && session.lookup === stage) session.lookup = null
        }
    }
}

internal fun PlayerRuntimeController.rejectedLiveRequest(): RejectedAddonSource? {
    val item = currentSourceStreamsRequest() ?: return null
    val addon = currentAddonName?.takeIf(String::isNotBlank) ?: return null
    val key = currentAddonSourceKey?.takeIf(String::isNotBlank) ?: return null
    return RejectedAddonSource(profileId, item.type, item.videoId, item.season, item.episode, addon, key, currentStreamUrl)
}
