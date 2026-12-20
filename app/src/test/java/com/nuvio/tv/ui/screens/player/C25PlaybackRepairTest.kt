package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.*

class C25PlaybackRepairTest {
    private val fixture = PlaybackRedirectTest()
    private val server = MockWebServer()
    private val budget = HlsRepairBudget()
    private val pool = Executors.newSingleThreadExecutor()
    private val scheduled = CountDownLatch(1)
    private val healthy = RepairWindow(RepairSegment("list",55,0,3_003_000),14636,14636,1f,500,20000)
    @Volatile private var window: RepairWindow? = healthy
    private val fix = HlsSegmentRepair(budget,{ window },{ result, _ ->
        if (result == "scheduled") scheduled.countDown()
    }) { System.nanoTime()/1_000_000 }
    private val entry get() = server.url("/index.m3u8").toString()
    private val uri get() = server.url("/a.ts").toString()

    @Before fun setup() {
        fixture.installUriFixture()
        server.start(InetAddress.getByName("127.0.0.1"),0)
    }
    @After fun stop() {
        fix.invalidate()
        pool.shutdownNow()
        server.shutdown()
        fixture.removeUriFixture()
    }
    private fun miss() = MockResponse().setResponseCode(404).setHeader("Cache-Control","no-store")
    private fun read(at: Long = 0, flags: Int = 0, target: String = uri): String {
        val upstream = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=entry,hlsRepair=fix)
        val ds = HlsParameterSetInitDataSource.Factory(upstream).createDataSource()
        val spec = DataSpec.Builder().setUri(Uri.parse(target)).setPosition(at).setFlags(flags).build()
        return try {
            ds.open(spec)
            val bytes = java.io.ByteArrayOutputStream()
            val tmp = ByteArray(128)
            while (true) {
                val n = ds.read(tmp,0,tmp.size)
                if (n<0) break
                bytes.write(tmp,0,n)
            }
            bytes.toString("UTF-8")
        } catch (e: InvalidResponseCodeException) {
            val action = PlayerLoadErrorHandlingPolicy().getRetryDelayMsFor(
                LoadErrorInfo(LoadEventInfo(1L,spec,0L),MediaLoadData(C.DATA_TYPE_MEDIA),e,2))
            Assert.assertEquals(C.TIME_UNSET,action)
            e.responseCode.toString()
        } finally { ds.close() }
    }
    @Test fun recoversOnceAndReusesTheExactRequest() {
        server.enqueue(miss())
        server.enqueue(MockResponse().setBody("next-picture"))
        Assert.assertEquals("next-picture",read())
        Assert.assertEquals(2,server.requestCount)
        val a=server.takeRequest()
        val b=server.takeRequest()
        Assert.assertEquals(a.requestLine,b.requestLine)
        Assert.assertNull(b.getHeader("Range"))
        Assert.assertEquals(a.getHeader("User-Agent"),b.getHeader("User-Agent"))
    }
    @Test fun unavailableAndFreshTaskCannotReplenishBudget() {
        repeat(4) { server.enqueue(miss()) }
        Assert.assertEquals("404",read())
        Assert.assertEquals(2,server.requestCount)
        Assert.assertEquals("404",read())
        Assert.assertEquals(3,server.requestCount)
        val b=HlsRepairBudget()
        Assert.assertTrue(b.claim(healthy.segment,0))
        Assert.assertFalse(b.claim(healthy.segment,20000))
        Assert.assertTrue(b.claim(healthy.segment.copy(sequence=56),20000))
    }
    @Test fun invalidationSurvivesImmediateResume() {
        server.enqueue(miss())
        server.enqueue(MockResponse().setBody("stale"))
        val result=pool.submit<String>{ read() }
        Assert.assertTrue(scheduled.await(5,TimeUnit.SECONDS))
        fix.invalidate()
        fix.invalidate()
        Assert.assertEquals("404",result.get(5,TimeUnit.SECONDS))
        Assert.assertEquals(1,server.requestCount)
    }
    @Test fun cancellationDuringBodyDoesNotBecomeRetryableIo() {
        server.enqueue(miss())
        server.enqueue(MockResponse().setBody("stale").setBodyDelay(6,TimeUnit.SECONDS))
        val result=pool.submit<String>{ read() }
        repeat(2){ Assert.assertNotNull(server.takeRequest(5,TimeUnit.SECONDS)) }
        fix.invalidate()
        Assert.assertEquals("404",result.get(3,TimeUnit.SECONDS))
        Assert.assertEquals(2,server.requestCount)
    }
    @Test fun checkCurrentPlaylistAgainBeforeDispatch() {
        server.enqueue(miss())
        server.enqueue(MockResponse().setBody("expired"))
        val result=pool.submit<String>{ read() }
        Assert.assertTrue(scheduled.await(5,TimeUnit.SECONDS))
        window=healthy.copy(segment=healthy.segment.copy(discontinuity=1))
        Assert.assertEquals("404",result.get(5,TimeUnit.SECONDS))
        Assert.assertEquals(1,server.requestCount)
    }
    @Test fun noExtraRequestForShortOrUnknownReserveOrServerWait() {
        val samples=listOf(null,healthy.copy(totalMs=0),healthy.copy(aheadMs=136),
            healthy.copy(aheadMs=4500,speed=2f),healthy.copy(transferMs=0),healthy.copy(validityMs=1200))
        for (w in samples) {
            window=w
            server.enqueue(miss())
            Assert.assertEquals("404",read())
        }
        window=healthy
        listOf("Age","Retry-After").forEach {
            server.enqueue(miss().setHeader(it,"1"))
            Assert.assertEquals("404",read())
        }
        server.enqueue(miss())
        Assert.assertEquals("404",read(at=188))
        server.enqueue(miss())
        Assert.assertEquals("404",read(flags=DataSpec.FLAG_ALLOW_GZIP))
        server.enqueue(miss().setHeader("Cache-Control","max-age=60"))
        Assert.assertEquals("404",read())
        Assert.assertEquals(samples.size+5,server.requestCount)
    }
    @Test fun redirectedMissKeepsTheExistingRoutePolicy() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location","/other.ts"))
        server.enqueue(miss())
        server.enqueue(MockResponse().setBody("unexpected"))
        Assert.assertEquals("404",read())
        Assert.assertEquals(2,server.requestCount)
    }
    @Test fun secondExchangeCannotRedirectOrHideServerWait() {
        server.enqueue(miss())
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location","/other.ts"))
        server.enqueue(MockResponse().setBody("unexpected"))
        Assert.assertEquals("404",read())
        Assert.assertEquals(2,server.requestCount)
    }
    @Test fun secondResponseKeepsRetryAfter() {
        server.enqueue(miss())
        server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After","20"))
        Assert.assertEquals("503",read())
        Assert.assertEquals(2,server.requestCount)
    }
    @Test fun clearPublishedSegmentsOnly() {
        val master=HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(entry)
        fun lookup(modifier:String) : RepairSegment? {
            val text="#EXTM3U\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:54\n"+
                "#EXTINF:3,\nb.ts\n$modifier#EXTINF:3.003,\na.ts\n"
            val p=HlsPlaylistParser().parse(Uri.parse(entry),text.byteInputStream()) as HlsMediaPlaylist
            val m=HlsManifest::class.java.declaredConstructors.single().apply { isAccessible=true }.newInstance(master,p) as HlsManifest
            return m.repairSegment(uri)
        }
        Assert.assertEquals(55L,lookup("")?.sequence)
        for (tag in listOf("#EXT-X-GAP","#EXT-X-MAP:URI=\"init.mp4\"","#EXT-X-BYTERANGE:500@0",
            "#EXT-X-KEY:METHOD=AES-128,URI=\"/k\"","#EXTINF:3,\na.ts")) Assert.assertNull(tag,lookup(tag+"\n"))
    }
    @Test fun repairedLoadDoesNotPoisonTheNextTransferEstimate() {
        server.enqueue(miss())
        server.enqueue(MockResponse().setBody("ok"))
        Assert.assertEquals("ok",read())
        val spec = DataSpec.Builder().setUri(Uri.parse(uri)).build()
        Assert.assertFalse(fix.consumeRecovery(spec.withUri(Uri.parse(entry))))
        Assert.assertTrue(fix.consumeRecovery(spec))
        Assert.assertFalse(fix.consumeRecovery(spec))
    }
    @Test fun normalRefreshAllowsOnlyOneCadenceAndRespectsIntent() {
        Assert.assertTrue(HlsSourceHandoff.followsLive(51030,51051,3000000,false))
        Assert.assertFalse(HlsSourceHandoff.followsLive(51030,51051,3000000,true))
        Assert.assertFalse(HlsSourceHandoff.followsLive(18000,51051,3000000,false))
        Assert.assertFalse(HlsSourceHandoff.followsLive(51030,C.TIME_UNSET,3000000,false))
    }
    @Test fun deliberateDelaySurvivesALongerWindowWithoutRawOffsetOrLiveEdgeSeek() {
        fun list(count: Int, gap: Boolean=false): HlsMediaPlaylist {
            val body=buildString {
                append("#EXTM3U\n#EXT-X-TARGETDURATION:3\n")
                repeat(count) {
                    if (gap && it==10) append("#EXT-X-GAP\n")
                    append("#EXTINF:3.003,\n$count-$it.ts\n")
                }
            }
            return HlsPlaylistParser().parse(Uri.parse(entry),body.byteInputStream()) as HlsMediaPlaylist
        }
        val short=list(20)
        val long=list(50)
        Assert.assertEquals(105375L,HlsSourceHandoff.delayedPosition(short,long,15285))
        Assert.assertNull(HlsSourceHandoff.delayedPosition(long,short,15285))
        Assert.assertNull(HlsSourceHandoff.delayedPosition(short,long,60055))
        Assert.assertNull(HlsSourceHandoff.delayedPosition(short,list(50,true),15285))
    }
    @Test fun sharedWindowNeedsUniqueMatchingContentAndTime() {
        fun list(names:String, seq:Int, date:String=""):HlsMediaPlaylist {
            val body = "#EXTM3U\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:$seq\n"+date+
                names.map { "#EXTINF:3,\n$it.ts\n" }.joinToString("")
            return HlsPlaylistParser().parse(Uri.parse(entry),body.byteInputStream()) as HlsMediaPlaylist
        }
        val a=list("abcdef",40)
        Assert.assertEquals(3500L,HlsSourceHandoff.sharedPosition(a,list("bcdefgh",70),6500))
        Assert.assertNull(HlsSourceHandoff.sharedPosition(a,list("uvwxyz",40),6500))
        Assert.assertNull(HlsSourceHandoff.sharedPosition(a,list("bcdec",40),6500))
        Assert.assertNull(HlsSourceHandoff.sharedPosition(a,list("acfx",40),6500))
        Assert.assertNull(HlsSourceHandoff.sharedPosition(a,list("abc",40),6500))
        val date="#EXT-X-PROGRAM-DATE-TIME:2026-12-20T12:00:00.000Z\n"
        Assert.assertNull(HlsSourceHandoff.sharedPosition(list("abcdef",40,date),list("bcdefgh",70,date),6500))
    }
}
