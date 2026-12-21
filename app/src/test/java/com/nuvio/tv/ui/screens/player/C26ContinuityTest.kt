package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class C26ContinuityTest {
    private val fixture = PlaybackRedirectTest()
    private val server = MockWebServer()
    private val worker = Executors.newSingleThreadExecutor()
    private val waiting = CountDownLatch(1)
    private val states = CopyOnWriteArrayList<String>()
    private val root get() = server.url("/list.m3u8").toString()
    private fun uri(part: Int) = server.url("/$part.ts").toString()
    @Volatile private var window: RepairWindow? = null
    private val repair = HlsSegmentRepair(HlsRepairBudget(), { window }, { action, _ ->
        states.add(action)
        if (action == "waiting") waiting.countDown()
    }) { System.nanoTime() / 1_000_000L }

    private fun list(start: Int = 50, count: Int = 20, group: Int = 1, prefix: String = ""): HlsManifest {
        val body = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:${3*group}\n#EXT-X-MEDIA-SEQUENCE:$start\n")
            append(prefix)
            repeat(count) { append("#EXTINF:${3*group}.0,\n${start+it}.ts\n") }
        }
        val p = HlsPlaylistParser().parse(Uri.parse(root), body.byteInputStream()) as HlsMediaPlaylist
        val master = HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(root)
        return HlsManifest::class.java.declaredConstructors.single().apply { isAccessible = true }
            .newInstance(master,p) as HlsManifest
    }

    @Before fun setUp() {
        fixture.installUriFixture()
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        window = RepairWindow(checkNotNull(list().repairSegment(uri(57))), 14600, 14600, 1f, 500, 22000,
            LivePublication(70, 21000000, 3000000))
    }

    @After fun finish() {
        repair.invalidate()
        worker.shutdownNow()
        server.shutdown()
        fixture.removeUriFixture()
    }

    private fun miss() = MockResponse().setResponseCode(404).setHeader("Cache-Control","no-store")
    private fun load(): String {
        val ds = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=root,hlsRepair=repair).createDataSource()
        return try {
            ds.open(DataSpec.Builder().setUri(Uri.parse(uri(57))).build())
            val bytes = ByteArrayOutputStream()
            val chunk = ByteArray(127)
            while (true) {
                val n = ds.read(chunk,0,chunk.size)
                if (n < 0) break
                bytes.write(chunk,0,n)
            }
            bytes.toString("UTF-8")
        } catch (e: InvalidResponseCodeException) {
            e.responseCode.toString()
        } finally { ds.close() }
    }
    private fun start(final: MockResponse = MockResponse().setBody("original")) = run {
        server.enqueue(miss())
        server.enqueue(miss())
        server.enqueue(final)
        val result = worker.submit<String> { load() }
        assertTrue(waiting.await(6,TimeUnit.SECONDS))
        assertEquals(2,server.requestCount)
        result
    }
    private fun advance(p: HlsManifest = list(51)) {
        window = window?.let { it.copy(live = it.live?.copy(endSequence=71)) }
        repair.playlistChanged(p)
    }

    @Test fun refreshedAndStillPublishedRestoresTheSameBytesInOneLoad() {
        val result = start()
        advance()
        assertEquals("original",result.get(4,TimeUnit.SECONDS))
        assertEquals(3,server.requestCount)
        assertEquals(listOf("scheduled","waiting","republished","received"),states.toList())
        val requests = List(3) { server.takeRequest() }
        assertEquals(1,requests.map { it.requestLine }.distinct().size)
        assertTrue(requests.none { it.getHeader("Range") != null })
    }

    @Test fun persistentFailureEndsAndTheNextTaskCannotReplenishItsBudget() {
        val result = start(miss())
        advance()
        assertEquals("404",result.get(4,TimeUnit.SECONDS))
        server.enqueue(miss())
        assertEquals("404",load())
        assertEquals(4,server.requestCount)
        assertEquals("unavailable",states.last())
    }

    @Test fun noAdvanceCannotTriggerThirdRequest() {
        val result = start()
        repair.playlistChanged(list())
        assertEquals("404",result.get(4,TimeUnit.SECONDS))
        assertEquals(2,server.requestCount)
    }

    @Test fun sameUrlOnAnotherTimelineIsNotTheSamePublication() {
        val result = start()
        window = window!!.copy(live = window!!.live!!.copy(presentationUs=19000000))
        advance()
        assertEquals("404",result.get(4,TimeUnit.SECONDS))
        assertEquals(2,server.requestCount)
    }

    @Test fun windowSlidesPastSegmentDuringWait() {
        val result = start()
        advance(list(58))
        assertEquals("404",result.get(4,TimeUnit.SECONDS))
        assertEquals(2,server.requestCount)
    }

    @Test fun seekOrPauseAbortsAnOutstandingRefreshWait() {
        val result = start()
        repair.invalidate()
        advance()
        assertEquals("404",result.get(2,TimeUnit.SECONDS))
        assertEquals("cancelled",states.last())
        assertEquals(2,server.requestCount)
    }

    @Test fun reserveIsCheckedAgainAtDispatch() {
        val result = start()
        window = window!!.copy(totalMs=1800)
        advance()
        assertEquals("404",result.get(4,TimeUnit.SECONDS))
        assertEquals(2,server.requestCount)
    }

    @Test fun thirdLoadCanStillBeCancelledBeforeDelivery() {
        val result = start(MockResponse().setBody("late").setBodyDelay(6,TimeUnit.SECONDS))
        advance()
        repeat(3) { assertNotNull(server.takeRequest(3,TimeUnit.SECONDS)) }
        repair.invalidate()
        assertEquals("404",result.get(3,TimeUnit.SECONDS))
        assertEquals(3,server.requestCount)
    }

    @Test fun vodOnlyRetriesWithExplicitShortServerDelay() {
        window = window!!.copy(live=null)
        server.enqueue(miss())
        server.enqueue(miss().setHeader("Retry-After","1"))
        server.enqueue(MockResponse().setBody("vod"))
        assertEquals("vod",load())
        val second = List(3) { server.takeRequest() }
        assertEquals(1,second.map { it.requestLine }.distinct().size)
        assertEquals(listOf("scheduled","waiting","retry_after","received"),states.toList())
    }

    @Test fun excessiveServerDelayIsRespectedWithoutRetry() {
        server.enqueue(miss())
        server.enqueue(miss().setHeader("Retry-After","90"))
        assertEquals("404",load())
        assertEquals(2,server.requestCount)
    }

    @Test fun staleSecondMissNeverWaits() {
        server.enqueue(miss())
        server.enqueue(miss().setHeader("Age","60"))
        assertEquals("404",load())
        assertEquals(2,server.requestCount)
        assertFalse(states.contains("waiting"))
    }

    private fun part(i: Int) = ByteArray(188 * (i-49)) { n -> if (n%188==0) 0x47 else i.toByte() }
    private fun record(overlap: HlsLiveOverlap, i: Int, bytes: ByteArray, short: Boolean = false) {
        val reader = checkNotNull(overlap.begin(uri(i),bytes.size.toLong()))
        val limit = bytes.size - if (short) 1 else 0
        var at = 0
        while (at < limit) {
            val n = minOf(limit-at, 137)
            reader.read(bytes,at,n)
            at += n
        }
    }
    private fun match(
        nextId: Int = 107, corrupt: Boolean = false, partial: Boolean = false, gap: Boolean = false,
        duplicate: Boolean = false, at: Long = 21_416, first: Int = 55,
    ): Long? {
        val source = HlsLiveOverlap()
        val from = list()
        source.applied(from)
        assertNull(source.begin(uri(55),part(55).size.toLong()))
        source.timeShifted()
        for (i in first..69) record(source,i,part(if (duplicate && i == 58) 57 else i))
        val proof = source.capture(from,at) ?: return null
        val destination = HlsLiveOverlap()
        val to = list(100,10,5,if (gap) "#EXT-X-GAP\n" else "")
        destination.applied(to)
        destination.expect(proof)
        val grouped = (55..59).map { part(it) }.reduce { a,b -> a+b }
        if (corrupt) grouped[grouped.lastIndex-2]++
        if (gap || at == 15000L) assertNull(destination.begin(uri(nextId), grouped.size.toLong()))
        else record(destination,nextId,grouped,partial)
        return proof.destination(to.mediaPlaylist,from.mediaPlaylist,at)
    }
    @Test fun sameBytesAcrossGroupBoundariesMapTheExactOffset() {
        assertEquals(111_416L,match())
    }
    @Test fun evenOneChangedByteInTheLastPartInvalidatesTheCut() { assertNull(match(corrupt=true)) }
    @Test fun partialBodyHasNoVote() { assertNull(match(partial=true)) }
    @Test fun publishedTailMustSurviveTheNextLoad() { assertNull(match(nextId=109)) }
    @Test fun refuseGapsAndRepeatedScenes() {
        assertNull(match(gap=true))
        assertNull(match(duplicate=true))
    }
    @Test fun suffixWithCompleteContextIsAnchoredFromTheEndOfTheBlock() {
        assertEquals(114_416L,match(at=24_416,first=56))
        assertNull(match(at=24_416,first=56,corrupt=true))
        assertNull(match(at=24_416,first=56,partial=true))
    }

    @Test fun refreshDuringSlowSecondResponseCanRecoverBeforeExhaustion() {
        window = window!!.copy(live=window!!.live!!.copy(targetUs=15000000))
        server.enqueue(miss())
        server.enqueue(miss().setHeadersDelay(3700,TimeUnit.MILLISECONDS))
        server.enqueue(MockResponse().setBody("original"))
        val result = worker.submit<String> { load() }
        repeat(2) { assertNotNull(server.takeRequest(4,TimeUnit.SECONDS)) }
        advance()
        assertEquals("original",result.get(7,TimeUnit.SECONDS))
        assertEquals(3,server.requestCount)
    }

    @Test fun explicitPauseCancelsASlowSecondResponse() {
        window = window!!.copy(live=window!!.live!!.copy(targetUs=15000000))
        server.enqueue(miss())
        server.enqueue(miss().setHeadersDelay(4,TimeUnit.SECONDS))
        val result = worker.submit<String> { load() }
        repeat(2) { assertNotNull(server.takeRequest(4,TimeUnit.SECONDS)) }
        repair.invalidate()
        assertEquals("404",result.get(2,TimeUnit.SECONDS))
        assertEquals(2,server.requestCount)
    }

    private fun firstOpen(deliver: (HlsLiveOverlap, HlsManifest) -> Unit): Long? {
        val source = HlsLiveOverlap()
        val from = list()
        source.applied(from)
        source.timeShifted()
        for (i in 55..59) record(source, i, part(i))
        val proof = checkNotNull(source.capture(from, 21_416))
        val target = HlsLiveOverlap()
        val to = list(100, 10, 5)
        val bytes = (55..59).map { part(it) }.reduce { a, b -> a + b }
        val url = uri(107)
        target.expect(proof)
        val started = CountDownLatch(1)
        val read = worker.submit<Boolean> {
            started.countDown()
            val reader = target.begin(url, bytes.size.toLong()) ?: return@submit false
            reader.read(bytes, 0, bytes.size)
            true
        }
        assertTrue(started.await(2, TimeUnit.SECONDS))
        deliver(target, to)
        read.get(2, TimeUnit.SECONDS)
        return proof.destination(to.mediaPlaylist, from.mediaPlaylist, 21_416)
    }

    @Test fun firstTransportCanOpenBeforeTheInitialTimeline() {
        assertEquals(111_416L, firstOpen { target, to ->
            Thread.sleep(10)
            target.applied(to)
        })
    }

    @Test fun noInitialTimelineFallsBackWithoutProvingACut() {
        assertNull(firstOpen { _, _ -> })
    }

    @Test fun withdrawnHandoffCannotClaimALateTimeline() {
        assertNull(firstOpen { target, to ->
            target.expect(null)
            target.applied(to)
        })
    }

    @Test fun missingContextAtStartIsInsufficient() { assertNull(match(at=15000)) }
}
