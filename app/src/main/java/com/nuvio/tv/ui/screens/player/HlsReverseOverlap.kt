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
    private val now: () -> Long = { android.os.SystemClock.elapsedRealtime() },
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

    // A preflight may narrow an immutable publication or its revalidated sliding window.
    // The actual player must still load the entire group in order and verify its SHA-256.
    private var suggestion: HlsSceneAudit.Evidence? = null
    private var deadline = 0L
    // Immutable Media3 snapshots, accessed only on the playback thread.
    private var checkedWindow: HlsMediaPlaylist? = null
    @Volatile var admission = "NONE"
        private set
    @Volatile var admittedMs: Long? = null
        private set
    @Volatile private var cancelled = false
    @Volatile var rebased = false
        private set
    val claimed get() = admission != "NONE" && admission != "STALE" && admission != "EXPIRED_BEFORE_OPEN"
    fun cancel() { cancelled = true }

    // Only a manual switch with an immutable, unique preflight may override
    // the first read. Never initiate a transfer on a later refresh.
    fun firstReadUs(p: HlsMediaPlaylist): Long? {
        if (suggestion == null || manualStart == null || cancelled || admission != "NONE") return null
        val group = plan(p)
        if (group == null) {
            cancelled = true
            admission = if (expired()) "EXPIRED_BEFORE_OPEN" else "STALE"
            return null
        }
        checkedWindow = p
        admission = "READING"
        return group.startUs
    }

    // With no probe, the default may already fall in the first segment
    // of a unique group. Keep the exact default for the first request. Hold
    // samples until the normal reader verifies all bytes, or times out.
    private var naturalStartUs = 0L
    @Volatile private var naturalGroup: List<RepairSegment>? = null
    @Volatile private var idleUntil = 0L
    val natural get() = naturalGroup != null

    fun naturalReadUs(p: HlsMediaPlaylist, defaultUs: Long): Long? {
        if (manualStart == null || suggestion != null || cancelled || admission != "NONE" ||
            programStartUs == null || !p.hasProgramDateTime || !HlsSceneAudit.eligible(p) ||
            offsetUs !in 0 until source.id.durationUs) return null
        val group = plan(p) ?: return null
        val targetUs = group.startUs + offsetUs
        if (defaultUs !in group.startUs until (group.startUs + group.ids.first().durationUs) ||
            defaultUs > targetUs || !HlsLiveOverlap.safeTail(p, targetUs)) return null
        val start = now()
        deadline = start + 2200L
        idleUntil = start + 850L
        naturalStartUs = group.startUs
        naturalGroup = group.ids
        checkedWindow = p
        admission = "READING"
        return defaultUs
    }

    private fun expired(at: Long = now()) = at >= deadline || (natural && at >= idleUntil)

    // Each refresh must preserve the same first byte in period time. Never accept a
    // temporarily lost group merely because it reappears in a later publication.
    fun retains(p: HlsMediaPlaylist, shiftUs: Long): Boolean {
        if (admission != "READING" || cancelled || expired() || shiftUs < 0L) return false
        val old = checkedWindow ?: return false
        val previous = plan(old) ?: return false
        val next = plan(p) ?: return false
        if (previous.ids != next.ids || previous.startUs - next.startUs != shiftUs) return false
        checkedWindow = p
        return true
    }

    /** Playback thread, before either renderer has received a sample. */
    fun resolveUs(p: HlsMediaPlaylist?, fallbackUs: Long): Long? {
        if (admission != "READING") return null
        val reason = when {
            cancelled -> "CANCELLED"
            expired() -> "EXPIRED"
            p == null || (p !== checkedWindow && plan(p) == null) -> "CHANGED"
            status in TERMINAL && status != "MATCH" -> status
            status != "MATCH" -> {
                checkedWindow = p
                return null
            }
            else -> {
                val target = destination(p)
                if (target != null && !expired() && !cancelled) {
                    admittedMs = target
                    admission = "CONFIRMED"
                    return target * 1000
                }
                "REJECTED"
            }
        }
        cancelled = true
        admission = reason
        return fallbackUs
    }

    fun interrupt() {
        cancelled = true
        if (admission == "READING") admission = "INTERRUPTED"
    }
    fun suggest(proof: HlsSceneAudit.Evidence, until: Long): Boolean {
        if (cancelled || admission != "NONE" || suggestion != null) return false
        if (proof.source.same(HlsSceneAudit.Origin(source,offsetUs,programStartUs))) {
            suggestion = proof
            deadline = until
            return true
        }
        return false
    }

    private fun plan(p: HlsMediaPlaylist): Plan? {
        if (!HlsLiveOverlap.continuous(p) || p.discontinuitySequence != source.id.discontinuity ||
            p.partTargetDurationUs != C.TIME_UNSET || p.protectionSchemes != null ||
            p.segments.any { it.initializationSegment != null || it.byteRangeLength != -1L ||
                it.fullSegmentEncryptionKeyUri != null || it.drmInitData != null }) return null
        val ids = p.segments.indices.map { HlsLiveOverlap.identity(p, it) }
        if (ids.map { it.resource }.toSet().size != ids.size) return null
        suggestion?.let { evidence ->
            if (expired() || cancelled) return null
            val range = evidence.revalidate(p,HlsSceneAudit.Origin(source,offsetUs,programStartUs)) ?: return null
            val start = p.segments[range.first].relativeStartTimeUs
            if (!HlsLiveOverlap.safeTail(p,start+offsetUs)) return null
            if (range != evidence.group) rebased = true
            return Plan(ids.slice(range),start)
        }
        val initial = naturalGroup
        if (initial != null && (!p.hasProgramDateTime || !HlsSceneAudit.eligible(p))) return null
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
        if (initial != null) {
            if (result == null || result.ids != initial ||
                !HlsLiveOverlap.safeTail(p, result.startUs + offsetUs)) return null
            if (result.startUs != naturalStartUs) rebased = true
        }
        return result
    }

    // The rolling digest cannot be resumed once an incomplete body closes.
    // Let the playback thread release held samples on its next decision.
    @Synchronized fun incomplete() {
        if (!busy || status != "PARTIAL") return
        busy = false
        status = "INTERRUPTED"
        watch?.finished = true
    }

    // Called on the loader thread. Each transfer must finish before its successor.
    @Synchronized fun begin(p: HlsMediaPlaylist, id: RepairSegment, length: Long,
                            active: () -> Boolean, notify: () -> Unit): Transfer? {
        if (cancelled || id.durationUs >= source.id.durationUs || status in TERMINAL) return null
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
        if (length > remaining || group.ids != plan(p)?.ids) {
            status = "CHANGED"
            watch?.finished = true
            return null
        }
        if (next == 0 && !claimed) watch = manualStart?.watch()
        status = "PARTIAL"
        busy = true
        return Transfer(digest, watch) {
            synchronized(this) {
                if (cancelled || !active() || !busy || status != "PARTIAL") return@synchronized
                // Only a complete body can renew the idle limit. An expired
                // decision cannot be resurrected by a late callback.
                if (natural) {
                    val at = now()
                    if (expired(at)) return@synchronized
                    idleUntil = at + 850L
                }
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
        if (natural && (cancelled || expired())) return null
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
