package com.nuvio.tv.ui.screens.player

import androidx.media3.common.Timeline
import androidx.media3.common.util.UriUtil
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A switch can regroup the SAME transport stream into longer segments. For live switches
 * remember only digests of completed clear TS loads. Passive observation never delays start. No parallel requests,
 * retained media, decoder, cross-session cache or guessing from filenames / MEDIA-SEQUENCE.
 */
internal class HlsLiveOverlap {
    internal data class Part(val id: RepairSegment, val length: Long, val hash: ByteArray, val pts: Long? = null)
    private data class Match(val id: RepairSegment, val offsetUs: Long)
    private val parts = ArrayDeque<Part>()
    @Volatile private var playlist: HlsManifest? = null
    @Volatile private var enabled = false
    @Volatile private var live = false
    fun observeLive() { live = true }
    @Volatile private var incoming: Proof? = null
    private val firstManifest = CountDownLatch(1)

    @Synchronized fun applied(manifest: HlsManifest?) {
        val before = playlist
        if (before != null && (manifest == null || before.mediaPlaylist.baseUri != manifest.mediaPlaylist.baseUri ||
                before.mediaPlaylist.discontinuitySequence != manifest.mediaPlaylist.discontinuitySequence)) {
            parts.clear()
        }
        playlist = manifest?.takeIf { continuous(it.mediaPlaylist) }
        if (manifest != null) firstManifest.countDown()
    }

    // Observe the existing Media3 timeline before it can start a media period. A busy
    // application looper can otherwise miss the first TS body. This is ONLY a reader
    // hint. Handoff still requires the actual applied playlist, byte match and safe tail.
    fun observeFirstTimeline(child: MediaSource): MediaSource {
        if (incoming == null && !live) return child
        return object : WrappingMediaSource(child) {
            override fun onChildSourceInfoRefreshed(newTimeline: Timeline) {
                if ((incoming != null || live) && playlist == null && newTimeline.windowCount == 1) {
                    val manifest = newTimeline.getWindow(0, Timeline.Window()).manifest as? HlsManifest
                    if (manifest != null) preview(manifest)
                }
                super.onChildSourceInfoRefreshed(newTimeline)
            }
        }
    }

    @Synchronized internal fun preview(manifest: HlsManifest) {
        if ((incoming != null || live) && firstManifest.count != 0L && continuous(manifest.mediaPlaylist)) {
            playlist = manifest
            firstManifest.countDown()
        }
    }

    fun cancelStart() { incoming?.startup?.release() }
    fun timeShifted() { enabled = true }
    fun expect(proof: Proof?) {
        if (incoming !== proof) incoming?.startup?.release()
        incoming = proof
        if (proof == null) firstManifest.countDown()
    }

    @Synchronized private fun store(part: Part) {
        val current = playlist?.mediaPlaylist ?: return
        if (part.id.playlist != current.baseUri || part.id.discontinuity != current.discontinuitySequence) return
        parts.removeAll { it.id == part.id }
        if (parts.size == MAX_PARTS) parts.removeFirst()
        parts.addLast(part)
    }

    @Synchronized fun origin(manifest: HlsManifest, positionMs: Long): HlsSceneAudit.Origin? {
        val p = manifest.mediaPlaylist
        if (!live || !HlsSceneAudit.selected(manifest) || !HlsSceneAudit.eligible(p) ||
            positionMs !in 0 until p.durationUs / 1000) return null
        val i = p.segments.indexOfLast { it.relativeStartTimeUs <= positionMs * 1000 }
        if (i < 0) return null
        val id = identity(p,i)
        val part = parts.singleOrNull { it.id == id } ?: return null
        if (parts.count { it.hash.contentEquals(part.hash) } != 1) return null
        val start = p.segments[i].relativeStartTimeUs
        return HlsSceneAudit.Origin(part,positionMs * 1000 - start,
            if (p.hasProgramDateTime) p.startTimeUs + start else null)
    }

