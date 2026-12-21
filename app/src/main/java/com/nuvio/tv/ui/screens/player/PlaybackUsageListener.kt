package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.nuvio.tv.data.local.UsageVisit
import com.nuvio.tv.data.local.UsageReason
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

    fun incompleteSubtitle() = visit.gap(UsageReason.SUBTITLE)

    fun subtitle(host: String, bytes: Int) {
        try {
            if (!visit.collecting) return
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
        if (transfers[source] != true) visit.gap(UsageReason.LOCAL)
        else if (runCatching { source.responseHeaders.entries.any {
            it.key.equals("Content-Length", true) && it.value.singleOrNull() == "0"
        } }.getOrDefault(false)) visit.observedEmpty()
    }

    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (!visit.collecting) return
        if (synchronized(this) { transfers[source] == true }) {
            try { visit.receive(bytesTransferred, System.currentTimeMillis()) }
            catch (_: Exception) { visit.gap() }
        }
    }

    @Synchronized override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        transfers.remove(source)
    }
}

internal fun PlayerRuntimeController.prepareUsageVisit() {
    val key = Triple(currentVideoId, currentSeason, currentEpisode)
    if (key == usageVideo) return
    if (usageVideo != null) {
        endUsage()
        attemptDiagnostics.nextVisit()
    }
    usageVideo = key
}

internal fun PlayerRuntimeController.usageAttempt(url: String, media3: Boolean): TransferListener? {
    prepareUsageVisit()
    incidents.opening(media3)
    val owner = playerSettingsDataStore.captureLiveScope(profileId)
    if (owner != usageScope) return null
    val name = buildString {
        val safeName = listOf(safeChannelTitle,contentName,title)
            .map { com.nuvio.tv.data.local.usageLabel(it) }
            .firstOrNull { it.isNotBlank() && it != "—" && it != "-" }
        append(safeName.orEmpty())
        currentSeason?.let { append(" · S$it") }
        currentEpisode?.let { append(" E$it") }
        currentEpisodeTitle?.let { append(" · $it") }
    }
    usageOutput.reset()
    val store = playerSettingsDataStore
    val visit = usageVisit ?: usageMeter.begin(owner.usageKey(), name, currentEpisode != null) {
        store.currentUsageOwner(owner)
    }?.also { usageVisit = it } ?: return null
    attemptDiagnostics.current(playbackHttpConsent.generation)?.bindVisit(visit.id)
    val route = if (com.nuvio.tv.BuildConfig.DEBUG) usageMeter.fixtureHost ?: ::remoteMedia else ::remoteMedia
    val eligible = media3 && url.toHttpUrlOrNull()?.host?.let(route) == true
    currentLog()
    visit.attempt(currentAddonName, eligible, if (media3) UsageReason.LOCAL else UsageReason.ENGINE)
    return if (media3) PlaybackUsageListener(visit, route) else null
}

// READY can be synthesized for tunneled playback. Only real output callbacks count.
internal class UsageOutput {
    var frame = false
    var audio = false
    fun reset() { frame = false; audio = false }
    fun advancing(playing: Boolean, audioOnly: Boolean, tunnel: Boolean) =
        playing && (frame || (audio && (audioOnly || tunnel)))
}

internal fun PlayerRuntimeController.usagePlaying(playing: Boolean, live: Boolean) {
    val visit = usageVisit ?: return
    val exo = _exoPlayer
    val advancing = if (exo == null) playing && hasRenderedFirstFrame
        else usageOutput.advancing(playing, exo.videoFormat == null, tunneledFirstFrameAssumed)
    if (visit.playing(advancing, live, SystemClock.elapsedRealtime())) usageMeter.checkpoint(visit)
}

internal fun PlayerRuntimeController.endUsage() {
    sessionLog?.finish()
    sessionLog = null
    incidents.close("EXIT")
    usageVisit?.let { usageMeter.checkpoint(it, finish = true) }
    usageVisit = null
}
