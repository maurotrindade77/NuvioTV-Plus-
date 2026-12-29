package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import java.security.MessageDigest
import java.util.zip.CRC32

/** No media survives a check. A point is relative to one exact publication, never to a URL alone. */
internal object HlsSceneAudit {
    enum class Status {
        CHECKING, UNAVAILABLE, VARIANT, CHANGED, NO_CLOCK, NO_GROUP, CONFLICT, INCOMPLETE,
        AMBIGUOUS, SHORT_TAIL, RISK, UNIQUE, CANCELLED, EXPIRED, BUDGET, REFUSED
    }

    class Origin(val part: HlsLiveOverlap.Part, val offsetUs: Long, val epochUs: Long?) {
        fun same(other: Origin) = part.id == other.part.id && epochUs == other.epochUs &&
            part.length == other.part.length && part.hash.contentEquals(other.part.hash)
    }

    class Evidence(
        val source: Origin,
        private val window: List<RepairSegment>,
        private val targetUs: Long,
        private val dateUs: Long?,
        val group: IntRange,
        // Only negative evidence. Each of these immutable segments contains a
        // packet absent from the source, so no matching group can include it.
        private val exclusions: Set<RepairSegment> = emptySet()
    ) {
        fun current(p: HlsMediaPlaylist, from: Origin): Boolean =
            source.same(from) && from.offsetUs in 0 until source.part.id.durationUs &&
                targetUs == p.targetDurationUs && dateUs == p.startTimeUs.takeIf { p.hasProgramDateTime } &&
                eligible(p) && window == ids(p)

        /** Accept an exact publication or a suffix-preserving slide. The old
         * audit excluded every old alternative. EVERY newly possible group
         * must be excluded too, including overlapping partitions. */
        fun revalidate(p: HlsMediaPlaylist, from: Origin): IntRange? {
            if (current(p, from)) return group
            if (!source.same(from) || from.offsetUs !in 0 until source.part.id.durationUs ||
                !eligible(p) || p.targetDurationUs != targetUs ||
                p.hasProgramDateTime != (dateUs != null)) return null
            val shift = window.indexOf(HlsLiveOverlap.identity(p, 0))
            // A publisher may append before pruning or prune before appending.
            // Keep the complete old suffix, including everything after the group.
            if (shift !in 0..group.first) return null
            val next = ids(p)
            val retained = window.size - shift
            if (next.take(retained) != window.drop(shift) ||
                next.map { it.resource }.toSet().size != next.size ||
                next.drop(retained).any { id -> window.any { it.resource == id.resource } }) return null
            if (dateUs != null && p.startTimeUs != dateUs + window.take(shift).sumOf { it.durationUs })
                return null
            for (i in next.indices) {
                var duration = 0L
                var excluded = false
                for (j in i..next.lastIndex) {
                    duration += next[j].durationUs
                    excluded = excluded || next[j] in exclusions
                    if (duration == source.part.id.durationUs && j >= retained && !excluded) return null
                    if (duration >= source.part.id.durationUs) break
                }
            }
            return group.first - shift..group.last - shift
        }

        fun safe(p: HlsMediaPlaylist, offsetUs: Long) =
            HlsLiveOverlap.safeTail(p, p.segments[group.first].relativeStartTimeUs + offsetUs)
    }

    class Result(val status: Status, val evidence: Evidence? = null)

    // A master alone cannot tell us what the adaptive selector actually picked.
    fun selected(m: HlsManifest): Boolean {
        val master = m.multivariantPlaylist
        return master.variants.isNotEmpty() && master.audios.isEmpty() && master.videos.isEmpty() &&
            master.subtitles.isEmpty() && master.variants.count { it.url.toString() == m.mediaPlaylist.baseUri } == 1
    }

    fun eligible(p: HlsMediaPlaylist) = HlsLiveOverlap.continuous(p) &&
        p.partTargetDurationUs == C.TIME_UNSET && p.protectionSchemes == null &&
        p.mediaSequence in 0..Long.MAX_VALUE - p.segments.size && p.segments.all {
            it.initializationSegment == null && it.parts.isEmpty() && it.drmInitData == null &&
                it.byteRangeLength == -1L && it.fullSegmentEncryptionKeyUri == null &&
                it.url.substringBefore('?').endsWith(".ts", true)
        }

    private fun ids(p: HlsMediaPlaylist) = p.segments.indices.map { HlsLiveOverlap.identity(p, it) }

    internal fun hasPartition(lengths: List<Long>, wanted: Long): Boolean {
        if (wanted <= 0 || lengths.any { it !in 1..60_000_000L }) return false
        for (i in lengths.indices) {
            var total = lengths[i]
            for (j in i + 1..minOf(i + 7, lengths.lastIndex)) {
                total += lengths[j]
                if (total == wanted) return true
                if (total > wanted) break
            }
        }
        return false
    }

    private fun packets(data: ByteArray): IntArray? {
        if (data.size !in TsVideoClock.PREFIX..(2 * 1024 * 1024) || data.size % 188 != 0) return null
        val crc = CRC32()
        val result = IntArray(data.size / 188)
        for (k in result.indices) {
            if (data[188*k] != 0x47.toByte()) return null
            crc.reset()
            crc.update(data,188*k,188)
            result[k] = crc.value.toInt()
        }
        return result
    }

