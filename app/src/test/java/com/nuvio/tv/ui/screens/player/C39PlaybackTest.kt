package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import com.nuvio.tv.domain.model.Stream
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class C39PlaybackTest {
    private val fixture = PlaybackRedirectTest()
    @Before fun before() = fixture.installUriFixture()
    @After fun after() = fixture.removeUriFixture()

    private val root = "https://example.org/"
    private fun manifest(step: Int, clock: String?, change: String = ""): HlsManifest {
        val url = "${root}$step.m3u8"
        val body = buildString {
            append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${step*3}\n")
            if (clock != null) append("#EXT-X-PROGRAM-DATE-TIME:2026-01-01T00:00:${clock}Z\n")
            repeat(10) {
                if (it == 4 && change == "gap") append("#EXT-X-GAP\n")
                if (it == 4 && change == "cut") append("#EXT-X-DISCONTINUITY\n")
                val name = if (it == 4 && change == "stale") "new" else it.toString()
                append("#EXTINF:${if (step==1) "3.003" else "15.015"},\n$step/$name.ts\n")
            }
        }
        val p = HlsPlaylistParser().parse(Uri.parse(url), body.byteInputStream()) as HlsMediaPlaylist
        return HlsManifest::class.java.declaredConstructors.single().apply { isAccessible = true }
            .newInstance(HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(url),p) as HlsManifest
    }

    private fun inverse(change: String = "", at: Long = 6271): Long? {
        val source = manifest(5,"09.009")
        val clock = when (change) {
            "shift" -> "03.003"
            "ambiguous" -> null
            else -> "00.000"
        }
        val target = manifest(1,clock,if (change=="stale") "" else change)
        val parts = (3..7).map { i -> ByteArray(188*i) { if (it%188==0) 0x47 else i.toByte() } }
        val whole = parts.reduce(ByteArray::plus)
        val previous = HlsLiveOverlap().apply { observeLive(); applied(source) }
        checkNotNull(previous.begin("${root}5/0.ts", whole.size.toLong())).read(whole,0,whole.size)
        val proof = checkNotNull(previous.capture(source,at,passive=true))
        val next = HlsLiveOverlap().apply { observeLive(); expect(proof); preview(target) }
        var signals = 0
        proof.onMatch = { signals++ }
        for (i in 3..7) {
            val bytes = parts[i-3]
            if (i==4 && change=="corrupt") bytes[17]++
            if (i==4 && change=="cancel") next.expect(null)
            if (i==4 && change=="missing") continue
            val reader = next.begin("${root}1/$i.ts",bytes.size.toLong()) ?: continue
            reader.read(bytes,0,111)
            reader.read(bytes,111,bytes.size-111-(if (i==4 && change=="partial") 1 else 0))
            reader.closed()
            if (i<7) assertNull(proof.destination(target.mediaPlaylist,source.mediaPlaylist,at))
        }
        val applied = if (change=="stale") manifest(1,clock,change) else target
        next.applied(applied)
        assertFalse(proof.startup.defer(1))
        if (change.isEmpty() && at==6271L) assertEquals(1,signals)
        val handoff = HlsSourceHandoff::class.java.declaredConstructors.single { it.parameterCount == 5 }
            .apply { isAccessible=true }.newInstance(at,source.mediaPlaylist,true,false,proof) as HlsSourceHandoff
        assertNull(handoff.verified(at+1,applied.mediaPlaylist))
        val verified = handoff.verified(at,applied.mediaPlaylist)
        assertEquals(verified, handoff.decide(at,applied.mediaPlaylist,21021).target)
        return verified
    }

    @Test fun inverseUsesOnlyCompleteOrderedBytes() {
        assertEquals(15280L, inverse())
        for (bad in listOf("corrupt","missing","partial","cancel","stale","gap","cut","shift","ambiguous"))
            assertNull(bad, inverse(bad))
    }

    @Test fun inverseRespectsTailToTheMillisecond() {
        assertEquals(22530L,inverse(at=13521))
        assertNull(inverse(at=13522))
    }

    @Test fun lastSegmentReportsInsufficientMargin() {
        val p = manifest(1,null).mediaPlaylist
        val h = HlsSourceHandoff::class.java.declaredConstructors.single { it.parameterCount==5 }
            .apply { isAccessible=true }.newInstance(28000L,p,true,false,null) as HlsSourceHandoff
        assertNull(h.verified(28000,p))
        assertEquals(HlsSourceHandoff.Reason.SHORT_TAIL,h.decide(28000,p,21021).reason)
    }

    @Test fun reverseWaitIsBoundedAndNeverRestarts() {
        val start = HlsProofStart(800,400)
        val watch = checkNotNull(start.watch())
        assertTrue(start.defer(1000))
        for (t in listOf(1250L,1500L,1750L)) {
            watch.bytes += 65536
            assertTrue(start.defer(t))
        }
        assertFalse(start.defer(1800))
        assertNull(start.watch())
        val stopped = HlsProofStart(800,400)
        checkNotNull(stopped.watch())
        assertTrue(stopped.defer(1000))
        assertFalse(stopped.defer(1400))
        val idle = HlsProofStart(800,400)
        assertFalse(idle.defer(1))
        assertNull(idle.watch())
    }

    @Test fun onlyHealthyLiveChangeNeedsConfirmation() {
        val target = Stream("B",null,null,"https://example.org/b",null,null,null,null,null,"Fixture",null)
        val playing = PlayerUiState(currentStreamUrl="https://example.org/a",isLive=true,isPlaying=true,isBuffering=false)
        assertTrue(playing.confirmLiveChange(target))
        for (state in listOf(playing.copy(isLive=false),playing.copy(isPlaying=false),
            playing.copy(isBuffering=true),playing.copy(error="failed"),playing.copy(currentStreamUrl=target.url)))
            assertFalse(state.confirmLiveChange(target))
    }
}
