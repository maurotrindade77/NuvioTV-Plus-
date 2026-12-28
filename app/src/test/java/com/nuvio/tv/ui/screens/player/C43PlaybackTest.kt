package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.security.MessageDigest

class C43PlaybackTest {
    private val fixture = PlaybackRedirectTest()
    @Before fun before() = fixture.installUriFixture()
    @After fun after() = fixture.removeUriFixture()
    private val media = C40PlaybackTest()
    private var time = 0L
    private val url = "https://example.org/live.m3u8"

    private fun window(first: Int = 0, step: Int = 1, rename: Int = -1, count: Int = 20, date: Boolean = false): HlsMediaPlaylist {
        val body = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:${3*step}\n#EXT-X-MEDIA-SEQUENCE:$first\n")
            if (date) append("#EXT-X-PROGRAM-DATE-TIME:2026-01-01T00:00:00.000Z\n")
            for (i in first until first+count) append("#EXTINF:${3*step},\n${if (i==rename) 100 else i}.ts\n")
        }
        return HlsPlaylistParser().parse(Uri.parse(url),body.byteInputStream()) as HlsMediaPlaylist
    }

    private fun dated(first: Int = 0, rename: Int = -1) =
        window(first,rename=rename,date=true).copyWith(1_000_000_000L + first*3_000_000L,0)
    private fun raw(i: Int) = (i..i+4).map(media::clip).reduce(ByteArray::plus)
    private fun reverse(epoch: Long? = 1_009_000_000L, manual: Boolean = true, offset: Long = 6_313_000L): HlsReverseOverlap {
        val bytes = raw(3)
        val part = HlsLiveOverlap.Part(RepairSegment("old",12,0,15_000_000),bytes.size.toLong(),
            MessageDigest.getInstance("SHA-256").digest(bytes))
        return HlsReverseOverlap(part,offset,epoch) { time }.apply {
            if (manual) manualStart = HlsProofStart()
        }
    }

    private fun load(r: HlsReverseOverlap, i: Int, at: Long, bad: Boolean = false) {
        time = at
        val p = dated()
        val bytes = media.clip(i)
        if (bad) bytes[1000]++
        val t = checkNotNull(r.begin(p,HlsLiveOverlap.identity(p,i),bytes.size.toLong(),{true},{}))
        t.update(bytes,0,bytes.size)
        t.complete()
    }

    @Test fun bothObservedCadencesVerifyOnceBeforeOutput() {
        for (trace in listOf(listOf(0L,120L,734L,1112L,1408L),listOf(0L,120L,300L,480L,611L))) {
            time = 0
            val r = reverse()
            assertEquals(9_000_000L,r.naturalReadUs(dated(),9_000_000))
            trace.forEachIndexed { index,at ->
                assertNull(r.resolveUs(dated(),0))
                load(r,index+3,at)
            }
            assertEquals(15_313_000L,r.resolveUs(dated(),0))
            assertEquals("CONFIRMED",r.admission)
            assertNull(r.resolveUs(dated(),0))
        }
    }

    @Test fun clockAndDefaultAreRequiredAndNeverMoveTheInitialRequest() {
        assertNull(reverse(null).naturalReadUs(dated(),9_000_000))
        assertNull(reverse().naturalReadUs(window(),9_000_000))
        assertNull(reverse(manual=false).naturalReadUs(dated(),9_000_000))
        assertNull(reverse().naturalReadUs(dated(),12_000_000))
        assertNull(reverse(1_012_000_000).naturalReadUs(dated(),9_000_000))
        assertNull(reverse(1_045_000_000,offset=8_000_000L).naturalReadUs(dated(),45_000_000))
    }

    @Test fun slidingPlaylistKeepsOnlyTheIdenticalGroup() {
        for (rename in listOf(-1,6)) {
            val r = reverse()
            assertNotNull(r.naturalReadUs(dated(),9_000_000))
            for (i in 3..7) load(r,i,i*100L)
            assertEquals(if (rename<0) 12_313_000L else 9L,r.resolveUs(dated(1,rename),9))
        }
    }

    @Test fun lateOrCorruptCompletionCannotResurrectPlayback() {
        for (mode in listOf("idle","limit","corrupt","cancel")) {
            time = 0
            val r = reverse()
            assertNotNull(r.naturalReadUs(dated(),9_000_000))
            for (i in 3..6) load(r,i,(i-3)*400L)
            load(r,7,if (mode=="idle") 2050L else 1700L,mode=="corrupt")
            if (mode=="limit") time = 2200
            if (mode=="cancel") r.cancel()
            assertEquals(9L,r.resolveUs(dated(),9))
            assertNull(r.admittedMs)
            assertNull(r.resolveUs(dated(),9))
        }
    }

    private fun manifest(p: HlsMediaPlaylist) = HlsManifest::class.java.declaredConstructors.single()
        .apply { isAccessible = true }.newInstance(
            HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(url),p) as HlsManifest

    private fun HlsLiveOverlap.send(index: Int, bytes: ByteArray) {
        val reader = checkNotNull(begin("https://example.org/$index.ts",bytes.size.toLong()))
        reader.read(bytes,0,347)
        reader.read(bytes,347,bytes.size-347)
        reader.closed()
    }

    @Test fun groupedMatchRetainsWholeBodyForImmediateReturn() {
        val old = manifest(window())
        val a = HlsLiveOverlap().apply { observeLive(); applied(old) }
        for (i in 0..4) a.send(i,media.clip(i))
        val proof = checkNotNull(a.capture(old,6200,true))
        val m = manifest(window(step=5,count=6))
        val b = HlsLiveOverlap().apply { observeLive(); applied(m); expect(proof) }
        b.send(0,raw(0))
        assertEquals(6200L,proof.destination(m.mediaPlaylist,old.mediaPlaylist,6200))
        val origin = checkNotNull(b.origin(m,6200))
        assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(raw(0)),origin.part.hash)
        assertEquals(0L,origin.part.pts)
    }

    @Test fun boundarySkipRequiresBothSidesAndARefreshedSafeTail() {
        for (mode in listOf("ok","badTail","badHead","missing","changed","automatic","reload")) {
            val old = manifest(window())
            val a = HlsLiveOverlap().apply { observeLive(); applied(old) }
            for (i in 8..10) a.send(i,media.clip(i))
            val proof = checkNotNull(a.capture(old,27250,true))
            if (mode!="automatic") proof.reverse!!.manualStart = proof.startup
            val m = manifest(window(step=5,count=3))
            val b = HlsLiveOverlap().apply { observeLive(); applied(m); expect(proof) }
            b.send(0,raw(0))
            b.expect(null)
            b.send(1,raw(5).also { if (mode=="badTail") it[it.lastIndex]++ })
            b.send(2,raw(10).also { if (mode=="badHead") it[1102]++ })
            fun skip(w: HlsManifest) = b.replayTarget(proof,old.mediaPlaylist,27250,w.mediaPlaylist,5000)
            assertNull(skip(m))
            val later = manifest(window(step=5,count=4,rename=if (mode=="changed") 2 else -1))
            b.applied(later)
            if (mode!="missing") b.send(3,raw(15))
            if (mode=="reload") b.send(2,raw(10))
            if (mode=="ok") assertEquals(27250L,skip(later)) else assertNull(mode,skip(later))
        }
    }
}
