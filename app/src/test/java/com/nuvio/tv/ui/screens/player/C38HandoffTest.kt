package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import com.nuvio.tv.domain.model.Stream
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class C38HandoffTest {
    private val fixture = PlaybackRedirectTest()
    @Before fun before() = fixture.installUriFixture()
    @After fun after() = fixture.removeUriFixture()

    private fun playlist(first:Int, step:Int, count:Int, stem:String, stamp:String?=null) =
        HlsPlaylistParser().parse(Uri.parse("https://example.org/playlist.m3u8"), buildString {
            append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${step*3}\n#EXT-X-MEDIA-SEQUENCE:${first/step}\n")
            if (stamp!=null) append("#EXT-X-PROGRAM-DATE-TIME:2026-12-22T12:00:$stamp+00:00\n")
            repeat(count) {
                append("#EXTINF:${if(step==1) "3.003" else "15.015"},\n/$stem/${first+step*it}.ts\n")
            }
        }.byteInputStream()) as HlsMediaPlaylist

    private fun from(p:HlsMediaPlaylist, at:Long, default:Long) =
        HlsSourceHandoff::class.java.declaredConstructors.single { it.parameterCount==5 }.apply {
            isAccessible=true
        }.newInstance(at,p,HlsSourceHandoff.followsLive(at,default,p.targetDurationUs,false),false,null)
            as HlsSourceHandoff

    @Test fun sameClockAndSequenceDifferentMediaCannotProveContinuity() {
        val a=playlist(52,1,20,"a","00.000")
        val b=playlist(52,1,20,"b","00.000")
        val h=from(a,51000,51051)
        assertNull(h.verified(51000,b))
        assertEquals(HlsSourceHandoff.Reason.LIVE_UNMATCHED,h.decide(51000,b,51051).reason)
        assertEquals(51000L,h.verified(51000,a))
    }

    @Test fun characterizeEarlyAndReadyWithIdenticalSegments() {
        val a=playlist(52,1,20,"a")
        val b=playlist(52,1,20,"a")
        for (left in listOf(2999L,3000L,3001L,5060L,7499L,7500L,7501L)) {
            val at=60060L-left
            val h=from(a,at,51051L)
            assertEquals(left>=7500,h.verified(at,b)!=null)
            assertEquals(left>=7500,h.decide(at,b,51051L).target!=null)
        }
    }

    @Test fun reverseAndMissingManifestAreSeparate() {
        val b=playlist(20,5,10,"s/5/1")
        val a=playlist(52,1,20,"s/1/0")
        val h=from(b,111223,105105)
        assertNull(h.decide(111223,a,51051).target)
        val absent=h.decide(111223,null,51051)
        assertEquals(HlsSourceHandoff.Reason.NO_PLAYLIST,absent.reason)
        assertNull(absent.target)
        assertEquals(HlsSourceHandoff.Basis.DEFAULT, absent.basis)
        assertEquals(5000L, h.decide(5000,null).target)
        val finite=playlist(52,1,20,"a").copyWithEndTag()
        assertEquals(111223L,h.decide(111223,finite).target)
    }

    private fun manifest(p:HlsMediaPlaylist):HlsManifest =
        HlsManifest::class.java.declaredConstructors.single().apply { isAccessible=true }
            .newInstance(HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(p.baseUri),p) as HlsManifest

    // O relógio do gerador só aparece na asserção. As entradas são remessas sintéticas
    // de 188 bytes, sem decodificação. Usa a observação passiva.
    private fun bridge(at:Long, first:Int, block:Int, variant:String="valid"):Long? {
        val a=manifest(playlist(52,1,20,"a"))
        val b=manifest(playlist(first,5,10,"b"))
        val capture=HlsLiveOverlap()
        capture.applied(a)
        if (variant!="off") capture.observeLive()
        fun bytes(i:Int)=ByteArray(188*(i-48)) { if (it%188==0) 0x47 else i.toByte() }
        for (i in 67..71) {
            val packet=bytes(i)
            capture.begin("https://example.org/a/$i.ts",packet.size.toLong())?.read(packet,0,packet.size)
        }
        val proof=capture.capture(a,at,passive=true) ?: return null
        assertFalse(proof.startup.defer(1L))
        val input=HlsLiveOverlap()
        input.expect(proof)
        input.preview(b)
        val body=(block..block+4).map(::bytes).reduce(ByteArray::plus)
        if(variant=="changed") body[body.lastIndex-133]++
        if(variant=="cancelled") input.expect(null)
        val n=if(variant=="short") body.size-1 else body.size
        input.begin("https://example.org/b/$block.ts",body.size.toLong())?.read(body,0,n)
        val applied=if (variant=="stale") manifest(playlist(first,5,10,"other")) else b
        input.applied(applied)
        val h=HlsSourceHandoff::class.java.declaredConstructors.single { it.parameterCount==5 }
            .apply { isAccessible=true }.newInstance(at,a.mediaPlaylist,true,false,proof) as HlsSourceHandoff
        return h.verified(at,applied.mediaPlaylist)
    }

    @Test fun isolateGroupingAndPublishedTailWithRecordedC37Positions() {
        // Positions requested in the 12 C37 joint-healthy runs, ACCA and CAAC.
        val positions=listOf(51107L,51327L,51061L,51220L,51062L,51739L,
            51245L,51171L,50996L,51213L,51281L,51041L)
        assertEquals(12,positions.size)
        for (at in positions) {
            assertNull(bridge(at,20,65)) // B original
            assertNull(bridge(at,30,65)) // mais margem, mesmo corte
            assertNull(bridge(at,22,67)) // grupo completo, margem curta
            assertEquals(at+(52L-32L)*3003L,bridge(at,32,67))
            for (problem in listOf("off","changed","cancelled","short","stale"))
                assertNull(bridge(at,32,67,problem))
        }
    }

    @Test fun returnRequiresUniqueCurrentOfferAndSameChannelAndProfile() {
        val a = Stream("A",null,null,"https://example.org/a",null,null,null,null,null,"Fixture",null,
            addonSourceKey = "first")
        val state = PlayerUiState(selectorProfile = 8, currentVideoId = "channel", playingOrigin = "first",
            currentStreamUrl = a.url, sourceAllStreams = listOf(a))
        val offer = LiveSourceReturn(state)
        assertNull(offer.resolve(state))
        val b = state.copy(currentStreamUrl = "https://example.org/b")
        assertSame(a, offer.resolve(b))
        assertNull(offer.resolve(b.copy(sourceAllStreams = emptyList())))
        assertNull(offer.resolve(b.copy(sourceAllStreams = listOf(a,a))))
        assertNull(offer.resolve(b.copy(sourceAllStreams = listOf(a.copy(addonSourceKey = "other")))))
        assertNull(offer.resolve(b.copy(currentVideoId = "different")))
        assertNull(offer.resolve(b.copy(selectorProfile = 9)))
    }
}
