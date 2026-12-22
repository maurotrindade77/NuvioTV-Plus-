package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class C32HandoffTest {
    private val uri = PlaybackRedirectTest()
    @Before fun setup() = uri.installUriFixture()
    @After fun close() = uri.removeUriFixture()

    private fun list(first: Int, step: Int = 1, stamp: String? = null, same: Boolean = false): HlsMediaPlaylist {
        val text = buildString {
            append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${step * 3}\n#EXT-X-MEDIA-SEQUENCE:${first / step}\n")
            stamp?.let { append("#EXT-X-PROGRAM-DATE-TIME:2026-01-01T00:00:$it+00:00\n") }
            repeat(if (step == 1) 20 else 10) {
                append("#EXTINF:${if (step == 1) "3.003" else "15.015"},\n")
                append(if (same) "reused.ts\n" else "$step-${first + it * step}.ts\n")
            }
        }
        return HlsPlaylistParser().parse(Uri.parse("https://example.org/feed.m3u8"),
            text.byteInputStream()) as HlsMediaPlaylist
    }

    private fun from(old: HlsMediaPlaylist, at: Long, manual: Boolean = false): HlsSourceHandoff {
        val follows = HlsSourceHandoff.followsLive(at, 51051, old.targetDurationUs, manual)
        return HlsSourceHandoff::class.java.declaredConstructors.single { it.parameterCount == 5 }
            .apply { isAccessible = true }.newInstance(at, old, follows, manual, null) as HlsSourceHandoff
    }

    @Test fun unlinkedWindowsRejectEvenWhenSyntheticSceneFits() {
        val a = list(52)
        val b = list(20, 5)
        for (x in listOf(51579L,51022L,51498L,51310L,51268L,51475L,51707L,51413L,51040L,51465L,51054L,51143L)) {
            val handoff = from(a, x)
            val d = handoff.decide(x, b, 105105)
            assertEquals(HlsSourceHandoff.Reason.LIVE_UNMATCHED, d.reason)
            assertEquals(45045L, d.marginMs)
            assertNull(d.target)
            for (n in 0..2) {
                val dest = list(20 + n * 5, 5)
                val scene = x + (32 - n * 5) * 3003L
                assertEquals(n == 2, HlsLiveOverlap.safeTail(dest, scene * 1000))
                assertNull(handoff.verified(x, dest))
            }
            assertEquals(HlsSourceHandoff.Reason.REQUEST_CHANGED, handoff.decide(x + 1, b).reason)
        }
    }

    @Test fun repeatedObjectsAndConflictingEditorialClocksNeverProveTheScene() {
        val same = list(52, same = true)
        assertNull(from(same, 51000).verified(51000, same))
        val old = list(52, stamp = "20.000")
        for (stamp in listOf("04.985","35.015")) {
            val changed = list(52, stamp = stamp)
            assertNull(from(old, 51000).verified(51000, changed))
            assertNull(from(old, 51000).decide(51000, changed).target)
        }
        val positive = from(old, 51000).decide(51000, list(52, stamp = "20.000"))
        assertEquals(HlsSourceHandoff.Reason.MATCH, positive.reason)
        assertEquals(51000L, positive.target)
    }

    @Test fun reasonDoesNotOverrideVerifiedSceneOrIntentionalDelay() {
        val a = list(52)
        val b = list(20, 5)
        assertEquals(HlsSourceHandoff.Reason.NO_PLAYLIST, from(a, 1000).decide(1000, null).reason)
        assertEquals(HlsSourceHandoff.Reason.DELAY, from(a, 1000).decide(1000, b, 105105).reason)
        assertEquals(HlsSourceHandoff.Reason.SHORT_TAIL, from(a, 30000).decide(30000, b).reason)
        assertEquals(HlsSourceHandoff.Reason.NOT_BEHIND_DEFAULT, from(a, 18000).decide(18000, b, 105105).reason)
        val manual = from(a, 18000, true).decide(18000, b, 105105)
        assertEquals(HlsSourceHandoff.Reason.USER_INTENT, manual.reason)
        assertEquals(108090L, manual.target)
        assertEquals(42060L, manual.marginMs)
    }
}
