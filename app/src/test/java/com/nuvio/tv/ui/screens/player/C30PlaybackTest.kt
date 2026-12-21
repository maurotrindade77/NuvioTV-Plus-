package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class C30PlaybackTest {
    private val fixture = PlaybackRedirectTest()
    @Before fun setup() = fixture.installUriFixture()
    @After fun tearDown() = fixture.removeUriFixture()

    private fun playlist(id: String, first: Int, count: Int, step: Int = 1, gap: Boolean = false): HlsMediaPlaylist {
        val body = buildString {
            append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${step*3}\n#EXT-X-MEDIA-SEQUENCE:${first/step}\n")
            repeat(count) {
                if (gap && it==1) append("#EXT-X-GAP\n")
                append("#EXTINF:${if (step==1) "3.003" else "15.015"},\n$id-${first+step*it}.ts\n")
            }
        }
        return HlsPlaylistParser().parse(Uri.parse("https://example.org/$id.m3u8"), body.byteInputStream()) as HlsMediaPlaylist
    }

    private fun from(a: HlsMediaPlaylist, x: Long, deliberate: Boolean = false): HlsSourceHandoff {
        val edge = HlsSourceHandoff.followsLive(x, 51051, a.targetDurationUs, deliberate)
        return HlsSourceHandoff::class.java.declaredConstructors.single { it.parameterCount == 5 }.apply {
            isAccessible = true
        }.newInstance(x,a,edge,deliberate,null) as HlsSourceHandoff
    }

    @Test fun oneMillisecondNearEdgeCannotCopyAnUnrelatedPosition() {
        val a = playlist("a",52,20)
        val b = playlist("b",20,10,5)
        for (x in listOf(48050L,48051L,51135L)) assertNull(from(a,x).destination(x,b))
    }

    @Test fun substantialLagWithoutProofNeverCopiesOldClockOrForcesCatchUp() {
        val a = playlist("a",52,20)
        val b = playlist("b",20,10,5)
        assertEquals(91090L,from(a,1000).destination(1000,b))
        assertNull(from(a,1000).destination(1000,playlist("b",20,10,5,gap=true)))
        assertEquals(108090L,from(a,18000,true).destination(18000,b))
        assertEquals(42000L,from(a,1000).destination(42000,b))
    }

    @Test fun identityWinsAcrossTheThreshold() {
        val a = playlist("a",52,20)
        val b = playlist("a",44,30)
        for (x in listOf(48050L,48051L,51135L)) assertEquals(x+24024,from(a,x).destination(x,b))
    }

    @Test fun estimatedDelayCannotSeekCloserThanTheNaturalStart() {
        val a = playlist("a",52,20)
        val b = playlist("b",20,10,5)
        val transfer = from(a,18000)
        assertNull(transfer.decide(18000,b,105105).target)
        assertNull(transfer.decide(18000,b,-1).target)
        val lag = from(a,1000).decide(1000,b,105105)
        assertEquals(HlsSourceHandoff.Basis.WINDOW_DELAY,lag.basis)
        assertEquals(91090L,lag.target)
        assertEquals(HlsSourceHandoff.Basis.USER_DELAY,from(a,18000,true).decide(18000,b,105105).basis)
        assertEquals(HlsSourceHandoff.Basis.OVERRIDE,transfer.decide(71000,b,105105).basis)
    }

    @Test fun defaultHasPriorityOverUnstableOrUnrepresentableAutomaticDelay() {
        val a = playlist("a",52,20)
        val b = playlist("b",20,10,5)
        assertNull(from(a,30000).decide(30000,b,140000).target)
        assertNull(from(b,1000).decide(1000,a,51051).target)
        assertNull(from(a,1000).decide(1000,playlist("b",20,10,5,true),105105).target)
    }

    @Test fun sampleClockUsesOnlySuccessivePublicationsAndExpires() {
        val clock = PublicationClock()
        val a = playlist("a",20,10,5)
        val b = playlist("a",25,10,5)
        clock.applied(a,100)
        assertNull(clock.estimate(101))
        clock.applied(b,15115)
        clock.applied(b,18000)
        assertEquals(11130L,clock.estimate(19000))
        val pending = checkNotNull(clock.predict(19000))
        assertNull(pending.result(b,22000))
        assertEquals("OBSERVED afterMs=11500 vsEstimateMs=370 steps=1",pending.result(playlist("a",30,10,5),30500))
        assertEquals("UNRELATED",pending.result(playlist("other",30,10,5),30500))
        assertEquals("UNRELATED",pending.result(b,81000))
        assertNull(clock.estimate(30130))
        clock.applied(playlist("a",35,10,5),30130)
        assertNull(clock.estimate(30131))
        clock.applied(playlist("other",40,10,5),45145)
        assertNull(clock.estimate(45146))
        clock.applied(playlist("other",45,10,5),63000)
        assertNull(clock.estimate(63001))
    }

    @Test fun timersAreFirstObservationOnlyAndCannotCrossAttempts() {
        val clock = SourceTiming(10,1000)
        clock.mark(10,SourceTiming.Phase.RELEASE,1120)
        assertFalse(clock.attach(10))
        clock.mark(10,SourceTiming.Phase.MEDIA,1121)
        assertTrue(clock.attach(11))
        clock.mark(11,SourceTiming.Phase.MEDIA,1090)
        clock.mark(11,SourceTiming.Phase.MEDIA,1700)
        clock.mark(11,SourceTiming.Phase.CLOCK,999)
        assertFalse(clock.attach(12))
        clock.mark(12,SourceTiming.Phase.CLOCK,1600)
        clock.mark(11,SourceTiming.Phase.PAIR,2000)
        val summary = clock.summary()
        assertTrue(summary.contains("RELEASE=120 "))
        assertTrue(summary.contains("MEDIA=90 "))
        assertTrue(summary.contains("CLOCK=— "))
        assertTrue(summary.endsWith("PAIR=1000"))
    }

    @Test fun onlyCurrentLivePlayerCommandsCanSelectDelay() {
        val controller = io.mockk.mockk<PlayerRuntimeController>(relaxed = true)
        val player = io.mockk.mockk<androidx.media3.exoplayer.ExoPlayer>()
        val session = PlaybackRecoverySession()
        io.mockk.every { controller._exoPlayer } returns player
        io.mockk.every { controller.playbackRecoverySession } returns session
        io.mockk.every { player.isCurrentMediaItemLive } returns true
        io.mockk.every { player.isCurrentMediaItemDynamic } returns true
        io.mockk.every { player.currentMediaItemIndex } returns 0
        val timeline = io.mockk.mockk<androidx.media3.common.Timeline>()
        io.mockk.every { player.currentTimeline } returns timeline
        io.mockk.every { timeline.windowCount } returns 1
        io.mockk.every { timeline.getWindow(0, any()) } answers {
            secondArg<androidx.media3.common.Timeline.Window>().apply { defaultPositionUs = 51_051_000 }
        }
        controller.recordLiveSeekIntent(player,18000)
        assertTrue(session.userLiveDelay)
        controller.recordLiveSeekIntent(player,51051)
        assertFalse(session.userLiveDelay)
        controller.recordLiveSeekIntent(io.mockk.mockk(),18000)
        assertFalse(session.userLiveDelay)
        io.mockk.every { player.isCurrentMediaItemLive } returns false
        controller.recordLiveSeekIntent(player,18000)
        assertFalse(session.userLiveDelay)
    }

    @Test fun measurementCannotOverrideServerBackoffOrSessionReset() {
        val session = PlaybackRecoverySession()
        session.userLiveDelay = true
        val incident = PlaybackRecoveryIncident(
            com.nuvio.tv.data.local.PlaybackHttpPolicy(com.nuvio.tv.data.local.PlaybackHttpMode.ALLOW),
            RenewalResume(null,false),"https://example.org/a",
            PlaybackRecoveryFailure("error",RejectedMediaResource.SEGMENT,404,true,false,true),session)
        for (wait in listOf(2000L,5000L,15000L,30000L,60000L)) {
            assertEquals(wait,incident.delayMs(0))
            incident.nextAttempt()
        }
        incident.deferForServer(1000,90000)
        assertEquals(89500L,incident.delayMs(1500))
        session.reset()
        assertFalse(session.userLiveDelay)
    }
}
