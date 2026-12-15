package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.nuvio.tv.data.local.UsageVisit
import com.nuvio.tv.data.local.usageKey
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.IdentityHashMap

internal fun remoteMedia(host: String): Boolean {
    val name = host.lowercase().trim('[', ']', '.')
    if (':' in name) return name !in setOf("::", "::1") &&
        name.take(2) !in setOf("fc","fd","ff") && name.take(3) !in setOf("fe8","fe9","fea","feb")
    val octets = name.split('.').mapNotNull { it.toIntOrNull() }
    if (octets.size != 4) return '.' in name && !name.endsWith(".localhost") &&
        !name.endsWith(".local") && !name.endsWith(".lan") && name.any { it.isLetter() }
    val (a, b) = octets
    return a !in setOf(0,10,127) && a < 224 && !(a == 192 && b == 168) &&
        !(a == 172 && b in 16..31) && !(a == 169 && b == 254) && !(a == 100 && b in 64..127)
}

/** Each child HTTP source signals its own reads. Neither the cache nor the parent is observed. */
internal class PlaybackUsageListener(
    private val visit: UsageVisit,
    private val eligible: (String) -> Boolean = ::remoteMedia,
) : TransferListener {
    private val transfers = IdentityHashMap<DataSource, Boolean>()

    fun subtitle(host: String, bytes: Int) {
        try {
            if (eligible(host)) visit.receive(bytes, System.currentTimeMillis()) else visit.gap()
        } catch (_: Exception) {
            visit.gap()
        }
    }

    @Synchronized override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        transfers.remove(source)
    }

    @Synchronized override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        transfers[source] = isNetwork && runCatching {
            val uri = source.uri ?: dataSpec.uri
            uri.scheme in setOf("http", "https") && eligible(uri.host.orEmpty())
        }.getOrDefault(false)
        if (transfers[source] != true) visit.gap()
    }

    @Synchronized override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (transfers[source] == true) {
            try { visit.receive(bytesTransferred, System.currentTimeMillis()) }
            catch (_: Exception) { visit.gap() }
        }
    }

    @Synchronized override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        transfers.remove(source)
    }
}

internal fun PlayerRuntimeController.usageAttempt(url: String, media3: Boolean): TransferListener? {
    val key = Triple(currentVideoId, currentSeason, currentEpisode)
    if (key != usageVideo) endUsage()
    usageVideo = key
    val owner = playerSettingsDataStore.captureLiveScope(profileId)
    if (owner != usageScope) return null
    val name = buildString {
        append(contentName?.takeIf { it.isNotBlank() } ?: title)
        currentSeason?.let { append(" · S$it") }
        currentEpisode?.let { append(" E$it") }
        currentEpisodeTitle?.let { append(" · $it") }
    }
    val visit = usageVisit ?: usageMeter.begin(owner.usageKey(), name)?.also { usageVisit = it } ?: return null
    val route = if (com.nuvio.tv.BuildConfig.DEBUG) usageMeter.fixtureHost ?: ::remoteMedia else ::remoteMedia
    val eligible = media3 && url.toHttpUrlOrNull()?.host?.let(route) == true
    visit.attempt(currentAddonName, eligible)
    return if (media3) PlaybackUsageListener(visit, route) else null
}

internal fun PlayerRuntimeController.usagePlaying(playing: Boolean, live: Boolean) {
    val visit = usageVisit ?: return
    // A READY transition may precede video output. For audio-only media, require actual progress.
    val advancing = playing && (hasRenderedFirstFrame ||
        _exoPlayer?.let { it.videoFormat == null && it.audioFormat != null && it.currentPosition > 0 } == true)
    if (visit.playing(advancing, live, SystemClock.elapsedRealtime())) usageMeter.checkpoint(visit)
}

internal fun PlayerRuntimeController.endUsage() {
    usageVisit?.let { usageMeter.checkpoint(it, finish = true) }
    usageVisit = null
}
