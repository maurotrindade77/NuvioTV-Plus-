package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.net.InetAddress
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.data.local.InternalPlayerEngine
import io.mockk.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.security.MessageDigest

class C44HlsPlaybackTest {
    private val uri = PlaybackRedirectTest()
    private val media = C40PlaybackTest()
    private val root = "https://example.org/live.m3u8"
    private var clock = 0L

    @Before fun before() = uri.installUriFixture()
    @After fun after() = uri.removeUriFixture()

    @Test fun aLateCallAndItsFallbackDoNotTakeTheNextCommandsFirstRange() {
        val history = PlaybackAttemptHistory { 0L }
        val record = history.open(1, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
        val access = MediaHttpAccess(MediaHttpPermit(), connectionTrace = { record })
        fun seek() = checkNotNull(record.requestSeek(SeekOrigin.STEP, 152_288, 142_138, SeekSync.PREVIOUS, false))
        fun latest() = checkNotNull(record.snapshot(0).summary).seeks.last()
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val url = server.url("/video.mp4")
            val client = OkHttpClient.Builder().eventListenerFactory(PlaybackConnectionEvents.scopedTo(access))
                .checkProgressiveMedia(url.toString()) { it.command }.build()
            val request = Request.Builder().url(url).header("Range", "bytes=160-191").build()
            repeat(2) { server.enqueue(MockResponse().setResponseCode(502)) }
            repeat(3) {
                server.enqueue(MockResponse().setResponseCode(206).setBody("x".repeat(32))
                    .setHeader("Content-Type", "video/mp4").setHeader("Content-Range", "bytes 160-191/4096"))
            }
            val first = seek()
            client.newCall(request).execute().use { assertEquals(502, it.code) }
            val late = client.newCall(request)
            assertSame(first, PlaybackConnectionEvents.bindingOf(late)?.command)
            val second = seek()
            assertNotSame(first, second)
            client.newCall(request).execute().use { assertEquals(502, it.code) }
            late.execute().use { assertEquals(32, it.body.bytes().size) }
            assertNull(latest().recoveredRange)
            // Exercise the HTTP/2 alternative's binding handoff without requiring a TLS fixture.
            PlaybackFallbackCalls.execute(late, client, request).use { assertEquals(32, it.body.bytes().size) }
            assertNull(latest().recoveredRange)
            assertFalse(record.snapshot(0).events.any { it.value == 206L && it.metrics?.contains("headers") == true })
            client.newCall(request).execute().use { assertEquals(32, it.body.bytes().size) }
            assertEquals(206L, latest().recoveredRange?.value)
            assertTrue(latest().recoveredRange?.metrics?.startsWith("cmd=2 checked=partial") == true)
            assertTrue(record.snapshot(0).events.any { it.metrics?.startsWith("cmd=2 headers") == true && it.value == 206L })
            assertNull(latest().ready)
            assertEquals(5, server.requestCount)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun switchKeepsTheConfirmedPositionAndEndsTheOldSeekTimer() = runTest {
        val extensions = "com.nuvio.tv.ui.screens.player.PlayerRuntimeControllerPlaybackEventsKt"
        mockkStatic(extensions)
        try {
            val controller = mockk<PlayerRuntimeController>(relaxed = true)
            val player = mockk<ExoPlayer>(relaxed = true)
            val seek = VodSeekObservation()
            var timer: Job? = null
            var restarts = 0
            val saved = mutableListOf<Long>()
            every { controller.scope } returns this@runTest
            every { controller.seekProgressSyncJob } answers { timer }
            every { controller.seekProgressSyncJob = any() } answers { timer = firstArg<Job?>() }
            every { controller.seekProgressSyncDebounceMs } returns 700L
            every { controller._exoPlayer } returns player
            every { controller.vodSeek } returns seek
            every { controller._playbackTimeline } returns MutableStateFlow(PlaybackTimelineState())
            every { controller.currentInternalPlayerEngine } returns InternalPlayerEngine.EXOPLAYER
            every { controller.lastAddonPlayerAction } returns null
            every { player.duration } returns 900_000L
            every { player.currentPosition } returns 142_138L
            every { controller.saveWatchProgressInternal(any(),any(),any(),any()) } answers {
                saved.add(secondArg<Long>())
                Unit
            }
            every { controller.emitSeekScrobbleRestart(any()) } answers { restarts++ ; Unit }
            every { controller.logScrobbleDiagnostic(any(), any()) } just Runs
            every { controller.emitStopScrobbleForCurrentProgress() } just Runs
            for (at in listOf(699L, 700L, 701L)) {
                saved.clear()
                restarts = 0
                every { controller.hasRenderedFirstFrame } returns true
                seek.request(player, 120_000, true)
                controller.scheduleProgressSyncAfterSeek()
                val previous = checkNotNull(timer)
                advanceTimeBy(at)
                runCurrent()
                assertEquals(if (at < 700L) 0 else 1, restarts)
                val writes = saved.size
                controller.flushPlaybackSnapshotForSwitchOrExit()
                assertEquals(writes + 1, saved.size)
                assertTrue(saved.all { it == 120_000L })
                assertFalse(previous.isActive)
                seek.clear()
                every { controller.hasRenderedFirstFrame } returns false
                advanceTimeBy(701)
                runCurrent()
                assertEquals(writes + 1, saved.size)
                assertEquals(if (at < 700L) 0 else 1, restarts)
            }
        } finally {
            unmockkStatic(extensions)
        }
    }

    @Test fun attemptLogCountsCommandsEvenAfterTheSeekHistoryRotates() {
        val record = PlaybackAttemptHistory { 0L }.open(1, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
        repeat(6) {
            val cmd = record.requestSeek(SeekOrigin.STEP, 152_288, 142_138, SeekSync.PREVIOUS, false)
            record.event(AttemptEvent.SEEK, 142_138L)
            record.heldSeek(cmd, 180_255, 0, 152_288)
            record.seekResult(142_138, SeekOutcome.READY, cmd, 0)
            record.seekResult(142_438, SeekOutcome.ADVANCED, cmd, 0)
        }
        val snapshot = record.snapshot(0)
        assertEquals(4, snapshot.summary!!.seeks.size)
        assertEquals(6, snapshot.logAttempt(0).seeks)
        val live = PlaybackAttemptHistory { 0L }.open(1, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
        live.event(AttemptEvent.SEEK, 1_500)
        assertEquals(1, live.snapshot(0).logAttempt(0).seeks)
    }

    @Test fun previewAndRejectedPlaybackDoNotOverwriteTheRewindDestination() {
        var now = 0L
        val seek = VodSeekObservation { now }
        val c = mockk<PlayerRuntimeController>()
        val p = mockk<ExoPlayer>()
        val session = PlaybackRecoverySession()
        every { c._exoPlayer } returns p
        every { c.vodSeek } returns seek
        every { c.playbackRecoverySession } returns session
        every { c.pendingPreviewSeekPosition } returns null
        c.observeVodPlayback(900_000, 152_288)
        every { c.pendingPreviewSeekPosition } returns 142_138L
        c.observeVodPlayback(900_000, 142_138)
        assertEquals(152_288L, session.continuity.vodPositionMs)
        every { c.pendingPreviewSeekPosition } returns null
        seek.request(p, 152_288, true, 142_138, SeekSync.PREVIOUS)
        session.continuity.observeVod(900_000, 142_138) // Seek discontinuity.
        now = 3_227
        assertNull(seek.observe(p, 180_255, true, false))
        c.observeVodPlayback(900_000, 180_255)
        assertTrue(session.continuity.isReplacedVod(8_000))
        assertEquals(142_138L, session.continuity.vodPositionMs)
        assertEquals(152_288L, seek.confirmed(p, 180_255))
        assertEquals(SeekOutcome.READY, seek.observe(p, 142_138, true, false))
        assertEquals(SeekOutcome.ADVANCED, seek.observe(p, 142_438, true, false))
        c.observeVodPlayback(900_000, 142_438)
        assertEquals(142_438L, session.continuity.vodPositionMs)
    }

    private fun list(first: Int = 0, count: Int = 13, step: Int = 1, dated: Boolean = false,
                     rename: Int = -1): HlsMediaPlaylist {
        val text = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:${3 * step}\n#EXT-X-MEDIA-SEQUENCE:$first\n")
            if (dated) append("#EXT-X-PROGRAM-DATE-TIME:2026-01-01T00:00:00.000Z\n")
            for (i in first until first + count) append("#EXTINF:${3 * step},\n${if (i == rename) 99 else i}.ts\n")
        }
        val p = HlsPlaylistParser().parse(Uri.parse(root), text.byteInputStream()) as HlsMediaPlaylist
        return if (dated) p.copyWith(1_000_000_000L + first * step * 3_000_000L, 0) else p
    }

    private fun manifest(p: HlsMediaPlaylist) = HlsManifest::class.java.declaredConstructors.single()
        .apply { isAccessible = true }.newInstance(
            HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(root), p) as HlsManifest

    private fun block(i: Int) = (i..i + 4).map(media::clip).reduce(ByteArray::plus)

    private fun origin(): HlsSceneAudit.Origin {
        val data = block(2)
        val part = HlsLiveOverlap.Part(RepairSegment("old", 9, 0, 15_000_000), data.size.toLong(),
            MessageDigest.getInstance("SHA-256").digest(data), 540_000)
        return HlsSceneAudit.Origin(part, 6_125_000L, null)
    }

    private fun audit(from: HlsSceneAudit.Origin) =
        checkNotNull(HlsSceneAudit.check(from, list(), 10, { true }) { id, _ ->
            media.clip(id.sequence.toInt())
        }.evidence)

    private fun reverse() = HlsReverseOverlap(origin().part, origin().offsetUs, 1_006_000_000L) { clock }
        .apply { manualStart = HlsProofStart() }

    private fun load(r: HlsReverseOverlap, p: HlsMediaPlaylist, i: Int, corrupt: Boolean = false) {
        val data = media.clip(i)
        if (corrupt) data[900]++
        val id = HlsLiveOverlap.identity(p, i - p.mediaSequence.toInt())
        val t = checkNotNull(r.begin(p, id, data.size.toLong(), { true }, {}))
        t.update(data, 0, data.size)
        t.complete()
    }

    @Test fun checkedReturnSurvivesWindowGrowthAndPruningWithAnIntactGroup() {
        val from = origin()
        val proof = audit(from)
        assertEquals(2..6, proof.revalidate(list(count = 14), from))
        assertEquals(1..5, proof.revalidate(list(first = 1, count = 12), from))
        assertEquals(0..4, proof.revalidate(list(first = 2, count = 12), from))
        val r = HlsReverseOverlap(from.part, from.offsetUs, null) { clock }
        r.manualStart = HlsProofStart()
        assertTrue(r.suggest(proof, 1600))
        assertEquals(6_000_000L, r.firstReadUs(list(count = 14)))
        val shifted = list(first = 2, count = 12)
        for (i in 2..6) load(r, if (i < 4) list(count = 14) else shifted, i)
        assertEquals(6_125_000L, r.resolveUs(shifted, 24_000_000L))
        assertTrue(r.rebased)
        assertNull(r.resolveUs(shifted, 0))
    }

    @Test fun variableWindowCannotLoseSuffixOrIntroduceAnUnruledAlternative() {
        val from = origin()
        val proof = audit(from)
        for (p in listOf(list(count = 12), list(first = 1, count = 11), list(first = 3, count = 12),
                list(count = 14, rename = 8), list(count = 18), list(count = 14, dated = true))) {
            assertNull(proof.revalidate(p, from))
        }
    }

    @Test fun defaultInsideFirstPartKeepsTheOriginalRequestUntilAllBytesMatch() {
        val p = list(dated = true)
        for (corrupt in listOf(true, false)) {
            val r = reverse()
            val default = 6_750_000L
            assertEquals(default, r.naturalReadUs(p, default))
            for (i in 2..6) {
                assertNull(r.resolveUs(p, default))
                load(r, p, i, corrupt && i == 6)
            }
            assertEquals(if (corrupt) default else 12_125_000L, r.resolveUs(p, default))
            assertEquals(!corrupt, r.admittedMs != null)
            assertNull(r.resolveUs(p, default))
        }
    }

    @Test fun defaultOutsideFirstPartOrPastTheSceneIsNeverMoved() {
        val p = list(dated = true)
        for (us in listOf(5_999_999L, 9_000_000L, 12_000_000L)) assertNull(reverse().naturalReadUs(p, us))
        val earlier = HlsReverseOverlap(origin().part, 500_000L, 1_006_000_000L) { clock }
        earlier.manualStart = HlsProofStart()
        assertNull(earlier.naturalReadUs(p, 6_750_000L))
        assertNull(reverse().naturalReadUs(list(), 6_750_000L))
    }

    private fun HlsLiveOverlap.send(i: Int, bytes: ByteArray, truncated: Boolean = false) {
        val reader = checkNotNull(begin("https://example.org/$i.ts", bytes.size.toLong()))
        reader.read(bytes, 0, 77)
        reader.read(bytes, 77, bytes.size - if (truncated) 78 else 77)
        reader.closed()
    }

    @Test fun interruptedNaturalReadReleasesImmediatelyWithoutASecondSeek() {
        val src = manifest(list(step = 5, count = 5, dated = true))
        val original = HlsLiveOverlap().apply { observeLive(); applied(src); send(1, block(5)) }
        val proof = checkNotNull(original.capture(src, 21_125L, true))
        val r = checkNotNull(proof.reverse)
        r.manualStart = proof.startup
        val p = list(count = 20, dated = true)
        val dst = HlsLiveOverlap().apply { observeLive(); applied(manifest(p)); expect(proof) }
        assertEquals(15_000_000L, r.naturalReadUs(p, 15_000_000L))
        dst.send(5, media.clip(5), truncated = true)
        assertEquals(15_000_000L, r.resolveUs(p, 15_000_000L))
        assertEquals("INTERRUPTED", r.admission)
        assertNull(r.admittedMs)
        assertNull(r.resolveUs(p, 0L))
    }

    @Test fun repeatAcrossTheOtherSideOfABlockRequiresAllThreeBodiesAndFreshMargin() {
        for (mode in listOf("ok", "missing", "badPrev", "badScene", "badNext", "changed", "reload", "auto")) {
            val old = manifest(list(count = 20))
            val a = HlsLiveOverlap().apply { observeLive(); applied(old) }
            for (i in 9..11) a.send(i, media.clip(i))
            val proof = checkNotNull(a.capture(old, 30_250L, true))
            if (mode != "auto") proof.reverse!!.manualStart = proof.startup
            val initial = manifest(list(step = 5, count = 4))
            val b = HlsLiveOverlap().apply { observeLive(); applied(initial); expect(proof) }
            b.send(0, block(0))
            b.expect(null)
            b.send(1, block(5).also { if (mode == "badPrev") it[it.lastIndex]++ })
            b.send(2, block(10).also {
                if (mode == "badScene") it[800]++
                if (mode == "badNext") it[2200]++
            })
            b.send(3, block(15))
            fun target(m: HlsManifest) = b.replayTarget(proof, old.mediaPlaylist, 30_250, m.mediaPlaylist, 5000)
            assertNull(target(initial))
            val fresh = manifest(list(step = 5, count = 5, rename = if (mode == "changed") 1 else -1))
            b.applied(fresh)
            if (mode != "missing") b.send(4, block(20))
            if (mode == "reload") b.send(2, block(10))
            if (mode == "ok") assertEquals(30_250L, target(fresh)) else assertNull(mode, target(fresh))
            assertNull(proof.destination(fresh.mediaPlaylist, old.mediaPlaylist, 30_250))
        }
    }

    @Test fun naturalReturnHonorsBothDeadlinesEvenWhenTheWindowMoves() {
        val first = list(dated = true)
        val moved = list(first = 1, count = 14, dated = true)
        for (limit in listOf("first", "idle", "total")) for (delta in -1L..1L) {
            clock = 0
            val r = reverse()
            val default = 6_750_000L
            assertEquals(default, r.naturalReadUs(first, default))
            val times = when (limit) {
                "first" -> List(5) { 850L + delta + it * 200L }
                "idle" -> listOf(100L, 200L, 1050L + delta, 1150L, 1250L)
                else -> listOf(200L, 800L, 1300L, 1750L, 2200L + delta)
            }
            for ((i, time) in times.withIndex()) {
                clock = time
                load(r, if (i < 2) first else moved, i + 2)
                if (i < 4 && delta >= 0 && (limit == "first" || limit == "idle" && i == 2)) break
            }
            val before = delta < 0
            assertEquals(if (before) 9_125_000L else default, r.resolveUs(moved, default))
            assertEquals(if (before) "CONFIRMED" else "EXPIRED", r.admission)
            if (before) assertTrue(r.rebased)
            assertNull(r.resolveUs(first, default))
        }
    }

    @Test fun checkedReturnNeverBorrowsTimeFromNaturalLoading() {
        val from = origin()
        val evidence = audit(from)
        for (delta in -1L..1L) {
            assertEquals(delta >= 0, HlsSceneProbe.canCommit(1600L, 800L - delta))
            assertEquals(delta <= 0, HlsSceneProbe.canCommit(1600L + delta, 0L))
            clock = 0
            val r = HlsReverseOverlap(from.part, from.offsetUs, null) { clock }
            r.manualStart = HlsProofStart()
            assertTrue(r.suggest(evidence, 1600L))
            val p = list(count = 14)
            assertEquals(6_000_000L, r.firstReadUs(p))
            for (i in 2..6) load(r, p, i)
            clock = 1600L + delta
            assertEquals(if (delta < 0) 12_125_000L else 24_000_000L, r.resolveUs(p, 24_000_000L))
            assertNull(r.resolveUs(p, 0L))
        }
    }

    @Test fun staleLateOrOverlongReadsCannotConfirmTheReturn() {
        for (mode in listOf("cancel", "changed", "late", "overflow")) {
            val src = manifest(list(step = 5, count = 5, dated = true))
            val a = HlsLiveOverlap().apply { observeLive(); applied(src); send(1, block(5)) }
            val proof = checkNotNull(a.capture(src, 21_125L, true))
            val r = checkNotNull(proof.reverse)
            r.manualStart = proof.startup
            val p = list(count = 20, dated = true)
            val b = HlsLiveOverlap().apply { observeLive(); applied(manifest(p)); expect(proof) }
            val default = 15_100_000L
            assertEquals(default, r.naturalReadUs(p, default))
            for (i in 5..8) b.send(i, media.clip(i))
            val bytes = media.clip(9)
            val reader = checkNotNull(b.begin("https://example.org/9.ts", bytes.size.toLong()))
            when (mode) {
                "cancel" -> r.cancel()
                "late" -> r.interrupt()
                "changed" -> assertEquals(default, r.resolveUs(list(count = 20, dated = true, rename = 8), default))
            }
            val body = if (mode == "overflow") bytes + byteArrayOf(1) else bytes
            reader.read(body, 0, body.size)
            reader.closed()
            if (mode == "cancel" || mode == "overflow") assertEquals(default, r.resolveUs(p, default))
            assertNull(r.resolveUs(p, default))
            assertNull(r.admittedMs)
        }
    }

    @Test fun manualOfferAndClickReportTheirOwnWindowAndPlannedGain() {
        val offer = LiveRepeat.Point(105205, 92060, 150150, 32000)
        val click = LiveRepeat.Point(90190, 79045, 150150, 34000)
        assertEquals("targetMs=105205 plannedMs=13145 tailMs=44945 elapsedMs=32000", offer.summary())
        assertEquals("targetMs=90190 plannedMs=11145 tailMs=59960 elapsedMs=34000", click.summary())
    }
}
