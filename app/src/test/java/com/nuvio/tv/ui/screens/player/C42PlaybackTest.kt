package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class C42PlaybackTest {
    private val fixture = PlaybackRedirectTest()
    private val root = "https://example.org/path/main.m3u8".toHttpUrl()
    @Before fun before() = fixture.installUriFixture()
    @After fun after() = fixture.removeUriFixture()

    // The host Android stub returns false for TextUtils.isEmpty(null).
    // Declare CODECS as in C40. The real parser also sees playlists without
    // CODECS in the loopback HTTPS test with the Android runtime classes.
    private fun child(path: String, extra: String = ""): String? {
        val text = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=123456,CODECS=\"avc1.42e01e,mp4a.40.2\"\n$path\n$extra"
        val m = HlsPlaylistParser().parse(Uri.parse(root.toString()), text.byteInputStream())
        return HlsSceneProbe.singleChild(root,m as HlsMultivariantPlaylist)?.toString()
    }

    @Test fun oneSameOriginMediaPlaylistIsAllowed() {
        assertEquals("https://example.org/path/only.m3u8",child("only.m3u8"))
    }

    @Test fun noAdaptiveGuessOrRecursiveMaster() {
        assertNull(child("a.m3u8","#EXT-X-STREAM-INF:BANDWIDTH=234567,CODECS=\"avc1.42e01e,mp4a.40.2\"\nb.m3u8\n"))
        assertNull(child("main.m3u8"))
        assertNull(child("not-playlist.ts"))
    }

    @Test fun masterCannotChangeAuthorityOrDiscloseParameters() {
        for (path in listOf("http://example.org/a.m3u8","https://other.invalid/a.m3u8",
            "https://example.org:444/a.m3u8","https://user@example.org/a.m3u8",
            "a.m3u8?private=1","a.m3u8#f")) assertNull(path,child(path))
    }

    @Test fun reserveMustFitTheOriginalBudget() {
        assertTrue(HlsSceneProbe.canCommit(2600,1000))
        assertTrue(HlsSceneProbe.canCommit(2600,1800))
        for (now in listOf(-1L,999L,1801L,2599L,2600L,2700L))
            assertFalse(HlsSceneProbe.canCommit(2600,now))
        assertEquals(1600L,HlsSceneProbe.MAX_MS)
        assertEquals(12,HlsSceneProbe.MAX_CALLS)
        assertEquals(2097152,HlsSceneProbe.MAX_BYTES)
    }

    private fun replay(cut: Boolean = false): HlsMediaPlaylist {
        val text = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:15\n")
            repeat(5) {
                if (cut && it==3) append("#EXT-X-DISCONTINUITY\n")
                append("#EXTINF:15,\n$it.ts\n")
            }
        }
        return HlsPlaylistParser().parse(Uri.parse(root.toString()), text.byteInputStream()) as HlsMediaPlaylist
    }

    @Test fun partialSkipStaysInsideTheKnownBodyAndLeavesFullMargin() {
        val p = replay()
        // 75 s window, verified body [30,45), 31.5 s reserve. The last
        // second of the previously watched part remains for the user.
        assertEquals(43500L,HlsLiveOverlap.safeReplayPoint(p,30000000,44500000))
        assertEquals(41000L,HlsLiveOverlap.safeReplayPoint(p,30000000,41000999))
        assertTrue(HlsLiveOverlap.safeTail(p,43500000))
        assertFalse(HlsLiveOverlap.safeTail(p,43501000))
    }

    @Test fun neverProjectARepeatIntoAnUnverifiedNeighbor() {
        val p = replay()
        assertNull(HlsLiveOverlap.safeReplayPoint(p,45000000,46000000))
        assertNull(HlsLiveOverlap.safeReplayPoint(p,30000000,45000000))
        assertNull(HlsLiveOverlap.safeReplayPoint(p,30000000,29000000))
        assertNull(HlsLiveOverlap.safeReplayPoint(p,30001000,41000000))
        assertNull(HlsLiveOverlap.safeReplayPoint(replay(true),30000000,41000000))
    }

    @Test fun aChangedDigestCannotArmTheCheckedSwitch() {
        val id = RepairSegment("source",5,0,15000000)
        val part = HlsLiveOverlap.Part(id,188,ByteArray(32))
        val old = HlsSceneAudit.Origin(part,0,null)
        val ev = HlsSceneAudit.Evidence(old,emptyList(),3000000,null,0..4)
        val changed = part.copy(hash=ByteArray(32) { 1 })
        assertFalse(HlsReverseOverlap(changed,0,null).suggest(ev,1600))
        assertFalse(HlsReverseOverlap(part,0,5000).suggest(ev,1600))
        assertTrue(HlsReverseOverlap(part,1,null).suggest(ev,1600))
    }

    @Test fun expiredBeforeFirstReadDoesNotClaimOrMoveThePlayer() {
        val p = replay()
        val part = HlsLiveOverlap.Part(RepairSegment("source",5,0,30000000),188,ByteArray(32))
        val ev = HlsSceneAudit.Evidence(HlsSceneAudit.Origin(part,0,null),
            p.segments.indices.map { HlsLiveOverlap.identity(p,it) },p.targetDurationUs,null,0..1)
        val reader = HlsReverseOverlap(part,0,null) { 1600L }
        reader.manualStart = HlsProofStart()
        assertTrue(reader.suggest(ev,1600))
        assertNull(reader.firstReadUs(p))
        assertEquals("EXPIRED_BEFORE_OPEN",reader.admission)
        assertFalse(reader.claimed)
        assertNull(reader.resolveUs(p,30000000))
    }
}
