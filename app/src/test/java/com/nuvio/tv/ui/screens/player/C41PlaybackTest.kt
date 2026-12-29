package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.SampleStream
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.security.MessageDigest

class C41PlaybackTest {
    private val fixture = PlaybackRedirectTest()
    @Before fun before() = fixture.installUriFixture()
    @After fun after() = fixture.removeUriFixture()
    private val media = C40PlaybackTest()
    private val url = "https://example.org/one.m3u8"
    private var clock = 0L
    private fun playlist(first: Int = 0, swapped: Int = -1, length: Int = 13): HlsMediaPlaylist {
        val body = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:$first\n")
            for (i in first until first+length) append("#EXTINF:3,\n${if (i==swapped) 80 else i}.ts\n")
        }
        return HlsPlaylistParser().parse(Uri.parse(url),body.byteInputStream()) as HlsMediaPlaylist
    }
    private fun manifest(p: HlsMediaPlaylist) = HlsManifest::class.java.declaredConstructors.single()
        .apply { isAccessible = true }.newInstance(
            HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(url),p) as HlsManifest
    private fun origin(): HlsSceneAudit.Origin {
        val data = (2..6).map(media::clip).reduce(ByteArray::plus)
        val part = HlsLiveOverlap.Part(RepairSegment("old",9,0,15000000),data.size.toLong(),
            MessageDigest.getInstance("SHA-256").digest(data),540000)
        return HlsSceneAudit.Origin(part,1000000L,null)
    }

    private fun audit(from: HlsSceneAudit.Origin, p: HlsMediaPlaylist = playlist()) =
        checkNotNull(HlsSceneAudit.check(from,p,10,{true}) { id,_ -> media.clip(id.sequence.toInt()) }.evidence)

    private fun reader(): HlsReverseOverlap {
        val from = origin()
        return HlsReverseOverlap(from.part,from.offsetUs,null) { clock }.apply {
            manualStart = HlsProofStart()
            suggest(audit(from),1600)
        }
    }

    private fun load(reader: HlsReverseOverlap, p: HlsMediaPlaylist, seq: Int, bad: Boolean = false) {
        val bytes = media.clip(seq)
        if (bad) bytes[900]++
        val id = HlsLiveOverlap.identity(p,seq-p.mediaSequence.toInt())
        val transfer = checkNotNull(reader.begin(p,id,bytes.size.toLong(),{true},{}))
        transfer.update(bytes,0,bytes.size)
        transfer.complete()
    }

    @Test fun newPlaylistBeforeApplicationCallbackBindsExactBody() {
        val old = manifest(playlist())
        val next = manifest(playlist(1))
        val overlap = HlsLiveOverlap().apply { observeLive(); applied(old); preview(next); applied(old) }
        val data = media.clip(13)
        val body = checkNotNull(overlap.begin("https://example.org/13.ts",data.size.toLong()))
        body.read(data,0,data.size)
        assertNull(overlap.origin(old,36000))
        overlap.applied(next)
        assertEquals(13L,overlap.origin(next,36000)?.part?.id?.sequence)
        assertFalse(overlap.summary().contains("https"))
    }

    @Test fun partialAndCrossGenerationBodiesCannotBeCaptured() {
        val m = manifest(playlist())
        val overlap = HlsLiveOverlap().apply { observeLive(); applied(m) }
        val bytes = media.clip(1)
        fun body() = checkNotNull(overlap.begin("https://example.org/1.ts",bytes.size.toLong()))
        body().apply { read(bytes,0,bytes.size-1); closed() }
        assertNull(overlap.origin(m,3000))
        val pending = body()
        overlap.applied(null)
        overlap.applied(m)
        pending.read(bytes,0,bytes.size)
        assertNull(overlap.origin(m,3000))
        assertTrue(overlap.summary().contains("rejected=2"))
    }

    @Test fun slideRequiresCompleteGroupAndExclusionOfAllNewAlternatives() {
        val from = origin()
        val ev = audit(from)
        assertEquals(1..5,ev.revalidate(playlist(1),from))
        assertEquals(0..4,ev.revalidate(playlist(2),from))
        assertNull(ev.revalidate(playlist(3),from))
        assertNull(ev.revalidate(playlist(1,8),from))
        // With no immutable prefix exclusion a surviving group is insufficient.
        val p = playlist()
        val weak = HlsSceneAudit.Evidence(from,p.segments.indices.map { HlsLiveOverlap.identity(p,it) },
            p.targetDurationUs,null,2..6)
        assertNull(weak.revalidate(playlist(1),from))
    }

    @Test fun readerRebasesDuringOrderedReadsAndUsesOriginalDeadline() {
        val r = reader()
        assertEquals(6000000L,r.firstReadUs(playlist()))
        assertNull(r.firstReadUs(playlist()))
        for (i in 2..6) load(r,playlist(if (i<4) 0 else 1),i)
        assertEquals(4000000L,r.resolveUs(playlist(1),30000000))
        assertTrue(r.rebased)
        assertEquals("CONFIRMED",r.admission)
        clock = 1600
        assertNull(r.destination(playlist(1)))
        assertNull(reader().firstReadUs(playlist()))
    }

    @Test fun cancellationExpiryMutationAndMissingGroupUseDefault() {
        for (mode in listOf("cancel","expired","lost","changed","corrupt")) {
            clock = 0
            val r = reader()
            assertNotNull(r.firstReadUs(playlist()))
            assertNull(r.resolveUs(playlist(),30000000))
            for (i in 2..6) load(r,playlist(),i,mode=="corrupt" && i==5)
            if (mode=="cancel") r.cancel()
            if (mode=="expired") clock = 1600
            val p = when(mode) {
                "lost" -> playlist(3)
                "changed" -> playlist(0,9)
                else -> playlist()
            }
            assertEquals(mode,30000000L,r.resolveUs(p,30000000))
            assertNull(r.admittedMs)
            assertNull(r.resolveUs(playlist(),30000000))
            assertNull(r.destination(playlist()))
        }
    }

    @Test fun c47CheckedReturnHoldsBothTracksUntilExactSeekOnRetainedPublication() {
        for (mode in listOf("valid","lost","periodShift","late","seekMismatch","corrupt")) {
            clock = 0L
            val gate = CheckedOpening(1600L,{ clock }) { true }
            assertTrue(gate.attach(true,true))
            val r = reader()
            val p = playlist()
            val child = mockk<MediaPeriod>()
            val samples = List(2) { mockk<SampleStream>().also { every { it.isReady } returns true } }
            every { child.readDiscontinuity() } returns C.TIME_UNSET
            every { child.selectTracks(any(),any(),any(),any(),any()) } answers {
                samples.forEachIndexed { index, stream -> arg<Array<SampleStream?>>(2)[index] = stream }
                arg<Long>(4)
            }
            every { child.seekToUs(any()) } answers { firstArg<Long>() + if (mode=="seekMismatch") 1L else 0L }
            val period = HlsReturnPeriod(child,r,checkNotNull(r.firstReadUs(p)),HlsReturnWindow(p,0,30000000),gate)
            val streams = arrayOfNulls<SampleStream>(2)
            period.selectTracks(arrayOfNulls(2),BooleanArray(2),streams,BooleanArray(2),30000000)
            assertTrue(streams.all { it?.isReady == false })
            for (i in 2..6) load(r,p,i,mode=="corrupt" && i==4)
            period.refresh(HlsReturnWindow(playlist(if (mode=="lost") 3 else 1),
                if (mode=="periodShift") 0L else 3000000L,30000000L))
            if (mode=="late") clock = 1600
            assertEquals(mode, if (mode=="valid") 7000000L else C.TIME_UNSET,period.readDiscontinuity())
            assertEquals(mode,mode=="valid",gate.decision=="OPEN")
            assertTrue(mode,streams.all { it?.isReady == (mode=="valid") })
        }
    }

    @Test fun noRendererSampleBeforeDecisionAndOnePeriodSeekOnly() {
        for (success in listOf(true,false)) {
            clock = 0
            val r = reader()
            val p = playlist()
            val seeks = mutableListOf<Long>()
            val stream = mockk<SampleStream>()
            every { stream.isReady } returns true
            val child = mockk<MediaPeriod>()
            every { child.readDiscontinuity() } returns C.TIME_UNSET
            every { child.selectTracks(any(),any(),any(),any(),any()) } answers {
                arg<Array<SampleStream?>>(2)[0] = stream
                arg<Long>(4)
            }
            every { child.seekToUs(any()) } answers { firstArg<Long>().also { seeks.add(it) } }
            val start = checkNotNull(r.firstReadUs(p))+9000000L
            val period = HlsReturnPeriod(child,r,start,HlsReturnWindow(p,9000000L,30000000L))
            val streams = arrayOfNulls<SampleStream>(1)
            assertEquals(start,period.selectTracks(arrayOfNulls(1),BooleanArray(1),streams,BooleanArray(1),39000000))
            val held = checkNotNull(streams[0])
            assertFalse(held.isReady)
            assertEquals(C.RESULT_NOTHING_READ,held.readData(FormatHolder(),DecoderInputBuffer(0),0))
            assertEquals(C.TIME_UNSET,period.readDiscontinuity())
            for (i in 2..6) load(r,p,i)
            if (!success) clock = 1600
            val expected = if (success) 16000000L else 39000000L
            assertEquals(expected,period.readDiscontinuity())
            assertTrue(held.isReady)
            assertEquals(C.TIME_UNSET,period.readDiscontinuity())
            assertEquals(listOf(expected),seeks)
        }
    }

    @Test fun manualSeekWinsEvenIfLastBodyCompletesLater() {
        val r = reader()
        val p = playlist()
        val child = mockk<MediaPeriod>()
        every { child.readDiscontinuity() } returns C.TIME_UNSET
        every { child.seekToUs(any()) } answers { firstArg() }
        val period = HlsReturnPeriod(child,r,checkNotNull(r.firstReadUs(p)),HlsReturnWindow(p,0,30000000))
        for (i in 2..5) load(r,p,i)
        assertEquals(11000000L,period.seekToUs(11000000L))
        assertNull(r.begin(p,HlsLiveOverlap.identity(p,6),1504,{true},{}))
        assertEquals(C.TIME_UNSET,period.readDiscontinuity())
        assertEquals("INTERRUPTED",r.admission)
    }

    @Test fun shortTailNeedsFreshProofAndCanOnlyOfferAnExplicitSkip() {
        fun window(size: Int, duplicate: Boolean = false): HlsMediaPlaylist {
            val body = buildString {
                append("#EXTM3U\n#EXT-X-TARGETDURATION:9\n")
                for (i in 0 until size) {
                    val duration = if (i == 3 || duplicate && i == 7) 9 else 3
                    append("#EXTINF:$duration,\n$i.ts\n")
                }
            }
            return HlsPlaylistParser().parse(Uri.parse(url),body.byteInputStream()) as HlsMediaPlaylist
        }
        val p = window(7)
        val full = window(12)
        val id = HlsLiveOverlap.identity(p,3)
        val data = media.clip(3)
        val part = HlsLiveOverlap.Part(id,data.size.toLong(),MessageDigest.getInstance("SHA-256").digest(data))
        val proof = HlsLiveOverlap.Proof(true) { _,_ -> listOf(part) to 1_000_000L }
        proof.onMatch = { fail("late automatic seek") }
        val reader = checkNotNull(proof.begin(id,part.length,p))
        reader.read(data,0,data.size - 1)
        assertNull(proof.repeated(full,p,0))
        reader.read(data,data.lastIndex,1)
        assertNull(proof.repeated(p,p,0))
        assertNull(proof.destination(full,p,0))
        assertEquals(10_000L,proof.repeated(full,p,0))
        assertNull(proof.repeated(window(12,true),p,0))
    }
}
