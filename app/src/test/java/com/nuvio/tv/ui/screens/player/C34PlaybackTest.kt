package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class C34PlaybackTest {
    private val fixture = PlaybackRedirectTest()
    @Before fun setup() = fixture.installUriFixture()
    @After fun close() = fixture.removeUriFixture()

    private fun list(
        first: Int, step: Int = 1, count: Int = if (step == 1) 20 else 10,
        route: (Int) -> String = { "$step/$it" }, stamp: String? = null, extra: String = "",
        target: Int = step * 3,
    ): HlsManifest {
        val root = "https://example.org/$step.m3u8"
        val contents = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:$target\n#EXT-X-MEDIA-SEQUENCE:${first / step}\n")
            stamp?.let { append("#EXT-X-PROGRAM-DATE-TIME:2026-01-01T00:00:$it+00:00\n") }
            repeat(count) {
                if (it == 3) append(extra)
                append("#EXTINF:${if (step == 1) "3.003" else "15.015"},\n/${route(first + it * step)}.ts\n")
            }
        }
        val p = HlsPlaylistParser().parse(Uri.parse(root), contents.byteInputStream()) as HlsMediaPlaylist
        return HlsManifest::class.java.declaredConstructors.single().apply { isAccessible = true }
            .newInstance(HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(root), p) as HlsManifest
    }

    private fun part(i: Int) = ByteArray(188 * (i - 50)) { n -> if (n % 188 == 0) 0x47 else i.toByte() }
    private fun replay(cancel: Boolean = false, corrupt: Boolean = false, shiftWindow: Boolean = false): Long? {
        val a = list(52)
        val b = list(20, 5)
        val first = HlsLiveOverlap()
        first.applied(list(51))
        first.timeShifted()
        for (i in 56..70) {
            val bytes = part(i)
            checkNotNull(first.begin("https://example.org/1/$i.ts", bytes.size.toLong())).read(bytes,0,bytes.size)
        }
        first.applied(a)
        val proof = checkNotNull(first.capture(a,17925))
        val second = HlsLiveOverlap()
        second.expect(proof)
        if (cancel) second.expect(null)
        second.preview(b)
        val body = (55..59).map(::part).reduce(ByteArray::plus)
        if (corrupt) body[body.lastIndex]++
        val reader = second.begin("https://example.org/5/55.ts", body.size.toLong())
        reader?.read(body,0,body.size)
        val applied = if (shiftWindow) list(20, 5, route = { "new/$it" }) else b
        second.applied(applied)
        return proof.destination(applied.mediaPlaylist,a.mediaPlaylist,17925)
    }

    @Test fun delayedTimelineStillMapsTheOriginalC33Scene() = assertEquals(114021L, replay())
    @Test fun noAdmissionForChangedBody() = assertNull(replay(corrupt = true))
    @Test fun noAdmissionAfterCancellation() = assertNull(replay(cancel = true))
    @Test fun appliedWindowMustConfirmTheReaderHint() = assertNull(replay(shiftWindow = true))

    private fun handoff(p: HlsManifest, manual: Boolean = false) =
        HlsSourceHandoff::class.java.declaredConstructors.single { it.parameterCount == 5 }
            .apply { isAccessible = true }.newInstance(51225L,p.mediaPlaylist,!manual,manual,null) as HlsSourceHandoff
    private val cut: (Int) -> String = { if (it < 69) "1/$it" else "new/$it" }

    @Test fun verifiedPreviousPairCanAvoidADistantDefaultWithoutSkippingContent() {
        val h = handoff(list(52))
        val b = list(44, count = 30, route = cut).mediaPlaylist
        assertNull(h.verified(51225,b))
        val d = h.decide(51225,b,30030)
        assertEquals(HlsSourceHandoff.Reason.PRIOR_PAIR,d.reason)
        assertEquals(72072L,d.target)
        assertTrue(44*3003 + d.target!! < 52*3003 + 51225)
        assertEquals(18018L,d.marginMs)
        assertNull(h.priorBoundary(51226,b,30030))
        assertNull(h.priorBoundary(51225,b,75075))
        assertNull(handoff(list(52),true).priorBoundary(51225,b,30030))
    }

    @Test fun neverJumpBy42SecondsOnAnUnrelatedWindow() {
        val h = handoff(list(52))
        val d = h.decide(51225,list(20,5).mediaPlaylist,105105)
        assertEquals(HlsSourceHandoff.Reason.LIVE_UNMATCHED,d.reason)
        assertNull(d.target)
        assertEquals(45045L,d.marginMs)
    }

    @Test fun singleReusedOrMisorderedObjectsAreInsufficient() {
        val h = handoff(list(52))
        for (changed in listOf<(Int)->String>(
            { if (it == 67) "other" else cut(it) },
            { if (it == 67) "1/68" else cut(it) },
            { if (it == 44) "1/67" else cut(it) },
            { if (it == 51) "1/52" else if (it == 52) "other" else cut(it) },
        )) assertNull(h.priorBoundary(51225,list(44,count = 30,route = changed).mediaPlaylist,30030))
    }

    @Test fun requireSafeTailAndContinuousClearMedia() {
        val h = handoff(list(52))
        assertNull(h.priorBoundary(51225,list(44,count = 26,route = cut).mediaPlaylist,30030))
        for (tag in listOf("#EXT-X-GAP\n","#EXT-X-DISCONTINUITY\n","#EXT-X-KEY:METHOD=AES-128,URI=\"key\"\n"))
            assertNull(h.priorBoundary(51225,list(44,count = 30,route = cut,extra = tag).mediaPlaylist,30030))
        assertNull(handoff(list(52,stamp = "25.000")).priorBoundary(
            51225,list(44,count = 30,route = cut,stamp = "05.000").mediaPlaylist,30030))
    }

    private fun miss(first: Int, at: Long = 105105L, resource: Int = 70, extra: String = "") =
        LiveSegmentMiss.capture(list(first,5,extra = extra),"https://example.org/5/$resource.ts",at)

    private fun incident(): PlaybackRecoveryIncident {
        val session = PlaybackRecoverySession()
        session.continuity.observeWindow(1,true,true,true,150150)
        return PlaybackRecoveryIncident(PlaybackHttpPolicy(PlaybackHttpMode.ALLOW),
            RenewalResume(null,false),"https://example.org/a",
            PlaybackRecoveryFailure("error",RejectedMediaResource.SEGMENT,404,false,false,true,
                liveMiss = checkNotNull(miss(30))),session)
    }

    @Test fun keepFiveSecondReturnAndBoundTheCumulativeRetryBudget() {
        val i = incident()
        assertEquals(2000L,i.delayMs(0))
        i.nextAttempt()
        i.failure = i.failure.copy(liveMiss = checkNotNull(miss(35)))
        assertEquals(5000L,i.delayMs(2000))
        i.nextAttempt()
        assertEquals(10000L,i.delayMs(7000))
        i.nextAttempt()
        assertEquals(35000L,i.delayMs(17000))
        i.nextAttempt()
        assertEquals(60000L,i.delayMs(52000))
    }

    @Test fun ignoreUnchangedInitialWindowAndDifferentFailure() {
        val i = incident()
        i.nextAttempt()
        assertEquals(5000L,i.delayMs(2000))
        for (event in listOf(miss(35,resource = 75),miss(35,90090),miss(35,extra="#EXT-X-GAP\n"))) {
            i.failure = i.failure.copy(liveMiss = event)
            assertEquals(5000L,i.delayMs(2000))
        }
        i.nextAttempt()
        assertEquals(15000L,i.delayMs(7000))
    }

    @Test fun elapsedWaitNeverOverridesServerOrUser() {
        val i = incident()
        i.nextAttempt()
        i.failure = i.failure.copy(liveMiss = miss(35))
        i.session.userLiveDelay = true
        assertEquals(5000L,i.delayMs(0))
        i.session.userLiveDelay = false
        i.nextAttempt()
        i.deferForServer(1000L,90000L)
        assertEquals(89500L,i.delayMs(1500))
        i.failure = i.failure.copy(liveMiss = null, status = 503)
        assertEquals(15000L,i.delayMs(92000))
    }

    @Test fun noChangeForVodPausesAndRetryAfter() {
        val i = incident()
        i.nextAttempt()
        i.failure = i.failure.copy(liveMiss = miss(35))
        i.resumePosition = 25000
        assertEquals(5000L,i.delayMs(0))
        i.resumePosition = null
        i.paused = true
        assertEquals(5000L,i.delayMs(0))
        i.paused = false
        i.failure = i.failure.copy(retryAfterMs = 0L)
        assertEquals(5000L,i.delayMs(0))
    }

    @Test fun manualDelayEnablesTheFirstBodyBeforeAnyDiscontinuityCallback() {
        val controller = io.mockk.mockk<PlayerRuntimeController>(relaxed = true)
        val player = io.mockk.mockk<androidx.media3.exoplayer.ExoPlayer>()
        val session = PlaybackRecoverySession()
        val overlap = HlsLiveOverlap().also { it.applied(list(51)) }
        io.mockk.every { controller._exoPlayer } returns player
        io.mockk.every { controller.playbackRecoverySession } returns session
        io.mockk.every { controller.exoHttpAttempt!!.hls!!.repair.overlap } returns overlap
        io.mockk.every { player.isCurrentMediaItemLive } returns true
        io.mockk.every { player.isCurrentMediaItemDynamic } returns true
        io.mockk.every { player.currentMediaItemIndex } returns 0
        val timeline = io.mockk.mockk<androidx.media3.common.Timeline>()
        io.mockk.every { player.currentTimeline } returns timeline
        io.mockk.every { timeline.windowCount } returns 1
        io.mockk.every { timeline.getWindow(0, any()) } answers {
            secondArg<androidx.media3.common.Timeline.Window>().apply { defaultPositionUs = 51_051_000 }
        }
        val url = "https://example.org/1/56.ts"
        assertNull(overlap.begin(url,188))
        controller.recordLiveSeekIntent(player,18000)
        assertNotNull(overlap.begin(url,188))
    }

    @Test fun aDifferentObjectAfterFiveSecondsKeepsTheFullBackoff() {
        val i = incident()
        i.nextAttempt()
        i.failure = i.failure.copy(liveMiss = miss(35))
        assertEquals(5000L,i.delayMs(0))
        i.nextAttempt()
        i.failure = i.failure.copy(liveMiss = miss(40,resource = 75))
        assertEquals(15000L,i.delayMs(15000))
    }

    @Test fun onlyTheSameThirdFailureCanUseTimeAlreadyWaited() {
        val i = incident()
        i.nextAttempt()
        i.failure = i.failure.copy(liveMiss = miss(35))
        i.nextAttempt()
        i.failure = i.failure.copy(liveMiss = miss(35,90090))
        assertEquals(15000L, i.delayMs(7000))
        i.failure = i.failure.copy(liveMiss = miss(35))
        i.session.userLiveDelay = true
        assertEquals(15000L, i.delayMs(7000))
        i.session.userLiveDelay = false
        i.failure = i.failure.copy(retryAfterMs = 0L)
        assertEquals(15000L, i.delayMs(7000))
        i.failure = i.failure.copy(retryAfterMs = null)
        assertEquals(10000L, i.delayMs(7000))
        i.deferForServer(7000, 23000)
        assertEquals(23000L, i.delayMs(7000))
    }
}
