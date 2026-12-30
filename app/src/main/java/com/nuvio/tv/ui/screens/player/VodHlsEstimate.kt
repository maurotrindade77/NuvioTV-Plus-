package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.hls.HlsManifest

/** Per player. Updates on the application looper, reads on the playback thread. */
internal class VodHlsEstimate(private val hls: Boolean) {
    @Volatile private var ceiling = 0L
    private var count = 0
    private var totalMs = 0L
    private var totalBytes = 0L
    private var lastSampleMs = -1L
    private var previousReserve = -1L
    private var upVotes = 0
    private var floorForIncrease = Long.MAX_VALUE
    private var reports = 0

    fun effective(raw: Long): Long {
        if (!hls) return raw
        val cap = ceiling
        return if (cap == 0L) maxOf(raw, 25_000_000L)
        else if (raw > 0L) minOf(cap, raw) else cap
    }

    fun reset() {
        ceiling = 0
        count = 0
        totalMs = 0
        totalBytes = 0
        lastSampleMs = -1L
        previousReserve = -1L
        resetIncrease()
    }

    private fun resetIncrease() {
        upVotes = 0
        floorForIncrease = Long.MAX_VALUE
    }

    fun eligible(p: Player, declaredLive: Boolean): Boolean {
        if (!hls || declaredLive || p.isPlayingAd || p.isCurrentMediaItemLive ||
            p.isCurrentMediaItemDynamic || p.duration <= 0 ||
            (p.currentManifest as? HlsManifest)?.mediaPlaylist?.hasEndTag != true) return false
        val pref = p.trackSelectionParameters
        if (pref.forceHighestSupportedBitrate || pref.forceLowestBitrate ||
            pref.overrides.keys.any { it.type == C.TRACK_TYPE_VIDEO }) return false
        return p.currentTracks.groups.any { group ->
            group.type == C.TRACK_TYPE_VIDEO && group.isSelected && group.isAdaptiveSupported &&
                (0 until group.length).count { group.isTrackSupported(it) } >= 2
        }
    }

    // Use Media3's estimate only after two substantial measurements. Requiring both
    // time and volume prevents tiny playlists, keys and subtitle fetches from voting.
    fun sample(now: Long, elapsed: Int, bytes: Long, estimate: Long, reserve: Long): String? {
        if (!hls || elapsed <= 0 || bytes < 64 * 1024 || estimate <= 0 || reserve < 0) return null
        if (lastSampleMs >= 0 && (now - lastSampleMs !in 0..60_000)) reset()
        // After a downshift a complete low-rate segment may take only a few ms.
        // Accept it for recovery only, still requiring three healthy observations.
        if (elapsed < 80 && (ceiling == 0L || estimate <= ceiling)) return null
        lastSampleMs = now
        count++
        totalMs += elapsed
        totalBytes += bytes
        val falling = previousReserve >= 0 && reserve + 500 < previousReserve
        previousReserve = reserve
        if (count < 2 || totalMs < 500 || totalBytes < 512 * 1024) return null
        val previous = ceiling
        when {
            previous == 0L -> {
                if (estimate >= 25_000_000L || (!falling && reserve > 12_000L)) return null
                ceiling = estimate
            }
            estimate <= previous -> {
                ceiling = estimate
                resetIncrease()
            }
            else -> {
                // Let a better connection recover even on clips with a short tail.
                if (falling || reserve < 8_000L) {
                    resetIncrease()
                    return null
                }
                floorForIncrease = minOf(floorForIncrease, estimate)
                if (++upVotes < 3) return null
                ceiling = floorForIncrease
                resetIncrease()
            }
        }
        if (reports >= 8 || previous > 0 && kotlin.math.abs(ceiling - previous) < previous / 4) return null
        reports++
        return "VOD HLS measuredKbps=${estimate / 1000} allowedKbps=${ceiling / 1000} aheadMs=$reserve"
    }
}
