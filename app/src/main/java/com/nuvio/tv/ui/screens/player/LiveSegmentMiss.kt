package com.nuvio.tv.ui.screens.player

import androidx.media3.exoplayer.hls.HlsManifest
import java.security.MessageDigest

/**
 * An incident-local fingerprint, never a retained URL. Only compare the same object
 * on the same rendition after a real playlist advance. The new default must land
 * inside the failing object, with uninterrupted successors already published.
 */
internal class LiveSegmentMiss private constructor(
    private val fingerprint: ByteArray,
    private val sequence: Long,
    private val first: Long,
    private val targetMs: Long,
    private val atDefault: Boolean,
) {
    private fun same(other: LiveSegmentMiss) = fingerprint.contentEquals(other.fingerprint) &&
        sequence == other.sequence && targetMs == other.targetMs

    fun redistributionAfter(previous: LiveSegmentMiss?): Long =
        if (previous != null && same(previous) && first > previous.first && atDefault)
            targetMs - 5_000L else 0L

    fun repeated(other: LiveSegmentMiss?) = other != null && same(other) && first == other.first && atDefault

    companion object {
        fun capture(manifest: HlsManifest, uri: String, defaultMs: Long): LiveSegmentMiss? {
            val p = manifest.mediaPlaylist
            if (p.hasEndTag || p.hasProgramDateTime && p.startTimeUs < 0 ||
                p.targetDurationUs !in 5_001_000L..15_000_000L || p.segments.size !in 4..256 ||
                defaultMs !in 0 until p.durationUs / 1000 || p.segments.any {
                    it.hasGapTag || it.relativeDiscontinuitySequence != 0 || it.durationUs <= 0
                }) return null
            val id = manifest.repairSegment(uri) ?: return null
            val index = (id.sequence - p.mediaSequence).toInt()
            val point = p.segments.indexOfLast { it.relativeStartTimeUs <= defaultMs * 1000 }
            if (index < point || id.durationUs !in p.targetDurationUs - 500_000..p.targetDurationUs + 500_000) return null
            val key = listOf(id.playlist, id.resource, id.discontinuity, id.durationUs)
                .joinToString("\u0000").encodeToByteArray()
            return LiveSegmentMiss(MessageDigest.getInstance("SHA-256").digest(key), id.sequence, p.mediaSequence,
                p.targetDurationUs / 1000, index == point && index + 2 <= p.segments.lastIndex)
        }
    }
}