    @Synchronized fun capture(manifest: HlsManifest, positionMs: Long, passive: Boolean = false): Proof? {
        val p = manifest.mediaPlaylist
        if ((!enabled && !live) || !continuous(p) || positionMs !in 0 until p.durationUs / 1000) return null
        val timeUs = positionMs * 1000
        val index = p.segments.indexOfLast { it.relativeStartTimeUs <= timeUs }
        val span = maxOf(0, index - 7)..minOf(p.segments.lastIndex, index + 7)
        val known = span.associateWith { i ->
            val key = identity(p, i)
            parts.singleOrNull { it.id == key }
        }
        val current = known[index] ?: return null
        // Multi-rendition observations may inform the dialog only. A different rendition
        // may be chosen before the next player opens. Never authorize a seek from it.
        if (manifest.multivariantPlaylist.variants.size != 1) return null
        if (parts.count { it.hash.contentEquals(current.hash) } != 1) return null
        // At the live edge we never infer a missing prefix. Only complete context
        // from the natural loads on both sides can establish the current scene.
        val context = known[index - 1] != null && known[index + 1] != null
        val start = p.segments[index].relativeStartTimeUs
        val reverse = if (passive) HlsReverseOverlap(current, timeUs - start,
            if (p.hasProgramDateTime) p.startTimeUs + start else null) else null
        return Proof(passive, reverse) select@{ id, length ->
            if (passive && !context) return@select null
            // Require a unique byte partition, the current scene, and context on both sides.
            val candidates = mutableListOf<Pair<List<Part>, Long>>()
            for (start in span.first until index) {
                val group = mutableListOf<Part>()
                var duration = 0L
                var size = 0L
                for (end in start..minOf(start + 7, span.last)) {
                    val part = known[end] ?: break
                    group.add(part)
                    duration += part.id.durationUs
                    size += part.length
                    if (duration >= id.durationUs || size >= length) {
                        if (duration == id.durationUs && size == length && end > index)
                            candidates.add(group to (timeUs - p.segments[start].relativeStartTimeUs))
                        break
                    }
                }
            }
            if (!passive && candidates.isEmpty()) {
                // A seek in A can start one part into the larger block from B. Anchor
                // backwards from its end. The unseen prefix must be exactly one whole
                // published interval. No scene inside that prefix can be selected.
                val first = span.firstOrNull { known[it] != null }
                if (first != null && first > span.first && first < index) {
                    val interval = p.segments[first - 1].durationUs
                    val group = mutableListOf<Part>()
                    var duration = interval
                    for (end in first..minOf(first + 6, span.last)) {
                        val part = known[end] ?: break
                        if (part.id.durationUs != interval) break
                        group.add(part)
                        duration += interval
                        if (duration == id.durationUs && end > index && group.size >= 3) {
                            val prefix = length - group.sumOf { it.length }
                            if (prefix in 188L..MAX_PART_BYTES && prefix % 188L == 0L)
                                candidates.add(group to (timeUs - p.segments[first - 1].relativeStartTimeUs))
                            break
                        }
                    }
                }
            }
            candidates.singleOrNull()
        }
    }

    class Proof internal constructor(val passive: Boolean = false,
                                     internal val reverse: HlsReverseOverlap? = null,
                                     private val select: (RepairSegment, Long) -> Pair<List<Part>, Long>?) {
        // The forward passive reader never arms this gate. Only an already
        // loading, unambiguous reverse group on a manual switch can do so.
        val startup = if (passive) HlsProofStart(800L, 400L) else HlsProofStart()
        @Volatile var onMatch: (() -> Unit)? = null
        @Volatile private var match: Match? = null
        @Volatile private var ambiguous = false
        @Volatile var unsupportedVariants = false
        @Volatile var shortCandidate = false

        internal fun begin(id: RepairSegment, length: Long, window: HlsMediaPlaylist? = null): Reader? {
            val (group, offsetUs) = select(id, length) ?: return null
            if (id.durationUs - offsetUs < 3_000_000) return null
            val sizes = group.map { it.length }
            val segment = window?.segments?.getOrNull((id.sequence - window.mediaSequence).toInt())
            if (passive && (window == null || segment == null ||
                    !safeTail(window, segment.relativeStartTimeUs + offsetUs))) {
                if (window != null && segment != null) shortCandidate = true
                return null
            }
            val watch = if (!passive && window != null && segment != null && onMatch != null &&
                safeTail(window, segment.relativeStartTimeUs + offsetUs)) startup.watch() else null
            return Reader(sizes, length - sizes.sum(), watch) { hashes ->
                if (group.indices.all { hashes[it].contentEquals(group[it].hash) }) {
                    synchronized(this) {
                        val result = Match(id, offsetUs)
                        if (match != null && match != result) ambiguous = true
                        match = result
                    }
                    val notify = onMatch
                    if (notify != null) notify() else watch?.finished = true
                } else watch?.finished = true
            }
        }

        fun destination(p: HlsMediaPlaylist, old: HlsMediaPlaylist, position: Long): Long? {
            val evidence = match ?: return if (!ambiguous) reverse?.destination(p) else null
            if (reverse?.status == "MATCH") return null
            if (ambiguous || !continuous(p) || (!passive && p.durationUs <= old.durationUs) ||
                p.discontinuitySequence != old.discontinuitySequence || p.protectionSchemes != null) return null
            val index = p.segments.indices.singleOrNull { identity(p, it) == evidence.id } ?: return null
            val segment = p.segments[index]
            if (segment.parts.isNotEmpty() || segment.initializationSegment != null ||
                segment.fullSegmentEncryptionKeyUri != null || segment.drmInitData != null ||
                segment.byteRangeLength != -1L ||
                p.segments.count { UriUtil.resolve(p.baseUri, it.url) == evidence.id.resource } != 1) return null
            val t = segment.relativeStartTimeUs + evidence.offsetUs
            if (!safeTail(p, t) || old.hasProgramDateTime && p.hasProgramDateTime &&
                kotlin.math.abs(old.startTimeUs + position * 1000 - (p.startTimeUs + t)) > 1000) return null
            return t / 1000
        }
    }

