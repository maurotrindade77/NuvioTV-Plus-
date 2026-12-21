package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class C27PlaybackTest {
    private val fixture = PlaybackRedirectTest()
    private val server = MockWebServer()
    private val budget = HlsRepairBudget()
    private val waiting = CountDownLatch(1)
    private val pool = Executors.newSingleThreadExecutor()
    private val actions = mutableListOf<String>()
    private val playlist get() = server.url("/list.m3u8").toString()
    private val uri get() = server.url("/75.ts").toString()
    private fun now() = System.nanoTime()/1_000_000
    private var live = false
    private var advance = false
    private var discontinuity = false
    private var reserve = 18000L
    private val repair = HlsSegmentRepair(budget, { url ->
        val third = server.requestCount >= 3
        val segment = RepairSegment(playlist,15,if (third && discontinuity) 1 else 0,15015000,url)
        val publication = if (!live) null else LivePublication(
            if (third && advance) 20 else 19, 225225000, 15000000)
        RepairWindow(segment,reserve,reserve,1f,400,20000,publication)
    }, { event,_ ->
        actions += event
        if (event == "server_wait") waiting.countDown()
    }, ::now)

    @Before fun start() {
        fixture.installUriFixture()
        server.start(InetAddress.getByName("127.0.0.1"), 0)
    }
    @After fun stop() {
        repair.invalidate()
        pool.shutdownNow()
        server.shutdown()
        fixture.removeUriFixture()
    }
    private fun miss(wait: String? = null) = MockResponse().setResponseCode(404)
        .setHeader("Cache-Control","no-store").apply { if(wait!=null) setHeader("Retry-After",wait) }
    private fun queue(third: MockResponse, last: MockResponse=MockResponse().setBody("segment-75")) {
        server.enqueue(miss())
        server.enqueue(miss("1"))
        server.enqueue(third)
        server.enqueue(last)
    }

    private var failure: InvalidResponseCodeException? = null
    private fun read(): String {
        val source = PlayerPlaybackNetworking.createHttpDataSourceFactory(
            sourceUrl=playlist, hlsRepair=repair).createDataSource()
        val spec=DataSpec.Builder().setUri(Uri.parse(uri)).build()
        return try {
            source.open(spec)
            val bytes=java.io.ByteArrayOutputStream()
            val data=ByteArray(256)
            while (true) {
                val n=source.read(data,0,data.size)
                if (n<0) break
                bytes.write(data,0,n)
            }
            bytes.toString("UTF-8")
        } catch (e: InvalidResponseCodeException) {
            assertSame(spec,e.dataSpec)
            failure=e
            e.responseCode.toString()
        } finally { source.close() }
    }

    @Test fun vodWaitsForExplicitFourthThenReadsOriginalBytes() {
        queue(miss("1"))
        val time=now()
        assertEquals("segment-75",read())
        assertTrue(now()-time>=2700)
        assertEquals(4,server.requestCount)
        val requests=List(4){ server.takeRequest() }
        assertEquals(1,requests.map{it.requestLine}.distinct().size)
        assertTrue(requests.all{ it.getHeader("Range")==null })
        assertEquals("received",actions.last())
    }
    @Test fun liveRequiresAnotherPublication() {
        live=true
        advance=true
        queue(miss())
        assertEquals("segment-75",read())
        assertTrue(actions.contains("new_publication"))
    }
    @Test fun sameLiveWindowCannotJustifyAnotherRequest() {
        live=true
        queue(miss())
        assertEquals("404",read())
        assertEquals(3,server.requestCount)
    }
    @Test fun changedSegmentEvenWithNewPublicationIsRejected() {
        live=true
        advance=true
        discontinuity=true
        queue(miss("1"))
        assertEquals("404",read())
        assertEquals(3,server.requestCount)
    }
    @Test fun stale404IsNeverEvidence() {
        queue(miss("1").setHeader("Age","7"))
        assertEquals("404",read())
        assertEquals(3,server.requestCount)
    }
    @Test fun conflictingServerDelaysCannotSelectAFourthAttempt() {
        queue(miss("1").addHeader("Retry-After","2"))
        assertEquals("404",read())
        assertEquals(3,server.requestCount)
    }
    @Test fun fourthMissEndsEvenWithNewInstruction() {
        queue(miss("1"),miss("8"))
        assertEquals("404",read())
        assertEquals(4,server.requestCount)
        val error=checkNotNull(failure)
        assertTrue(checkNotNull(budget.remaining(error,now()+3000)) in 4000L..5000L)
        assertEquals(0L,budget.remaining(error,now()+9000))
        assertNull(HlsRepairBudget().remaining(error,now()))
    }
    @Test fun lateLongInstructionKeepsOriginalDeadline() {
        queue(miss("30"))
        assertEquals("404",read())
        assertTrue(checkNotNull(budget.remaining(checkNotNull(failure),now()+7877)) in 21000L..22123L)
        assertEquals(3,server.requestCount)
    }
    @Test fun insufficientRemainingReserveCannotAuthorizeFourth() {
        reserve=7000
        queue(miss("4"))
        assertEquals("404",read())
        assertEquals(3,server.requestCount)
    }
    @Test fun cancelledWaitCannotOpenAgain() {
        queue(miss("3"))
        val result=pool.submit<String>{ read() }
        assertTrue(waiting.await(6,TimeUnit.SECONDS))
        repair.invalidate()
        assertEquals("404",result.get(2,TimeUnit.SECONDS))
        assertEquals(3,server.requestCount)
    }
    @Test fun aSlowActiveReaderCanFinishBeforeAdmission() {
        val start=HlsProofStart()
        val read=checkNotNull(start.watch())
        assertTrue(start.defer(100))
        read.bytes=510000
        assertTrue(start.defer(1800))
        read.bytes=1020000
        assertTrue(start.defer(3550))
        start.release()
        assertFalse(start.defer(3600))
        assertNull(start.watch())
    }
    @Test fun noReaderOrAbandonedReadDoesNotDelayStart() {
        val plain=HlsProofStart()
        assertFalse(plain.defer(0))
        assertNull(plain.watch())
        val interrupted=HlsProofStart()
        val reader=checkNotNull(interrupted.watch())
        assertTrue(interrupted.defer(0))
        reader.finished=true
        assertFalse(interrupted.defer(1))
    }
    @Test fun noProgressOrContinuousTrickleCannotHoldAPlayer() {
        val idle=HlsProofStart()
        idle.watch()
        assertTrue(idle.defer(0))
        assertFalse(idle.defer(2050))
        val busy=HlsProofStart()
        val active=checkNotNull(busy.watch())
        for (i in 0..4) {
            active.bytes+=100000L
            assertTrue(busy.defer(1000L*i))
        }
        assertFalse(busy.defer(4200))
        assertNull(busy.watch())
    }
}
