package com.nuvio.tv.ui.screens.player

import androidx.media3.common.Timeline
import androidx.media3.common.util.UriUtil
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.upstream.Allocator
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
    private var replay: Replay? = null
    private var replayBudget = 0
    private var replayUntil = 0L
    private val firstManifest = CountDownLatch(1)

    private var revisions = 0
    private var completed = 0
    private var discarded = 0
    private var captureState = "NONE"
    private var generation = 0L

    @Synchronized fun summary() =
        "revisions=$revisions bodies=$completed rejected=$discarded capture=$captureState"

    @Synchronized fun applied(manifest: HlsManifest?) {
        val before = playlist
        if (before != null && manifest != null &&
            before.mediaPlaylist.baseUri == manifest.mediaPlaylist.baseUri &&
            before.mediaPlaylist.discontinuitySequence == manifest.mediaPlaylist.discontinuitySequence &&
            before.mediaPlaylist.mediaSequence > manifest.mediaPlaylist.mediaSequence) return
        publish(manifest)
    }

    private fun publish(manifest: HlsManifest?) {
        val before = playlist
        if (before === manifest) return
        revisions++
        if (before != null && (manifest == null || before.mediaPlaylist.baseUri != manifest.mediaPlaylist.baseUri ||
                before.mediaPlaylist.discontinuitySequence != manifest.mediaPlaylist.discontinuitySequence)) {
            parts.clear()
            replay = null
            generation++
        }
        playlist = manifest?.takeIf { continuous(it.mediaPlaylist) }
        if (manifest != null && playlist == null) {
            parts.clear()
            replay = null
            generation++
        }
        if (manifest != null) firstManifest.countDown()
    }

    // On the playback thread Media3 publishes the playlist before the next
    // load. The application callback may arrive after the whole TS body.
    // Only a matching applied identity can later supply a capture.
    fun observeFirstTimeline(child: MediaSource, guard: CheckedOpening? = null): MediaSource {
        val required = if (guard != null) checkNotNull(incoming?.reverse) else null
        if (incoming == null && !live) return child
        return object : WrappingMediaSource(child) {
            private var window: HlsReturnWindow? = null
            private var first = true
            private var period: HlsReturnPeriod? = null

            override fun onChildSourceInfoRefreshed(newTimeline: Timeline) {
                val w = if (newTimeline.windowCount == 1)
                    newTimeline.getWindow(0, Timeline.Window()) else null
                val manifest = w?.manifest as? HlsManifest
                if (manifest != null) preview(manifest) else applied(null)
                window = if (newTimeline.periodCount == 1 && w != null) HlsReturnWindow.read(w) else null
                period?.refresh(window)
                super.onChildSourceInfoRefreshed(newTimeline)
            }

            override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod {
                val current = window
                val reverse = required ?: incoming?.reverse
                val initial = first
                first = false
                if (initial && !id.isAd && reverse != null && current?.playlist != null &&
                    startPositionUs == current.offsetUs + current.defaultUs) {
                    val start = reverse.firstReadUs(current.playlist)
                        ?: reverse.naturalReadUs(current.playlist,current.defaultUs)
                    if (start != null) {
                        val at = current.offsetUs + start
                        return HlsReturnPeriod(super.createPeriod(id,allocator,at),reverse,at,current,guard)
                            .also { period = it }
                    }
                }
                if (guard != null && required != null && guard.decision != "OPEN") {
                    // No group, ambiguous window or expired before open. Keep the samples held
                    // until the application thread disposes the rejected attempt.
                    guard.reject("NO_PERIOD")
                    val child = super.createPeriod(id,allocator,startPositionUs)
                    return HlsReturnPeriod(child,required,startPositionUs,
                        current ?: HlsReturnWindow(null,0,0),guard).also { period = it }
                }
                return super.createPeriod(id,allocator,startPositionUs)
            }

            override fun releasePeriod(mediaPeriod: MediaPeriod) {
                if (mediaPeriod is HlsReturnPeriod) {
                    if (mediaPeriod === period) period = null
                    super.releasePeriod(mediaPeriod.child)
                } else super.releasePeriod(mediaPeriod)
            }
        }
    }

    @Synchronized internal fun preview(manifest: HlsManifest) {
        if (incoming != null || live) publish(manifest)
    }

    fun cancelStart() {
        incoming?.reverse?.cancel()
        incoming?.startup?.release()
    }
    fun timeShifted() { enabled = true }
    @Synchronized fun expect(proof: Proof?) {
        // The second half of a boundary may arrive after READY. Keep only
        // digests, for a bounded number of normal loads in this generation.
        if (proof != null) {
            replay = proof.replay?.takeIf { proof.reverse?.manualStart != null }
            replayBudget = 6
            if (replay != null) replayUntil = android.os.SystemClock.elapsedRealtime() + 60_000L
        }
        if (incoming !== proof) incoming?.startup?.release()
        incoming = proof
        if (proof == null) firstManifest.countDown()
    }

    @Synchronized private fun store(part: Part, opened: Long) {
        val current = playlist?.mediaPlaylist
        val index = if (current == null) -1L else part.id.sequence - current.mediaSequence
        if (generation != opened || current == null || index !in 0L until current.segments.size.toLong() ||
            identity(current,index.toInt()) != part.id) {
            reject("CHANGED")
            return
        }
        completed++
        captureState = "BOUND"
        parts.removeAll { it.id == part.id }
        if (parts.size == MAX_PARTS) parts.removeFirst()
        parts.addLast(part)
    }

    @Synchronized fun currentSingle(manifest: HlsManifest): Boolean =
        playlist?.mediaPlaylist === manifest.mediaPlaylist && manifest.multivariantPlaylist.variants.size == 1

    @Synchronized fun uniqueBody(p: HlsMediaPlaylist, targetMs: Long, source: Part): Boolean {
        val i = p.segments.indexOfLast { it.relativeStartTimeUs <= targetMs * 1000 }
        if (i < 0) return false
        val id = identity(p,i)
        val match = parts.singleOrNull { it.hash.contentEquals(source.hash) } ?: return false
        return match.id == id && match.length == source.length && source.id.resource == id.resource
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
        val proof = Proof(passive, reverse) select@{ id, length ->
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
        if (context && HlsSceneAudit.selected(manifest) && HlsSceneAudit.eligible(p)) {
            val trio = (index-1..index+1).map { known.getValue(it)!! }
            if (trio.all { a -> a.id.durationUs == current.id.durationUs && a.pts != null &&
                    parts.count { it.hash.contentEquals(a.hash) } == 1 } &&
                trio.zipWithNext().all { (a,b) -> consecutive(a,b) }) {
                val anchor = Replay(trio[0],current,trio[2],timeUs-start)
                if (passive) proof.replay = anchor
                else if (index >= 3 && span.firstOrNull { known[it] != null } == index - 1 &&
                    (index-3..index-2).all { p.segments[it].durationUs == anchor.unit } &&
                    p.segments.map { UriUtil.resolve(p.baseUri,it.url) }.distinct().size == p.segments.size)
                    proof.suffix = anchor
            }
        }
        return proof
    }

    /** A manual skip needs three consecutive source bodies straddling a
     * destination boundary. The scene can be last on the left or first on
     * the right. Never mix evidence from the two arrangements. */
    internal class Replay(val prev: Part, val scene: Part, val next: Part, val offsetUs: Long) {
        val unit = scene.id.durationUs
        var inside: RepairSegment? = null
        val tail = mutableSetOf<RepairSegment>()
        val head = mutableSetOf<RepairSegment>()
        var sceneOnRight: Boolean? = null
        var conflict = false

        fun record(id: RepairSegment, right: Boolean, isHead: Boolean) {
            if (inside != null || (sceneOnRight != null && sceneOnRight != right)) conflict = true
            sceneOnRight = right
            if (isHead) head.add(id) else tail.add(id)
        }
    }

    @Synchronized private fun replayReader(id: RepairSegment, length: Long, opened: Long): ((Long) -> Reader?)? {
        val r = replay ?: return null
        if (generation != opened) return null
        if (replayBudget <= 0 || android.os.SystemClock.elapsedRealtime() >= replayUntil ||
            id in r.head || id in r.tail || parts.any { it.id == id }) {
            replay = null
            return null
        }
        if (id.durationUs % r.unit != 0L || id.durationUs / r.unit !in 3L..8L) return null
        val gap = length - r.next.length - r.prev.length - r.scene.length
        if (gap < 0L || gap % 188 != 0L) return null
        replayBudget--
        // Select a single partition by the first PTS, then require complete
        // matching bytes. No extra media requests or second partition pass.
        return pick@{ pts ->
            // Penultimate part, with BOTH neighbours inside this publication.
            // This can only offer a manual skip after rechecking the full live tail.
            if (id.durationUs == 5 * r.unit && gap in 376L..2 * MAX_PART_BYTES &&
                clockMatches(pts,r.prev.pts,2 * r.unit)) {
                val trio = listOf(r.prev,r.scene,r.next)
                return@pick Reader(trio.map { it.length }, gap) { hashes ->
                    if (trio.indices.all { hashes[it].contentEquals(trio[it].hash) }) synchronized(this) {
                        if (replay === r && generation == opened) {
                            if (r.inside != null || r.sceneOnRight != null) r.conflict = true
                            r.inside = id
                        }
                    }
                }
            }
            val right = when {
                pts == r.next.pts -> false
                pts == r.scene.pts -> true
                clockMatches(pts, r.scene.pts, id.durationUs - r.unit) -> false
                clockMatches(pts, r.prev.pts, id.durationUs - r.unit) -> true
                else -> return@pick null
            }
            val sizes = if (right) listOf(r.scene.length, r.next.length, gap, r.prev.length)
                else listOf(r.next.length, gap, r.prev.length, r.scene.length)
            Reader(sizes.filter { it > 0 }) { hashes ->
                synchronized(this) {
                    if (replay !== r || generation != opened) return@synchronized
                    val head = if (right) hashes[0].contentEquals(r.scene.hash) &&
                        hashes[1].contentEquals(r.next.hash) else hashes[0].contentEquals(r.next.hash)
                    val tail = if (right) hashes.last().contentEquals(r.prev.hash)
                        else hashes[hashes.lastIndex - 1].contentEquals(r.prev.hash) &&
                            hashes.last().contentEquals(r.scene.hash)
                    if (head) r.record(id, right, isHead = true)
                    if (tail) r.record(id, right, isHead = false)
                }
            }
        }
    }

    @Synchronized fun replayTarget(proof: Proof?, old: HlsMediaPlaylist, position: Long,
                                   p: HlsMediaPlaylist, currentMs: Long): Long? {
        val r = replay ?: return null
        if (proof?.replay !== r || proof.unsupportedVariants || playlist?.mediaPlaylist !== p ||
            android.os.SystemClock.elapsedRealtime() >= replayUntil ||
            r.conflict || !HlsSceneAudit.eligible(p) ||
            old.discontinuitySequence != p.discontinuitySequence) return null
        val ids = p.segments.indices.map { identity(p,it) }
        if (ids.map { it.resource }.toSet().size != ids.size) return null
        val inside = r.inside
        if (inside == null && (r.head.size != 1 || r.tail.size != 1)) return null
        val i = ids.indexOf(inside ?: r.tail.single())
        val j = p.segments.indexOfLast { it.relativeStartTimeUs <= currentMs * 1000 }
        if (j < 0 || i < j || (inside == null && ids.getOrNull(i+1) != r.head.single())) return null
        // Require every remaining segment, including newer possible
        // competitors, to be loaded on one uninterrupted video clock.
        val bodies = ids.drop(j).map { id -> parts.singleOrNull { it.id == id } ?: return null }
        if (bodies.any { it.pts == null } || !bodies.zipWithNext().all { (a,b) -> consecutive(a,b) }) return null
        if (inside != null) {
            if (!clockMatches(bodies[i-j],r.prev,2 * r.unit)) return null
            val start = p.segments[i].relativeStartTimeUs
            val at = start + 3 * r.unit + r.offsetUs
            if (old.hasProgramDateTime && p.hasProgramDateTime &&
                kotlin.math.abs(old.startTimeUs + position*1000 - p.startTimeUs - at) > 1000L) return null
            return safeReplayPoint(p,start,at)?.takeIf { it * 1000 >= start + 2 * r.unit }
        }
        val right = r.sceneOnRight ?: return null
        val first = if (right) r.scene else r.next
        val last = if (right) r.prev else r.scene
        if (bodies[i-j+1].pts != first.pts || !clockMatches(bodies[i-j], last, ids[i].durationUs - r.unit))
            return null
        val start = p.segments[if (right) i + 1 else i].relativeStartTimeUs
        val scene = if (right) start else start + ids[i].durationUs - r.unit
        val at = scene + r.offsetUs
        if (old.hasProgramDateTime && p.hasProgramDateTime &&
            kotlin.math.abs(old.startTimeUs + position*1000 - p.startTimeUs - at) > 1000L) return null
        return safeReplayPoint(p,start,at)?.takeIf { it * 1000 >= scene - r.unit }
    }

    class Proof internal constructor(val passive: Boolean = false,
                                     internal val reverse: HlsReverseOverlap? = null,
                                     private val select: (RepairSegment, Long) -> Pair<List<Part>, Long>?) {
        internal var replay: Replay? = null
        internal var suffix: Replay? = null
        @Volatile var suffixState = "NONE"
            private set
        // The forward passive reader never arms this gate. Only an already
        // loading, unambiguous reverse group on a manual switch can do so.
        val startup = if (passive) HlsProofStart(800L, 400L) else HlsProofStart()
        @Volatile var onMatch: (() -> Unit)? = null
        @Volatile private var match: Match? = null
        @Volatile private var ambiguous = false
        @Volatile var unsupportedVariants = false
        @Volatile var shortCandidate = false
        @Volatile private var deferred: Match? = null

        // A short tail may become safe later. This match can never drive
        // destination() or notify the startup gate. Require a complete partition,
        // no competing interval, and a fresh, explicit command to use it.
        fun repeated(p: HlsMediaPlaylist, old: HlsMediaPlaylist, position: Long): Long? {
            val evidence = deferred ?: return null
            if (ambiguous || unsupportedVariants || match != null || !HlsSceneAudit.eligible(p) ||
                p.discontinuitySequence != old.discontinuitySequence) return null
            val i = p.segments.indices.singleOrNull { identity(p,it) == evidence.id } ?: return null
            if (p.segments.count { it.durationUs == evidence.id.durationUs } != 1) return null
            val start = p.segments[i].relativeStartTimeUs
            val at = start + evidence.offsetUs
            if (old.hasProgramDateTime && p.hasProgramDateTime &&
                kotlin.math.abs(old.startTimeUs + position*1000 - p.startTimeUs - at) > 1000) return null
            return safeReplayPoint(p, start, at)
        }

        internal fun begin(id: RepairSegment, length: Long, window: HlsMediaPlaylist? = null): Reader? {
            val ordinary = select(id, length)
            val r = suffix
            // A rewind can start two short segments into a five-part block.
            // The clock only selects a partition. Every byte of all three
            // known bodies (before, scene, after) must still be proved.
            if (r != null && id.durationUs == 5 * r.unit && window != null &&
                HlsSceneAudit.eligible(window) && window.segments.indices.count {
                    identity(window,it).resource == id.resource } == 1) {
                val trio = listOf(r.prev,r.scene,r.next)
                val gap = length - trio.sumOf { it.length }
                val offset = 3 * r.unit + r.offsetUs
                val seg = window.segments.getOrNull((id.sequence - window.mediaSequence).toInt())
                if (gap in 376L..2 * MAX_PART_BYTES && gap % 188L == 0L && seg != null &&
                    safeTail(window,seg.relativeStartTimeUs + offset) && id.durationUs - offset >= 3_000_000L) {
                    suffixState = "PROBING"
                    return Reader(listOf(length), route = { pts ->
                        if (clockMatches(pts,r.prev.pts,2 * r.unit)) {
                            suffixState = "CLOCK"
                            verify(id,length,window,trio to offset, true)
                        } else {
                            suffixState = "OTHER"
                            ordinary?.let { verify(id,length,window,it) }
                        }
                    }) {}
                }
            }
            return ordinary?.let { verify(id,length,window,it) }
        }

        private fun verify(id: RepairSegment, length: Long, window: HlsMediaPlaylist?,
                           candidate: Pair<List<Part>,Long>, anchored: Boolean = false): Reader? {
            val (group, offsetUs) = candidate
            if (id.durationUs - offsetUs < 3_000_000) return null
            val sizes = group.map { it.length }
            val segment = window?.segments?.getOrNull((id.sequence - window.mediaSequence).toInt())
            if (passive && (window == null || segment == null ||
                    !safeTail(window, segment.relativeStartTimeUs + offsetUs))) {
                if (window == null || segment == null) return null
                shortCandidate = true
                if (length != sizes.sum() || !HlsSceneAudit.eligible(window)) return null
                return Reader(sizes) { hashes ->
                    if (group.indices.all { hashes[it].contentEquals(group[it].hash) }) synchronized(this) {
                        val found = Match(id,offsetUs)
                        if (deferred != null && deferred != found) ambiguous = true
                        deferred = found
                    }
                }
            }
            val watch = if (!passive && window != null && segment != null && onMatch != null &&
                safeTail(window, segment.relativeStartTimeUs + offsetUs)) startup.watch() else null
            return Reader(sizes, length - sizes.sum(), watch) { hashes ->
                if (group.indices.all { hashes[it].contentEquals(group[it].hash) }) {
                    synchronized(this) {
                        if (anchored) suffixState = "VERIFIED"
                        val result = Match(id, offsetUs)
                        if (match != null && match != result) ambiguous = true
                        match = result
                    }
                    val notify = onMatch
                    if (notify != null) notify() else watch?.finished = true
                } else {
                    if (anchored) suffixState = "MISMATCH"
                    watch?.finished = true
                }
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

    @Synchronized private fun reject(reason: String) {
        discarded++
        captureState = reason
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
        val (current, opened) = synchronized(this) {
            val known = playlist
            if (known == null) {
                reject("NO_WINDOW")
                return null
            }
            captureState = "OPEN"
            known to generation
        }
        val id = current.repairSegment(url) ?: run {
            if (current.multivariantPlaylist.variants.size <= 1) {
                reject("UNBOUND")
                return null
            }
            proof?.unsupportedVariants = true
            val p = current.mediaPlaylist
            if (!live || length > MAX_PART_BYTES || !HlsSceneAudit.selected(current) ||
                !HlsSceneAudit.eligible(p)) return null
            val index = p.segments.indices.singleOrNull { identity(p,it).resource == url } ?: return null
            return observe(identity(p,index),length,opened)
        }
        if (proof != null) {
            val candidate = proof.begin(id, length, current.mediaPlaylist)
            if (candidate != null) {
                // Partition hashes prove the previous scene but cannot serve as
                // the digest of this whole body on an immediate return.
                if (live && length <= MAX_PART_BYTES) candidate.observeAlso(observe(id,length,opened))
                return candidate
            }
            val reverse = proof.reverse?.begin(current.mediaPlaylist, id, length,
                active = { incoming === proof }, notify = { proof.onMatch?.invoke() ?: proof.startup.release() })
            if (reverse != null) {
                var stamp: Long? = null
                return Reader(listOf(length), watch = reverse.watch, reverse = reverse, clock = { stamp = it },
                    incomplete = { proof.reverse.incomplete() }) {
                    if (live && length <= MAX_PART_BYTES) store(Part(id, length, it.single(),stamp),opened)
                    reverse.complete()
                }
            }
            if (!live) return null
        }
        if (length > MAX_PART_BYTES) return null
        return observe(id,length,opened)
    }

    private fun observe(id: RepairSegment, length: Long, opened: Long): Reader {
        var stamp: Long? = null
        return Reader(listOf(length), clock = { stamp = it }, partition = replayReader(id, length, opened),
            incomplete = { reject("TRUNCATED") }) {
            store(Part(id,length,it.single(),stamp),opened)
        }
    }

    /** Hash exactly the declared partition as the normal loader reads. A short read, range,
     * redirect, encrypted stream or an aborted load cannot create a completed match. */
    class Reader internal constructor(private val sizes: List<Long>, private var skip: Long = 0,
                                      private val watch: HlsProofStart.Transfer? = null,
                                      private val reverse: HlsReverseOverlap.Transfer? = null,
                                      clock: ((Long?) -> Unit)? = null,
                                      private val partition: ((Long) -> Reader?)? = null,
                                      private val route: ((Long?) -> Reader?)? = null,
                                      private val incomplete: (() -> Unit)? = null,
                                      private val accept: (List<ByteArray>) -> Unit) {
        private var prefix = if ((clock != null || route != null) && sizes.single() >= TsVideoClock.PREFIX)
            ByteArray(TsVideoClock.PREFIX) else null
        private val onClock = clock
        private val digest = MessageDigest.getInstance("SHA-256")
        private val hashes = mutableListOf<ByteArray>()
        private var remaining = sizes.first()
        private var invalid = false
        private var whole: Reader? = null
        private var routed: Reader? = null
        private var buffered = 0
        internal fun observeAlso(reader: Reader) { whole = reader }
        fun closed() {
            whole?.closed()
            routed?.closed()
            if (invalid || hashes.size != sizes.size) {
                watch?.finished = true
                incomplete?.invoke()
            }
        }

        fun read(bytes: ByteArray, offset: Int, count: Int) {
            whole?.read(bytes,offset,count)
            if (route != null) {
                val head = prefix
                if (head == null) {
                    routed?.read(bytes,offset,count)
                    return
                }
                val n = minOf(count,head.size - buffered)
                bytes.copyInto(head,buffered,offset,offset+n)
                buffered += n
                if (buffered == head.size) {
                    prefix = null
                    routed = route.invoke(TsVideoClock.first(head))
                    routed?.read(head,0,head.size)
                    if (n < count) routed?.read(bytes,offset+n,count-n)
                }
                return
            }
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
                        val pts = TsVideoClock.first(head)
                        onClock?.invoke(pts)
                        // This read may span the prefix. Feed the partition the
                        // accumulated prefix once, then the rest of this read.
                        if (pts != null) partition?.invoke(pts)?.let { reader ->
                            observeAlso(reader)
                            reader.read(head, 0, head.size)
                            if (at + n < end) reader.read(bytes, at + n, end - at - n)
                        }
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
                        if (at == end) accept(hashes) else {
                            invalid = true
                            watch?.finished = true
                        }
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
        private fun consecutive(a: Part,b: Part) = clockMatches(a,b,a.id.durationUs)
        private fun clockMatches(a: Part,b: Part,us: Long) = clockMatches(a.pts, b.pts, us)
        private fun clockMatches(a: Long?, b: Long?, us: Long) = a != null && b != null &&
            kotlin.math.abs(TsVideoClock.delta(b, a)*1000-us*90) <= 90_000L
        internal fun continuous(p: HlsMediaPlaylist) = !p.hasEndTag && p.targetDurationUs in 1..60_000_000L &&
            p.segments.size in 3..256 && p.trailingParts.isEmpty() && p.segments.all {
                !it.hasGapTag && it.relativeDiscontinuitySequence == 0 && it.durationUs in 1..60_000_000L
            }
        internal fun identity(p: HlsMediaPlaylist, i: Int) = RepairSegment(
            p.baseUri, p.mediaSequence + i, p.discontinuitySequence, p.segments[i].durationUs,
            UriUtil.resolve(p.baseUri, p.segments[i].url))
        // Explicit repeat skip only. Never jump out of the proven body, past
        // the original scene or into the live safety margin. Round down so
        // converting to player milliseconds cannot move the target forward.
        fun safeReplayPoint(p: HlsMediaPlaylist, startUs: Long, sceneUs: Long): Long? {
            if (!continuous(p) || sceneUs !in startUs until p.durationUs) return null
            val body = p.segments.singleOrNull { it.relativeStartTimeUs == startUs } ?: return null
            if (sceneUs - startUs >= body.durationUs) return null
            val ms = minOf(sceneUs, p.durationUs - (2 * p.targetDurationUs + 1_500_000L)) / 1000
            return ms.takeIf { it * 1000 >= startUs && safeTail(p,it * 1000) }
        }

        fun safeTail(p: HlsMediaPlaylist, t: Long) = p.targetDurationUs in 1..60_000_000L &&
            t >= 0 && p.durationUs - t >= 2 * p.targetDurationUs + 1_500_000L
    }
}
