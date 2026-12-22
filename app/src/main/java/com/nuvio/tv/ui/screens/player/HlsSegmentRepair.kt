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
    // Associate the instruction with the actual terminal exception, never a
    // hostname or the next segment. A completed wait is not restarted at fatal.
    private var pending: java.lang.ref.WeakReference<InvalidResponseCodeException>? = null
    private var until = 0L

    private var direct: java.lang.ref.WeakReference<InvalidResponseCodeException>? = null

    @Synchronized fun observeDirect(error: InvalidResponseCodeException) {
        direct = if (error.directMiss() && error.headerFields.keys.none { it.equals("Retry-After", true) } &&
            error.dataSpec.position == 0L && error.dataSpec.length == -1L && error.dataSpec.flags == 0)
            java.lang.ref.WeakReference(error) else null
    }

    @Synchronized fun observedDirect(error: InvalidResponseCodeException) = direct?.get() === error

    @Synchronized fun remember(error: InvalidResponseCodeException, now: Long) {
        val header = error.headerFields.filterKeys { it.equals("Retry-After", true) }.values.flatten()
            .singleOrNull() ?: return
        val delay = com.nuvio.tv.core.network.sourceRetryAfterMs(header) ?: return
        pending = java.lang.ref.WeakReference(error)
        until = now + delay.coerceAtMost(Long.MAX_VALUE - now)
    }

    @Synchronized fun remaining(error: InvalidResponseCodeException, now: Long): Long? =
        if (pending?.get() === error) (until - now).coerceAtLeast(0L) else null

    @Synchronized fun claim(segment: RepairSegment, now: Long): Boolean {
        if (now < next || !used.add(segment.playlist.hashCode() to segment.sequence)) return false
        if (used.size > 64) used.remove(used.first())
        next = now + 10_000L
        return true
    }
}

internal data class RepairSegment(
    val playlist: String, val sequence: Long, val discontinuity: Int, val durationUs: Long,
    val resource: String = ""
)

internal data class RepairWindow(val segment: RepairSegment, val aheadMs: Long, val totalMs: Long,
    val speed: Float, val transferMs: Long, val validityMs: Long,
    val live: LivePublication? = null) {
    fun available(): Long {
        if (speed !in 0.25f..4f || aheadMs <= 0 || totalMs <= 0 || transferMs <= 0 || validityMs <= 0) return 0
        return minOf((minOf(aheadMs, totalMs) / speed.toDouble()).toLong() - 1500, validityMs)
    }
}

// The tracker normalizes startTimeUs against the preceding window. A larger end sequence
// alone is not evidence that the requested object still represents the same instant.
internal data class LivePublication(val endSequence: Long, val presentationUs: Long, val targetUs: Long)

private fun InvalidResponseCodeException.directMiss(): Boolean =
    responseCode == 404 && headerFields.keys.none { it.equals("Age", true) } &&
        headerFields.any { (k, v) -> k.equals("Cache-Control", true) && v.any { value ->
            value.split(',').any { it.trim().equals("no-store", true) }
        } }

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
            p.discontinuitySequence + s.relativeDiscontinuitySequence, s.durationUs, url)
    }
    return result
}

