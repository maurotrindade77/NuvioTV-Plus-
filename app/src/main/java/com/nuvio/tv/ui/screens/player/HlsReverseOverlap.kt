package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import java.security.MessageDigest

/**
 * One completed clear TS block in the old stream, now split across 2..8 new
 * segments. Only observe the normal loader. A time match alone never authorizes
 * a seek. Reject competing partitions, including ones not yet downloaded.
 */
internal class HlsReverseOverlap(
    private val source: HlsLiveOverlap.Part,
    private val offsetUs: Long,
    private val programStartUs: Long?,
) {
    private data class Plan(val ids: List<RepairSegment>, val startUs: Long)
    private var reading: Plan? = null
    private var next = 0
    private var remaining = source.length
    private val digest by lazy { MessageDigest.getInstance("SHA-256") }
    @Volatile var manualStart: HlsProofStart? = null
    private var watch: HlsProofStart.Transfer? = null
    private var busy = false
    @Volatile private var verified: Plan? = null
    @Volatile var status = "NONE"
        private set

    // A preflight can narrow the search only on an unchanged, immutable publication.
    // The actual player must still load the entire group in order and verify its SHA-256.
    private var suggestion: HlsSceneAudit.Evidence? = null
    private var deadline = 0L
    fun suggest(proof: HlsSceneAudit.Evidence, until: Long) {
        if (proof.source.same(HlsSceneAudit.Origin(source,offsetUs,programStartUs))) {
            suggestion = proof
            deadline = until
        }
    }

    private fun plan(p: HlsMediaPlaylist): Plan? {
        if (!HlsLiveOverlap.continuous(p) || p.discontinuitySequence != source.id.discontinuity ||
            p.partTargetDurationUs != C.TIME_UNSET || p.protectionSchemes != null ||
            p.segments.any { it.initializationSegment != null || it.byteRangeLength != -1L ||
                it.fullSegmentEncryptionKeyUri != null || it.drmInitData != null }) return null
        val ids = p.segments.indices.map { HlsLiveOverlap.identity(p, it) }
        if (ids.map { it.resource }.toSet().size != ids.size) return null
        suggestion?.let { evidence ->
            if (android.os.SystemClock.elapsedRealtime() >= deadline ||
                !evidence.current(p,HlsSceneAudit.Origin(source,offsetUs,programStartUs)) ||
                !evidence.safe(p,offsetUs)) return null
            return Plan(ids.slice(evidence.group),p.segments[evidence.group.first].relativeStartTimeUs)
        }
        var result: Plan? = null
        for (i in ids.indices) {
            val start = p.segments[i].relativeStartTimeUs
            if (programStartUs != null && p.hasProgramDateTime &&
                kotlin.math.abs(programStartUs - (p.startTimeUs + start)) > 1000L) continue
            var duration = 0L
            for (j in i..ids.lastIndex) {
                duration += ids[j].durationUs
                if (duration < source.id.durationUs) continue
                if (duration == source.id.durationUs) {
                    if (result != null || j-i !in 1..7) return null
                    result = Plan(ids.subList(i,j+1).toList(),start)
                }
                break
            }
        }
        return result
    }

    // Called on the loader thread. Each transfer must finish before its successor.
    @Synchronized fun begin(p: HlsMediaPlaylist, id: RepairSegment, length: Long,
                            active: () -> Boolean, notify: () -> Unit): Transfer? {
        if (id.durationUs >= source.id.durationUs || status in TERMINAL) return null
        if (reading == null) {
            val candidate = plan(p)
            if (candidate == null) {
                status = "NO_UNIQUE_GROUP"
                return null
            }
            if (!HlsLiveOverlap.safeTail(p, candidate.startUs + offsetUs)) {
                status = "SHORT_TAIL"
                return null
            }
            reading = candidate
            status = "NOT_LOADED"
        }
        val group = reading ?: return null
        if (busy || group.ids.getOrNull(next) != id) {
            if (busy || next != 0) {
                status = "INTERRUPTED"
                watch?.finished = true
            }
            return null
        }
        if (length > remaining || group != plan(p)) {
            status = "CHANGED"
            watch?.finished = true
            return null
        }
        if (next == 0) watch = manualStart?.watch()
        status = "PARTIAL"
        busy = true
        return Transfer(digest, watch) {
            synchronized(this) {
                if (!active() || !busy || status != "PARTIAL") return@synchronized
                busy = false
                remaining -= length
                next++
                if (next == group.ids.size) {
                    if (remaining == 0L && digest.digest().contentEquals(source.hash)) {
                        verified = group
                        status = "MATCH"
                        notify()
                    } else {
                        status = "MISMATCH"
                        watch?.finished = true
                    }
                }
            }
        }
    }

    class Transfer(private val digest: MessageDigest, val watch: HlsProofStart.Transfer?,
                   val complete: () -> Unit) {
        fun update(data: ByteArray, offset: Int, count: Int) = digest.update(data, offset, count)
    }

    fun destination(p: HlsMediaPlaylist): Long? {
        val group = verified ?: return null
        val applied = plan(p) ?: return null
        if (applied.ids != group.ids) return null
        val target = applied.startUs + offsetUs
        return (target / 1000).takeIf { HlsLiveOverlap.safeTail(p, target) }
    }

    private companion object {
        val TERMINAL = setOf("MATCH", "MISMATCH", "INTERRUPTED", "CHANGED", "SHORT_TAIL", "NO_UNIQUE_GROUP")
    }
}
