package com.nuvio.tv.ui.screens.player

import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UriUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.hls.HlsManifest
import okhttp3.Call
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Session scope, including a prepare or rebuild of the same item. Never persist signed URIs. */
internal class HlsRepairBudget {
    private val used = LinkedHashSet<Pair<Int, Long>>()
    private var next = 0L

    @Synchronized fun claim(segment: RepairSegment, now: Long): Boolean {
        if (now < next || !used.add(segment.playlist.hashCode() to segment.sequence)) return false
        if (used.size > 64) used.remove(used.first())
        next = now + 10_000L
        return true
    }
}

internal data class RepairSegment(
    val playlist: String, val sequence: Long, val discontinuity: Int, val durationUs: Long
)

internal data class RepairWindow(val segment: RepairSegment, val aheadMs: Long, val totalMs: Long,
    val speed: Float, val transferMs: Long, val validityMs: Long) {
    fun available(): Long {
        if (speed !in 0.25f..4f || aheadMs <= 0 || totalMs <= 0 || transferMs <= 0 || validityMs <= 0) return 0
        return minOf((minOf(aheadMs, totalMs) / speed.toDouble()).toLong() - 1500, validityMs)
    }
}

// Match only complete, clear, published segments on a single rendition. A key, an init
// request, an LL-HLS part or an optional segment-head probe must never enter this path.
internal fun HlsManifest.repairSegment(url: String): RepairSegment? {
    val master = multivariantPlaylist
    if (master.variants.size != 1 || master.audios.isNotEmpty() || master.videos.isNotEmpty() ||
        master.subtitles.isNotEmpty()) return null
    val p = mediaPlaylist
    if (p.partTargetDurationUs != C.TIME_UNSET || p.trailingParts.isNotEmpty() ||
        p.protectionSchemes != null || p.segments.size !in 1..6000) return null
    var result: RepairSegment? = null
    for ((index, s) in p.segments.withIndex()) {
        if (s.initializationSegment != null || s.fullSegmentEncryptionKeyUri != null || s.drmInitData != null ||
            s.parts.isNotEmpty() || s.byteRangeLength != -1L) return null
        if (UriUtil.resolve(p.baseUri, s.url) != url) continue
        if (result != null || s.hasGapTag || s.durationUs <= 0L) return null
        result = RepairSegment(p.baseUri, p.mediaSequence + index,
            p.discontinuitySequence + s.relativeDiscontinuitySequence, s.durationUs)
    }
    return result
}

