package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class C33DelayedControlTest {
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

    // CAAC, first installation, second ab-delayed. The synthetic generator knows the scene.
    // The player must not use that oracle when there is no source overlap proof.
    @Test fun preserveDelayWhenTheEarlyMatchIsNotAvailable() {
        val old = list(52)
        val next = list(20, step = 5)
        val position = 17_925L
        val transfer = from(old, position, manual = true)
        assertNull(transfer.verified(position, next))
        val choice = transfer.decide(position, next, 105_105)
        assertEquals(HlsSourceHandoff.Reason.USER_INTENT, choice.reason)
        val target = requireNotNull(choice.target)
        assertEquals(108_015L, target)
        assertEquals(42_135L, choice.marginMs)
        val scene = (52L - 20L) * 3003 + position
        assertEquals(114_021L, scene)
        assertEquals(6_006L, scene - target)
        println("C33 CAAC fallback target=$target scene=$scene margin=${choice.marginMs}")
    }
}
