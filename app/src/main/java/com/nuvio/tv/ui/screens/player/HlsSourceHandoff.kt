package com.nuvio.tv.ui.screens.player

import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UriUtil
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist

/** A live position is relative to its playlist. Consume this once on the new player.
 * Never identify content from MEDIA-SEQUENCE or wall-clock stamps across providers. */
internal class HlsSourceHandoff private constructor(
    private val position: Long,
    private val previous: HlsMediaPlaylist?,
    private val followingLive: Boolean,
    private val deliberate: Boolean,
    val proof: HlsLiveOverlap.Proof?,
) {
    var checkedOpening: CheckedOpening? = null
    var checkedTarget: com.nuvio.tv.domain.model.Stream? = null
    var returnOption: LiveSourceReturn? = null

    private var captured: HlsSceneAudit.Origin? = null
    private var stats: String = ""

    fun repeatedTarget(manifest: HlsManifest, overlap: HlsLiveOverlap, currentMs: Long): Long? {
        val old = previous ?: return null
        val p = manifest.mediaPlaylist
        if (deliberate || returnOption == null || manifest.multivariantPlaylist.variants.size != 1 ||
            !HlsSceneAudit.selected(manifest) || !HlsSceneAudit.eligible(p) || !HlsSceneAudit.eligible(old) ||
            p.discontinuitySequence != old.discontinuitySequence || currentMs !in 0 until p.durationUs / 1000)
            return null
        val shared = sharedPosition(old,p,position,includeShort = true)?.let { at ->
            val scene = captured ?: return@let null
            if (!overlap.uniqueBody(p,at,scene.part)) return@let null
            val segment = p.segments.lastOrNull { it.relativeStartTimeUs <= at * 1000 } ?: return@let null
            HlsLiveOverlap.safeReplayPoint(p,segment.relativeStartTimeUs,at * 1000)
        }
        val target = shared ?: proof?.repeated(p,old,position)
            ?: overlap.replayTarget(proof,old,position,p,currentMs) ?: return null
        return target.takeIf { it - currentMs >= 2000L && HlsLiveOverlap.safeTail(p,it*1000) }
    }

    fun summary(next: HlsMediaPlaylist?): String {
        fun HlsMediaPlaylist?.window() = this?.let { "${it.durationUs / 1000}/${it.targetDurationUs / 1000}" } ?: "-"
        val mode = when {
            proof == null -> "PLAYLIST"
            proof.passive -> "PASSIVE"
            else -> "DELAYED"
        }
        val observation = when {
            proof == null -> "NO_CAPTURE"
            proof.unsupportedVariants -> "MULTIVARIANT"
            proof.shortCandidate -> "SHORT_CANDIDATE"
            else -> "OBSERVED"
        }
        return "window/targetMs from=${previous.window()} to=${next.window()} mode=$mode" +
            " evidence=$observation suffix=${proof?.suffixState ?: "NONE"} reverse=${proof?.reverse?.status ?: "NONE"}" +
            " open=${proof?.reverse?.admission ?: "NONE"} slide=${proof?.reverse?.rebased == true} natural=${proof?.reverse?.natural == true} $stats"
    }

    fun original(requested: Long?) = position == requested

    fun verified(requested: Long, next: HlsMediaPlaylist): Long? {
        val previous = previous ?: return null
        if (requested != position || next.hasEndTag) return null
        val target = sharedPosition(previous, next, position) ?: proof?.destination(next, previous, position)
        return target?.takeIf { HlsLiveOverlap.safeTail(next, it * 1000) }
    }

    enum class Basis { VERIFIED, PRIOR_BOUNDARY, USER_DELAY, WINDOW_DELAY, DEFAULT, OVERRIDE }
    enum class Reason {
        REQUEST_CHANGED, NO_PLAYLIST, FINITE, MATCH, PRIOR_PAIR, LIVE_UNMATCHED, INCOMPATIBLE_WINDOW,
        USER_INTENT, SHORT_TAIL, NOT_BEHIND_DEFAULT, DELAY
    }
    data class Decision(val basis: Basis, val target: Long?, val reason: Reason, val marginMs: Long?)

    val intentionalDelay get() = deliberate

    fun destination(requested: Long, next: HlsMediaPlaylist?): Long? =
        decide(requested, next).target

    fun decide(requested: Long, next: HlsMediaPlaylist?, defaultMs: Long? = null): Decision {
        if (requested != position) return Decision(Basis.OVERRIDE, requested, Reason.REQUEST_CHANGED, null)
        if (next?.hasEndTag == true) return Decision(Basis.OVERRIDE, requested, Reason.FINITE, null)

        val previous = previous
        if (next == null || previous == null) return Decision(Basis.DEFAULT, null, Reason.NO_PLAYLIST, null)

        // Margin refers to the point actually selected, never to an assumed equivalent scene.
        fun selected(basis: Basis, target: Long?, reason: Reason): Decision {
            val duration = next.durationUs / 1000
            val point = target ?: defaultMs
            val margin = point?.takeIf { it in 0..duration }?.let { duration - it }
            return Decision(basis, target, reason, margin)
        }
        val mapped = sharedPosition(previous, next, position, includeShort = true) ?: proof?.destination(next, previous, position)
        if (mapped != null) {
            if (!HlsLiveOverlap.safeTail(next, mapped * 1000)) {
                return selected(Basis.DEFAULT, null, Reason.SHORT_TAIL)
            }
            return selected(Basis.VERIFIED, mapped, Reason.MATCH)
        }
        if (followingLive) {
            val prior = priorBoundary(requested, next, defaultMs)
            return if (prior == null) selected(Basis.DEFAULT, null, Reason.LIVE_UNMATCHED)
            else selected(Basis.PRIOR_BOUNDARY, prior, Reason.PRIOR_PAIR)
        }
        val delayed = delayedPosition(previous, next, position)
            ?: return selected(Basis.DEFAULT, null, Reason.INCOMPATIBLE_WINDOW)
        if (deliberate) return selected(Basis.USER_DELAY, delayed, Reason.USER_INTENT)

        // Never transplant a window-relative clock or force a stalled viewer closer to the edge.
        if (!HlsLiveOverlap.safeTail(next, delayed * 1000)) return selected(Basis.DEFAULT, null, Reason.SHORT_TAIL)
        if (defaultMs != null && delayed >= defaultMs) return selected(Basis.DEFAULT, null, Reason.NOT_BEHIND_DEFAULT)
        return selected(Basis.WINDOW_DELAY, delayed, Reason.DELAY)
    }

    // Only replay a known previous boundary. Never project an offset through an
    // unknown cut, jump ahead of the last scene, or override a user's live delay.
    fun priorBoundary(requested: Long, next: HlsMediaPlaylist, defaultMs: Long?): Long? {
        val previous = previous ?: return null
        if (!followingLive || deliberate || requested != position || defaultMs == null || defaultMs < 0 ||
            previous.hasEndTag || next.hasEndTag || previous.segments.size !in 3..256 ||
            next.segments.size !in 3..256 || previous.trailingParts.isNotEmpty() || next.trailingParts.isNotEmpty() ||
            previous.discontinuitySequence != next.discontinuitySequence ||
            position !in 0 until previous.durationUs / 1000) return null
        fun clear(p: HlsMediaPlaylist) = p.segments.all { s ->
            !s.hasGapTag && s.relativeDiscontinuitySequence == 0 && s.parts.isEmpty() &&
                s.fullSegmentEncryptionKeyUri == null && s.drmInitData == null && s.initializationSegment == null &&
                s.byteRangeLength == -1L && s.durationUs in 1..60_000_000L
        }
        if (!clear(previous) || !clear(next)) return null
        val scene = previous.segments.indexOfLast { it.relativeStartTimeUs <= position * 1000 }
        if (scene < 2) return null
        fun keys(p: HlsMediaPlaylist) = p.segments.map { UriUtil.resolve(p.baseUri, it.url) }
        val a = keys(previous)
        val b = keys(next)
        if (a.toSet().size != a.size || b.toSet().size != b.size || a[scene] in b) return null
        val j = b.indexOf(a[scene - 1])
        if (j < 1 || b[j - 1] != a[scene - 2]) return null
        val prior = previous.segments[scene - 1].relativeStartTimeUs
        val target = next.segments[j].relativeStartTimeUs
        if (position * 1000 - prior > 9_000_000L || target / 1000 <= defaultMs ||
            !HlsLiveOverlap.safeTail(next, target)) return null
        if (previous.hasProgramDateTime && next.hasProgramDateTime &&
            previous.startTimeUs + prior != next.startTimeUs + target) return null
        // Reject conflicting alignments anywhere else in the common part of the windows.
        val indices = b.withIndex().associate { it.value to it.index }
        for ((i, key) in a.withIndex()) {
            val k = indices[key] ?: continue
            val old = previous.segments[i]
            val fresh = next.segments[k]
            if (old.durationUs != fresh.durationUs ||
                old.relativeStartTimeUs - prior != fresh.relativeStartTimeUs - target) return null
        }
        return target / 1000
    }

    companion object {
        fun defaultPosition(player: Player): Long {
            val timeline = player.currentTimeline
            val index = player.currentMediaItemIndex
            return if (index in 0 until timeline.windowCount)
                timeline.getWindow(index, Timeline.Window()).defaultPositionMs else androidx.media3.common.C.TIME_UNSET
        }

        fun capture(player: Player, position: Long, deliberate: Boolean, overlap: HlsLiveOverlap? = null): HlsSourceHandoff? {
            if (!player.isCurrentMediaItemLive || !player.isCurrentMediaItemDynamic || position <= 0) return null
            val manifest = player.currentManifest
                ?: return HlsSourceHandoff(position, null, false, deliberate, null)
            if (manifest !is HlsManifest) return null
            val p = manifest.mediaPlaylist
            val timeline = player.currentTimeline
            val index = player.currentMediaItemIndex
            if (p.hasEndTag) return null
            if (index !in 0 until timeline.windowCount) return HlsSourceHandoff(position, null, false, deliberate, null)
            val default = timeline.getWindow(index,Timeline.Window()).defaultPositionMs
            return HlsSourceHandoff(position,p,followsLive(position,default,p.targetDurationUs,deliberate),deliberate,
                overlap?.capture(manifest, position, passive = !deliberate)).also {
                it.stats = overlap?.summary().orEmpty()
                if (!deliberate && manifest.multivariantPlaylist.variants.size == 1)
                    it.captured = overlap?.origin(manifest,position)
            }
        }

        // A refresh can move the recommended point by one segment while playing normally.
        internal fun followsLive(position: Long, default: Long, targetUs: Long, deliberate: Boolean): Boolean {
            if (deliberate || default < 0 || targetUs <= 0L) return false
            return position >= default - targetUs / 1000
        }

        // Preserve distance to the last published media, only on a representable,
        // uninterrupted window. Do not target the last, potentially unstable segment.
        internal fun delayedPosition(old: HlsMediaPlaylist, next: HlsMediaPlaylist, position: Long): Long? {
            if (position !in 0 until old.durationUs / 1000 || next.durationUs <= 0L ||
                next.targetDurationUs <= 0 || old.hasEndTag || next.hasEndTag) return null
            fun continuous(p: HlsMediaPlaylist): Boolean =
                p.segments.size in 2..256 && p.trailingParts.isEmpty() &&
                    p.segments.all { !it.hasGapTag && it.parts.isEmpty() && it.relativeDiscontinuitySequence == 0 }
            if (!continuous(old) || !continuous(next)) return null
            val delayUs = old.durationUs - position * 1000
            if (delayUs > next.durationUs || delayUs < maxOf(next.targetDurationUs, next.segments.last().durationUs)) return null
            return (next.durationUs - delayUs) / 1000
        }

        // A second playlist can regroup the same contiguous TS bytes. Two shared
        // boundaries must bracket the scene and agree on elapsed media time.
        // Never convert a byte count to time from bitrate or use wall time alone.
        private fun sharedByteWindow(old: HlsMediaPlaylist, next: HlsMediaPlaylist, time: Long): Long? {
            if (old.discontinuitySequence != next.discontinuitySequence ||
                old.trailingParts.isNotEmpty() || next.trailingParts.isNotEmpty()) return null
            val file = UriUtil.resolve(old.baseUri, old.segments.first().url)
            if (!file.startsWith("https://") || !file.substringBefore('?').endsWith(".ts",true)) return null
            fun boundaries(p: HlsMediaPlaylist): Map<Long,Long>? {
                val result = mutableMapOf<Long,Long>()
                var end = p.segments.first().byteRangeOffset
                if (end < 0) return null
                for (s in p.segments) {
                    if (s.byteRangeOffset != end || s.byteRangeLength <= 0 || s.byteRangeLength % 188 != 0L ||
                        s.byteRangeLength > Long.MAX_VALUE - end || s.durationUs !in 1..60_000_000L ||
                        s.hasGapTag || s.relativeDiscontinuitySequence != 0 || s.parts.isNotEmpty() ||
                        s.initializationSegment != null || s.drmInitData != null || s.fullSegmentEncryptionKeyUri != null ||
                        UriUtil.resolve(p.baseUri, s.url) != file) return null
                    result[end] = s.relativeStartTimeUs
                    end += s.byteRangeLength
                }
                result[end] = p.durationUs
                return result
            }
            val source = boundaries(old) ?: return null
            val target = boundaries(next) ?: return null
            var delta: Long? = null
            var before = false
            var after = false
            var anchors = 0
            for ((offset, at) in source) {
                val other = target[offset] ?: continue
                if (delta != null && other - at != delta) return null
                delta = other - at
                anchors++
                if (at <= time) before = true else after = true
            }
            if (anchors < 3 || !before || !after) return null
            val mapped = time + (delta ?: return null)
            if (!HlsLiveOverlap.safeTail(next, mapped) || old.hasProgramDateTime && next.hasProgramDateTime &&
                old.startTimeUs + time != next.startTimeUs + mapped) return null
            return mapped / 1000
        }

        fun sharedPosition(old: HlsMediaPlaylist, next: HlsMediaPlaylist, position: Long, includeShort: Boolean = false): Long? {
            if (old.hasEndTag || next.hasEndTag || old.segments.size !in 2..256 ||
                next.segments.size !in 2..256 || position !in 0 until old.durationUs / 1000) return null
            val time = position * 1000
            val index = old.segments.indexOfLast { it.relativeStartTimeUs <= time }
            if (index < 0) return null
            if (old.segments[index].byteRangeLength != -1L) {
                return sharedByteWindow(old, next, time)
            }
            fun identity(p: HlsMediaPlaylist, i: Int): String? {
                val s = p.segments.getOrNull(i) ?: return null
                if (s.hasGapTag || s.byteRangeLength != -1L || s.initializationSegment != null ||
                    s.fullSegmentEncryptionKeyUri != null || s.drmInitData != null || s.parts.isNotEmpty()) return null
                return UriUtil.resolve(p.baseUri,s.url)
            }
            val key = identity(old,index) ?: return null
            if (old.segments.indices.count { identity(old,it)==key } != 1) return null
            val j = next.segments.indices.singleOrNull { identity(next,it)==key } ?: return null
            val from = old.segments[index]
            val to = next.segments[j]
            fun disc(p: HlsMediaPlaylist, i: Int) = p.discontinuitySequence + p.segments[i].relativeDiscontinuitySequence
            if (from.durationUs != to.durationUs || disc(old,index) != disc(next,j)) return null
            val neighbor = listOf(-1,1).any { delta ->
                val companion = identity(old,index+delta) ?: return@any false
                companion != key && companion == identity(next,j+delta) &&
                    old.segments[index+delta].durationUs == next.segments[j+delta].durationUs &&
                    disc(old,index+delta) == disc(old,index) && disc(next,j+delta) == disc(next,j)
            }
            if (!neighbor) return null
            val target = to.relativeStartTimeUs + (time - from.relativeStartTimeUs)
            if (target < 0 || target >= next.durationUs || !includeShort && target >= next.durationUs - next.targetDurationUs) return null
            if (old.hasProgramDateTime && next.hasProgramDateTime &&
                old.startTimeUs + time != next.startTimeUs + target) return null
            return target / 1000
        }
    }
}