internal class HlsSegmentRepair(
    private val budget: HlsRepairBudget,
    private val sample: (String) -> RepairWindow?,
    private val report: (String, Long) -> Unit = { _, _ -> },
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private val generation = AtomicLong()
    private val active = AtomicReference<Lease?>()
    val epoch get() = generation.get()
    // Analytics includes the first error, our wait and both transfers in one duration.
    // Never estimate the next successful transfer from that combined load.
    private class Completed(val fingerprint: Int)
    private val recovered = AtomicReference<Completed?>()

    fun consumeRecovery(spec: DataSpec): Boolean {
        val key = recovered.get() ?: return false
        return key.fingerprint == spec.uri.toString().hashCode() && recovered.compareAndSet(key, null)
    }

    inner class Lease(val version: Long, val url: String, val window: RepairWindow, val start: Long) {
        private val stopped = CountDownLatch(1)
        private val request = AtomicReference<Call?>()
        private var limit = start + window.available()
        fun valid() = version == epoch && active.get() === this && clock() < limit
        fun abort() {
            stopped.countDown()
            request.get()?.cancel()
        }
        fun bind(call: Call): Boolean {
            if (!request.compareAndSet(null,call) || !valid()) return false
            val remaining = limit - clock()
            if (remaining <= window.transferMs) return false
            call.timeout().timeout(remaining, TimeUnit.MILLISECONDS)
            return valid()
        }
        fun finish(reason: String) {
            if (active.compareAndSet(this,null)) {
                if (reason == "received") recovered.set(Completed(url.hashCode()))
                report(reason,clock()-start)
            }
        }
        fun ready(): Boolean {
            if (!valid() || stopped.await(DELAY, TimeUnit.MILLISECONDS) || !valid()) return false
            val fresh = sample(url) ?: return false
            if (window.segment != fresh.segment || fresh.speed != window.speed) return false
            val now = clock()
            // Never extend the deadline. Bound a slow body using the recent complete load
            // times, while leaving a margin for variable sizes, demux and decoding.
            limit = minOf(limit, now + fresh.available(), now + (fresh.transferMs * 3).coerceIn(3000, 10000))
            return valid() && limit - now > fresh.transferMs
        }
    }

    fun invalidate() {
        generation.incrementAndGet()
        active.get()?.abort()
    }

    fun playlistChanged(manifest: HlsManifest?) {
        val lease = active.get() ?: return
        if (manifest?.repairSegment(lease.url) != lease.window.segment) invalidate()
    }

    fun reserve(version: Long, spec: DataSpec, failure: InvalidResponseCodeException): Lease? {
        if (version != epoch || active.get() != null || failure.responseCode != 404 ||
            spec.httpMethod != DataSpec.HTTP_METHOD_GET || spec.position != 0L || spec.length != -1L ||
            spec.httpBody != null || spec.flags != 0 || failure.dataSpec !== spec ||
            spec.httpRequestHeaders.keys.any { it.equals("Range",true) }) return null
        val headers = failure.headerFields
        if (headers.keys.any { it.equals("Age",true) || it.equals("Retry-After",true) } ||
            headers.none { (k,v) -> k.equals("Cache-Control",true) && v.any { value ->
                value.split(',').any { it.trim().equals("no-store",true) }
            } }) return null
        val url = spec.uri.toString()
        val window = sample(url) ?: return null
        val now = clock()
        if (version != epoch || window.available() <= DELAY + window.transferMs) return null
        val lease = Lease(version,url,window,now)
        if (!active.compareAndSet(null,lease)) return null
        if (version != epoch || !budget.claim(window.segment,now)) {
            active.compareAndSet(lease,null)
            return null
        }
        report("scheduled", window.available())
        return lease
    }

    companion object {
        private const val DELAY = 750L
    }
}

/** Consult the application looper only on a direct 404. No player access on network threads. */
internal class HlsRepairObserver(
    private val player: Player, budget: HlsRepairBudget, private val current: () -> Boolean,
    report: (String,Long) -> Unit,
) {
    private val handler = Handler(player.applicationLooper)
    private val recent = ArrayDeque<Long>()
    private var appliedAt = 0L
    val repair = HlsSegmentRepair(budget, ::snapshot, { action, ms ->
        handler.post { if (current()) report(action,ms) }
    })

    fun applied(manifest: HlsManifest?) {
        appliedAt = SystemClock.elapsedRealtime()
        repair.playlistChanged(manifest)
    }

    fun loaded(spec: DataSpec, elapsed: Long) {
        if (repair.consumeRecovery(spec) || elapsed <= 0L) return
        if (recent.size == 5) recent.removeFirst()
        recent.addLast(elapsed)
    }

    private fun snapshot(url: String): RepairWindow? {
        val result = AtomicReference<RepairWindow?>()
        val done = CountDownLatch(1)
        if (!handler.post {
            try {
                if (!current() || !player.isPlaying || !player.playWhenReady || player.isPlayingAd ||
                    player.playerError != null || recent.size < 2) return@post
                val manifest = player.currentManifest as? HlsManifest ?: return@post
                val p = manifest.mediaPlaylist
                val segment = manifest.repairSegment(url) ?: return@post
                val estimate = recent.max().coerceAtLeast(500)
                val validity = if (p.hasEndTag) 30_000L else {
                    if (segment.sequence <= p.mediaSequence || p.targetDurationUs <= 0) return@post
                    p.targetDurationUs / 1000 * 2 - (SystemClock.elapsedRealtime() - appliedAt)
                }
                result.set(RepairWindow(segment, player.bufferedPosition - player.currentPosition,
                    player.totalBufferedDuration,player.playbackParameters.speed,estimate,validity))
            } finally { done.countDown() }
        }) return null
        return if (done.await(250,TimeUnit.MILLISECONDS)) result.get() else null
    }
}