internal class HlsSegmentRepair(
    private val budget: HlsRepairBudget,
    private val sample: (String) -> RepairWindow?,
    private val report: (String, Long) -> Unit = { _, _ -> },
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    val overlap = HlsLiveOverlap()
    private val generation = AtomicLong()
    private val active = AtomicReference<Lease?>()
    val epoch get() = generation.get()
    // Analytics includes the first error, our waits and transfers in one duration.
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
        private val publication = AtomicReference<CountDownLatch?>()
        private var horizon = start + window.available()
        private var baseline = window.live
        private var thirdPublication: LivePublication? = null
        private var fourthUsed = false
        private var limit = horizon

        fun changed() { publication.get()?.countDown() }
        fun valid() = version == epoch && active.get() === this && clock() < limit
        fun abort() {
            stopped.countDown()
            changed()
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
        private fun sameTimeline(fresh: RepairWindow): Boolean =
            window.segment == fresh.segment && fresh.speed == window.speed &&
                fresh.live?.presentationUs == window.live?.presentationUs &&
                fresh.live?.targetUs == window.live?.targetUs

        private fun transfer(fresh: RepairWindow, firstRetry: Boolean = false): Boolean {
            if (!sameTimeline(fresh)) return false
            val now = clock()
            horizon = minOf(horizon, now + fresh.available())
            // The exchange timeout is shorter than the playback deadline. An HTTP miss
            // can release that call early. Never extend the original playback deadline.
            val normal = (fresh.transferMs * 3).coerceIn(3000, 10000)
            // A server can take much longer to report a missing block than to serve a
            // normal body. On long live segments reserve time for that response, still
            // leaving two estimated transfers or 3 s for a possible final request.
            val allowance = if (firstRetry && fresh.live != null) {
                minOf(fresh.live.targetUs / 1000, 11_000L, horizon - now - maxOf(3000L, 2 * fresh.transferMs))
            } else 0L
            limit = minOf(horizon, now + maxOf(normal, allowance))
            return valid() && limit - now > fresh.transferMs
        }

        fun ready(): Boolean {
            if (!valid() || stopped.await(DELAY, TimeUnit.MILLISECONDS) || !valid()) return false
            val fresh = sample(url) ?: return false
            baseline = fresh.live
            return transfer(fresh, firstRetry = true)
        }

        // Called exactly once, after closing the second, direct 404 and before any media
        // bytes reached the extractor. Only the existing playlist tracker may wake us.
        fun lastChance(failure: InvalidResponseCodeException): Boolean {
            if (!valid() || !failure.directMiss()) return false
            val directives = failure.headerFields.filterKeys { it.equals("Retry-After", true) }.values.flatten()
            val prior = baseline
            val waitMs = if (directives.isEmpty()) {
                if (prior == null) return false // A closed VOD playlist will not refresh.
                null
            } else {
                // Never guess when an absolute date or an ambiguous directive expires.
                val seconds = directives.singleOrNull()?.trim()?.takeIf { it.matches(Regex("[1-8]")) }
                    ?.toLongOrNull() ?: return false
                seconds * 1000
            }
            val signal = CountDownLatch(1)
            publication.set(signal)
            try {
                if (!valid()) return false
                val before = sample(url) ?: return false
                if (!sameTimeline(before)) return false
                val now = clock()
                horizon = minOf(horizon, now + before.available())
                val spare = horizon - now - maxOf(1500L, 2 * before.transferMs)
                if (spare <= 0 || (waitMs != null && waitMs > spare)) return false
                limit = horizon
                report("waiting", spare)
                if (waitMs != null) {
                    if (stopped.await(waitMs, TimeUnit.MILLISECONDS)) return false
                } else if (before.live!!.endSequence <= prior!!.endSequence &&
                    !signal.await(minOf(spare, 8000), TimeUnit.MILLISECONDS)) return false
                if (!valid()) return false
                val fresh = sample(url) ?: return false
                if (waitMs == null && (fresh.live == null || fresh.live.endSequence <= prior!!.endSequence)) return false
                if (!transfer(fresh)) return false
                request.set(null) // The preceding call has already closed.
                if (!valid()) return false
                thirdPublication = fresh.live
                report(if (waitMs == null) "republished" else "retry_after", clock() - start)
                return true
            } finally {
                publication.set(null)
            }
        }

        // No timeout-driven fourth request. A further publication must already
        // have arrived during GET 3, or that GET itself must supply a short delay.
        // A completed 200 on this exact route is still required to resume reading.
        fun retryOnEvidence(failure: InvalidResponseCodeException): Boolean {
            if (fourthUsed || !valid() || !failure.directMiss()) return false
            fourthUsed = true
            val directives = failure.headerFields.filterKeys { it.equals("Retry-After", true) }.values.flatten()
            val delay = if (directives.isEmpty()) null else {
                val seconds = directives.singleOrNull()?.trim()?.singleOrNull()?.takeIf { it in '1'..'8' }
                    ?: return false
                seconds.digitToInt() * 1000L
            }
            val before = sample(url) ?: return false
            if (!sameTimeline(before) || !valid()) return false
            val now = clock()
            horizon = minOf(horizon, now + before.available())
            val reserve = maxOf(3000L, 2 * before.transferMs)
            if (horizon - now <= (delay ?: 0L) + reserve) return false
            if (delay == null) {
                val previous = thirdPublication ?: return false
                val current = before.live ?: return false
                if (current.endSequence <= previous.endSequence) return false
            }
            limit = horizon
            if (delay != null) {
                report("server_wait", delay)
                if (stopped.await(delay, TimeUnit.MILLISECONDS) || !valid()) return false
            }
            val fresh = if (delay == null) before else sample(url) ?: return false
            if (fresh.available() <= reserve || horizon - clock() <= reserve || !transfer(fresh)) return false
            request.set(null)
            if (!valid()) return false
            report(if (delay == null) "new_publication" else "server_retry", clock() - start)
            return true
        }

    }

    fun observeDirect(error: InvalidResponseCodeException) = budget.observeDirect(error)

    fun hasDirective(error: InvalidResponseCodeException) = budget.remaining(error, clock()) != null

    fun recordDirective(error: InvalidResponseCodeException) {
        if (error.responseCode == 404 && error.directMiss() &&
            error.headerFields.keys.any { it.equals("Retry-After", true) }) budget.remember(error, clock())
    }

    fun invalidate() {
        generation.incrementAndGet()
        active.get()?.abort()
    }

    fun playlistChanged(manifest: HlsManifest?) {
        val lease = active.get() ?: return
        if (manifest?.repairSegment(lease.url) != lease.window.segment) invalidate()
        else lease.changed()
    }

    fun reserve(version: Long, spec: DataSpec, failure: InvalidResponseCodeException): Lease? {
        if (version != epoch || active.get() != null || failure.responseCode != 404 ||
            spec.httpMethod != DataSpec.HTTP_METHOD_GET || spec.position != 0L || spec.length != -1L ||
            spec.httpBody != null || spec.flags != 0 || failure.dataSpec !== spec ||
            spec.httpRequestHeaders.keys.any { it.equals("Range",true) }) return null
        if (!failure.directMiss() || failure.headerFields.keys.any { it.equals("Retry-After",true) }) return null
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
        repair.overlap.applied(manifest)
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
                val live = if (p.hasEndTag) null else {
                    val index = (segment.sequence - p.mediaSequence).toInt()
                    LivePublication(p.mediaSequence + p.segments.size,
                        p.startTimeUs + p.segments[index].relativeStartTimeUs, p.targetDurationUs)
                }
                result.set(RepairWindow(segment, player.bufferedPosition - player.currentPosition,
                    player.totalBufferedDuration,player.playbackParameters.speed,estimate,validity,live))
            } finally { done.countDown() }
        }) return null
        return if (done.await(250,TimeUnit.MILLISECONDS)) result.get() else null
    }
}
