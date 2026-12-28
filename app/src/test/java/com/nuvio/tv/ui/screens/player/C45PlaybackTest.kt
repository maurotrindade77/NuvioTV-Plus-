package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class C45PlaybackTest {
    private val uri = PlaybackRedirectTest()
    private val media = C40PlaybackTest()
    private val root = "https://example.org/live.m3u8"

    @Before fun before() = uri.installUriFixture()
    @After fun after() = uri.removeUriFixture()

    private fun window(step: Int, count: Int): HlsManifest {
        val text = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:${3 * step}\n#EXT-X-MEDIA-SEQUENCE:0\n")
            repeat(count) { append("#EXTINF:${3 * step},\n$it.ts\n") }
        }
        val p = HlsPlaylistParser().parse(Uri.parse(root), text.byteInputStream()) as HlsMediaPlaylist
        return HlsManifest::class.java.declaredConstructors.single().apply { isAccessible = true }
            .newInstance(HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(root),p) as HlsManifest
    }

    private fun block(i: Int) = (i..i+4).map(media::clip).reduce(ByteArray::plus)

    private fun HlsLiveOverlap.feed(i: Int, bytes: ByteArray, short: Boolean = false) {
        val reader = checkNotNull(begin("https://example.org/$i.ts",bytes.size.toLong()))
        reader.read(bytes,0,51)
        reader.read(bytes,51,bytes.size - if (short) 52 else 51)
        reader.closed()
    }

    @Test fun twoMissingPartsRequireAnAnchoredIntactTrioAndSufficientTail() {
        for (mode in listOf("ok","clock","prev","scene","next","short","noContext","edge","duplicate")) {
            val old = window(1,20)
            val a = HlsLiveOverlap().apply { observeLive(); applied(old) }
            for (i in (if (mode=="noContext") 8 else 7)..14)
                a.feed(i,media.clip(if (mode=="duplicate" && i==14) 7 else i))
            val proof = checkNotNull(a.capture(old,24_250,false))
            val m = window(5,if (mode=="edge") 3 else 6)
            val b = HlsLiveOverlap().apply { observeLive(); applied(m); expect(proof) }
            val data = block(5)
            val flip = listOf("prev","scene","next").indexOf(mode)
            if (flip >= 0) data[(flip+2)*1504+200]++
            if (mode=="clock") media.clip(3).copyInto(data)
            b.feed(1,data,mode=="short")
            val dest = proof.destination(m.mediaPlaylist,old.mediaPlaylist,24_250)
            if (mode=="ok") {
                assertEquals(24_250L,dest)
                assertEquals("VERIFIED",proof.suffixState)
            } else assertNull(mode,dest)
        }
    }

    @Test fun manualSkipInsideBlockRequiresAllNeighboursAndACompleteRemainingWindow() {
        for (mode in listOf("ok","missing","clock","different","auto")) {
            val old = window(1,20)
            val a = HlsLiveOverlap().apply { observeLive(); applied(old) }
            for (i in 7..9) a.feed(i,media.clip(i))
            val proof = checkNotNull(a.capture(old,24_250,true))
            if (mode!="auto") proof.reverse!!.manualStart = proof.startup
            val m = window(5,4)
            val b = HlsLiveOverlap().apply { observeLive(); applied(m); expect(proof) }
            b.feed(0,block(0))
            b.expect(null)
            b.feed(1,block(5).also {
                if (mode=="clock") media.clip(3).copyInto(it)
                if (mode=="different") it[it.lastIndex]++
            })
            if (mode!="missing") b.feed(2,block(10))
            b.feed(3,block(15))
            val target = b.replayTarget(proof,old.mediaPlaylist,24_250,m.mediaPlaylist,5000)
            if (mode=="ok") assertEquals(24_250L,target) else assertNull(mode,target)
            assertNull(proof.destination(m.mediaPlaylist,old.mediaPlaylist,24_250))
        }
    }

    @Test fun boundedThirdPrefixExcludesTheLastAlternativeButNeverADuplicate() {
        val p = window(1,20).mediaPlaylist
        val data = block(0)
        val part = HlsLiveOverlap.Part(RepairSegment("old",9,0,15_000_000),data.size.toLong(),
            java.security.MessageDigest.getInstance("SHA-256").digest(data),0L)
        val origin = HlsSceneAudit.Origin(part,1_000_000,null)
        for (dup in listOf(false,true)) {
            var count = 0
            val result = HlsSceneAudit.check(origin,p,0,{true}) { id,_ ->
                count++
                val n = id.sequence.toInt()
                media.clip(if (dup && n>=15) n-15 else n)
            }
            assertEquals(if (dup) HlsSceneAudit.Status.AMBIGUOUS else HlsSceneAudit.Status.UNIQUE,result.status)
            assertTrue(count <= 9)
        }
    }

    @Test fun serverWaitIsAMinimumAndLongDeadlinesMoveToTheController() {
        assertEquals(3000,rewindGatewayDelay(3000,1,0))
        assertEquals(3000,rewindGatewayDelay(3000,2,1000))
        assertEquals(1000,rewindGatewayDelay(500,2,1000))
        assertEquals(C.TIME_UNSET,rewindGatewayDelay(3000,3,2000))
        assertEquals(C.TIME_UNSET,rewindGatewayDelay(6000,1,0))
        assertEquals(C.TIME_UNSET,rewindGatewayDelay(3000,1,C.TIME_UNSET))
        assertEquals(4000,rewindGatewayDelay(null,5,4000))
        assertEquals(5000,rewindGatewayDelay(0,6,5000))
    }

    @Test fun rewindScopeEndsWithProgressCancellationTimeoutOrNewGeneration() {
        val r = VodReadProgress()
        r.markRewind(true,100)
        assertTrue(r.rewindPending(30_099))
        assertFalse(r.rewindPending(30_100))
        assertFalse(VodReadProgress().rewindPending(101))
        r.markRewind(false,102)
        assertFalse(r.rewindPending(103))
    }

    @Test fun firstVideoSampleDoesNotTurnAPrerollOrACallbackIntoDisplayTime() {
        val f = SwitchFrameSample()
        f.record(1)
        f.reset(100)
        f.record(111)
        f.record(222)
        assertNull(f.sample(120,99,115,0))
        val line = checkNotNull(f.sample(150,105,125,2))
        assertTrue("ptsUs=111 " in line && "lagMs=20 " in line && "drops=2 " in line)
        assertNull(f.sample(200,150,175,3))
    }
}