    fun begin(url: String, length: Long): Reader? {
        val proof = incoming
        if (!enabled && !live && proof == null || length !in 188L..MAX_BYTES || length % 188 != 0L) return null
        // The TS loader can open B before the application thread receives B's first
        // timeline. Only this loader may wait, only once and only with proof from A.
        // Never hold a monitor, read ahead, reopen the object or block the player UI.
        if (proof != null && !proof.passive && playlist == null) {
            try {
                if (!firstManifest.await(100, TimeUnit.MILLISECONDS)) return null
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            } finally {
                firstManifest.countDown()
            }
            if (incoming !== proof) return null
        }
        if (proof == null && length > MAX_PART_BYTES) return null
        val current = playlist ?: return null
        val id = current.repairSegment(url) ?: run {
            if (current.multivariantPlaylist.variants.size <= 1) return null
            proof?.unsupportedVariants = true
            val p = current.mediaPlaylist
            if (!live || length > MAX_PART_BYTES || !HlsSceneAudit.selected(current) ||
                !HlsSceneAudit.eligible(p)) return null
            val index = p.segments.indices.singleOrNull { identity(p,it).resource == url } ?: return null
            return observe(identity(p,index),length)
        }
        if (proof != null) {
            val candidate = proof.begin(id, length, current.mediaPlaylist)
            if (candidate != null) return candidate
            val reverse = proof.reverse?.begin(current.mediaPlaylist, id, length,
                active = { incoming === proof }, notify = { proof.onMatch?.invoke() ?: proof.startup.release() })
            if (reverse != null) {
                return Reader(listOf(length), watch = reverse.watch, reverse = reverse) {
                    if (live) store(Part(id, length, it.single()))
                    reverse.complete()
                }
            }
            if (!live) return null
        }
        if (length > MAX_PART_BYTES) return null
        return observe(id,length)
    }

    private fun observe(id: RepairSegment, length: Long): Reader {
        var stamp: Long? = null
        return Reader(listOf(length), clock = { stamp = it }) {
            store(Part(id,length,it.single(),stamp))
        }
    }

    /** Hash exactly the declared partition as the normal loader reads. A short read, range,
     * redirect, encrypted stream or an aborted load cannot create a completed match. */
    class Reader internal constructor(private val sizes: List<Long>, private var skip: Long = 0,
                                      private val watch: HlsProofStart.Transfer? = null,
                                      private val reverse: HlsReverseOverlap.Transfer? = null,
                                      clock: ((Long?) -> Unit)? = null,
                                      private val accept: (List<ByteArray>) -> Unit) {
        private var prefix = if (clock != null && sizes.single() >= TsVideoClock.PREFIX)
            ByteArray(TsVideoClock.PREFIX) else null
        private val onClock = clock
        private val digest = MessageDigest.getInstance("SHA-256")
        private val hashes = mutableListOf<ByteArray>()
        private var remaining = sizes.first()
        private var invalid = false
        fun closed() {
            if (hashes.size != sizes.size) watch?.finished = true
        }

        fun read(bytes: ByteArray, offset: Int, count: Int) {
            if (watch != null) watch.bytes += count
            val ignored = minOf(skip, count.toLong())
            skip -= ignored
            var at = offset + ignored.toInt()
            val end = offset + count
            while (!invalid && at < end && hashes.size < sizes.size) {
                if (remaining == sizes[hashes.size] && bytes[at] != 0x47.toByte()) {
                    invalid = true
                    watch?.finished = true
                    return
                }
                val take = minOf(remaining, (end - at).toLong()).toInt()
                prefix?.let { head ->
                    val pos = (sizes.first() - remaining).toInt()
                    val n = minOf(take,head.size-pos)
                    bytes.copyInto(head,pos,at,at+n)
                    if (pos+n == head.size) {
                        onClock?.invoke(TsVideoClock.first(head))
                        prefix = null
                    }
                }
                digest.update(bytes, at, take)
                reverse?.update(bytes, at, take)
                at += take
                remaining -= take
                if (remaining == 0L) {
                    hashes.add(digest.digest())
                    if (hashes.size == sizes.size) {
                        if (at == end) accept(hashes) else watch?.finished = true
                        return
                    }
                    remaining = sizes[hashes.size]
                }
            }
        }
    }

    companion object {
        private const val MAX_PARTS = 24
        private const val MAX_PART_BYTES = 2L * 1024 * 1024
        private const val MAX_BYTES = 8 * MAX_PART_BYTES
        internal fun continuous(p: HlsMediaPlaylist) = !p.hasEndTag && p.targetDurationUs in 1..60_000_000L &&
            p.segments.size in 3..256 && p.trailingParts.isEmpty() && p.segments.all {
                !it.hasGapTag && it.relativeDiscontinuitySequence == 0 && it.durationUs in 1..60_000_000L
            }
        internal fun identity(p: HlsMediaPlaylist, i: Int) = RepairSegment(
            p.baseUri, p.mediaSequence + i, p.discontinuitySequence, p.segments[i].durationUs,
            UriUtil.resolve(p.baseUri, p.segments[i].url))
        fun safeTail(p: HlsMediaPlaylist, t: Long) = p.targetDurationUs in 1..60_000_000L &&
            t >= 0 && p.durationUs - t >= 2 * p.targetDurationUs + 1_500_000L
    }
}