    /** Reads are sequential. Only an exact SHA-256 over the ordered complete bodies is positive
     * evidence. Packet checksums can only rule out alternatives, including overlapping groups. */
    fun check(from: Origin, p: HlsMediaPlaylist, anchor: Int, active: () -> Boolean,
              read: (RepairSegment, Boolean) -> ByteArray?): Result {
        val part = from.part
        if (!eligible(p) || part.id.discontinuity != p.discontinuitySequence ||
            from.offsetUs !in 0 until part.id.durationUs || part.length !in 188L..2097152L ||
            anchor !in p.segments.indices) return Result(Status.UNAVAILABLE)
        val ids = ids(p)
        if (ids.map { it.resource }.distinct().size != ids.size) return Result(Status.AMBIGUOUS)
        val starts = p.segments.map { it.relativeStartTimeUs }
        // The clock anchor need not belong to the target group. A long anchor
        // does not rule out an exact partition elsewhere in a variable playlist.
        if (!hasPartition(ids.map { it.durationUs }, part.id.durationUs)) {
            // A shared program clock can indicate a short tail, but cannot establish identity.
            val epoch = from.epochUs
            val t = if (epoch != null && p.hasProgramDateTime) epoch + from.offsetUs - p.startTimeUs else null
            return Result(if (t != null && t in 0 until p.durationUs && !HlsLiveOverlap.safeTail(p,t))
                Status.SHORT_TAIL else Status.RISK)
        }
        val pts = part.pts ?: return Result(Status.NO_CLOCK)
        val known = mutableMapOf<Int,IntArray>()
        fun prefix(i: Int): Long? {
            if (!active()) return null
            val data = read(ids[i],true) ?: return null
            if (data.size != TsVideoClock.PREFIX) return null
            known[i] = packets(data) ?: return null
            return TsVideoClock.first(data)
        }
        val ref = prefix(anchor) ?: return Result(Status.NO_CLOCK)
        val begin = TsVideoClock.locate(pts, ref, starts[anchor], starts) ?: return Result(Status.NO_GROUP)
        if (from.epochUs != null && p.hasProgramDateTime &&
            kotlin.math.abs(from.epochUs - p.startTimeUs - starts[begin]) > 1000) return Result(Status.CONFLICT)
        val groups = mutableListOf<IntRange>()
        for (i in ids.indices) {
            var duration = 0L
            for (j in i..ids.lastIndex) {
                duration += ids[j].durationUs
                if (duration == part.id.durationUs) groups.add(i..j)
                if (duration >= part.id.durationUs) break
            }
        }
        val group = groups.singleOrNull { it.first == begin && it.count() in 2..8 } ?: return Result(Status.NO_GROUP)
        val digest = MessageDigest.getInstance("SHA-256")
        val block = IntArray((part.length / 188).toInt())
        var at = 0
        for (i in group) {
            if (!active()) return Result(Status.CANCELLED)
            val data = read(ids[i],false) ?: return Result(Status.INCOMPLETE)
            val packet = packets(data) ?: return Result(Status.INCOMPLETE)
            val stamp = TsVideoClock.first(data) ?: return Result(Status.NO_CLOCK)
            if (at + packet.size > block.size ||
                kotlin.math.abs(TsVideoClock.delta(stamp,pts)*1000 - (starts[i]-starts[begin])*90) > 90_000L)
                return Result(Status.CHANGED)
            val head = packet.copyOf(8)
            if (known.put(i, head)?.contentEquals(head) == false) return Result(Status.CHANGED)
            digest.update(data)
            packet.copyInto(block,at)
            at += packet.size
        }
        if (at*188L != part.length || !digest.digest().contentEquals(part.hash)) return Result(Status.CHANGED)
        val sorted = block.sortedArray()
        val once = (0..7).filter { k -> block.count { it == block[k] } == 1 }
        fun possible(alt: IntRange): Boolean {
            for (i in alt) {
                val head = known[i] ?: continue
                if (i == alt.first) {
                    if (head.indices.any { head[it] != block[it] }) return false
                } else if (head.any { sorted.binarySearch(it) < 0 } || once.any { head[it] == block[it] }) return false
            }
            return true
        }
        // One more bounded prefix can disambiguate a group at the end of a window.
        // The probe still enforces its total request, byte and time limits.
        repeat(4) { step ->
            if (!active()) return Result(Status.CANCELLED)
            val remaining = groups.filter { it != group && possible(it) }
            if (remaining.isEmpty()) {
                val exclusions = known.filterValues { head -> head.any { sorted.binarySearch(it) < 0 } }
                    .keys.mapTo(mutableSetOf()) { ids[it] }
                val proof = Evidence(from,ids,p.targetDurationUs,p.startTimeUs.takeIf { p.hasProgramDateTime },
                    group,exclusions)
                return if (proof.safe(p,from.offsetUs)) Result(Status.UNIQUE,proof) else Result(Status.SHORT_TAIL)
            }
            if (step == 3) return Result(Status.AMBIGUOUS)
            val next = ids.indices.filter { it !in known && remaining.any { g -> it in g } }
                .maxByOrNull { i -> remaining.count { i in it } } ?: return Result(Status.AMBIGUOUS)
            if (prefix(next) == null) return Result(Status.INCOMPLETE)
        }
        return Result(Status.AMBIGUOUS)
    }
}
