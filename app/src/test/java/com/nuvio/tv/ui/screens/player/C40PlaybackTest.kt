package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import com.nuvio.tv.ui.screens.player.HlsSceneAudit.Status
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.security.MessageDigest

class C40PlaybackTest {
    private val fixture = PlaybackRedirectTest()
    @Before fun before() = fixture.installUriFixture()
    @After fun after() = fixture.removeUriFixture()
    private val root = "https://example.org/a.m3u8"

    private fun packet(header: String) = ByteArray(188) { -1 }.also { bytes ->
        header.split(' ').forEachIndexed { i, h -> bytes[i] = h.toInt(16).toByte() }
    }
    internal fun clip(i: Int): ByteArray {
        val pat = packet("47 40 00 10 00 00 b0 0d 00 01 c1 00 00 00 01 f0 00 2a b1 04 b2")
        val pmt = packet("47 50 00 10 00 02 b0 17 00 01 c1 00 00 e1 00 f0 00 1b e1 00 f0 00 0f e1 01 f0 00 2f 44 b9 9b")
        val audio = packet("47 41 01 10 00 00 01 c0")
        val stamp = i * 270000L
        val v = packet("47 41 00 10 00 00 01 e0 00 00 80 80 05 21 00 01 00 01")
        v[13] = (33L or ((stamp shr 29) and 14)).toByte()
        v[14] = (stamp shr 22).toByte()
        v[15] = ((stamp shr 14) or 1).toByte()
        v[16] = (stamp shr 7).toByte()
        v[17] = ((stamp shl 1) or 1).toByte()
        return (0..3).fold(pat+pmt+audio+v) { a, _ -> a+packet("47 1f ff 10") }
    }

    @Test fun videoPidContinuityMarkersAndSplitPes() {
        val a = clip(5)
        assertEquals(1350000L,TsVideoClock.first(a))
        assertNull(TsVideoClock.first(a.copyOf(1503)))
        for (offset in listOf(0,2,10,188,188+9,188+18,376,564+2,564+13,564+15,564+17)) {
            assertNull(TsVideoClock.first(a.clone().also { it[offset] = (it[offset].toInt() xor 1).toByte() }))
        }
        val split = a.copyOfRange(0,564) +
            packet("47 41 00 30 ad 00").also { a.copyInto(it,178,568,578) } +
            packet("47 01 00 11").also { a.copyInto(it,4,578,582) } + a.copyOfRange(940,1504)
        assertEquals(1350000L,TsVideoClock.first(split))
        split[755] = 18
        assertNull(TsVideoClock.first(split))
        split[568] = -1
        assertNull(TsVideoClock.first(split))
    }

    @Test fun wrapAndAmbiguousBoundary() {
        val end = (1L shl 33)-170
        assertEquals(270270L,TsVideoClock.delta(270100,end))
        assertEquals(-270270L,TsVideoClock.delta(end,270100))
        assertEquals(1,TsVideoClock.locate(270100,end,0,listOf(0L,3003000L)))
        assertNull(TsVideoClock.locate(270100,end,0,listOf(3002000L,3004000L)))
        assertNull(TsVideoClock.locate(0,270100,0,listOf(0L,3003000L)))
    }

    private fun playlist(change: String = "", url: String = root): HlsMediaPlaylist {
        val text = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:3\n")
            if (change == "date") append("#EXT-X-PROGRAM-DATE-TIME:2026-01-01T00:00:00.000Z\n")
            repeat(13) {
                if (change == "cut" && it == 4) append("#EXT-X-DISCONTINUITY\n")
                if (change == "gap" && it == 4) append("#EXT-X-GAP\n")
                val number = if (it == 9 && change=="stale") 22 else it
                append("#EXTINF:3,\n$number.ts\n")
            }
        }
        return HlsPlaylistParser().parse(Uri.parse(url),text.byteInputStream()) as HlsMediaPlaylist
    }

    private fun origin(offset: Long = 1000000L): HlsSceneAudit.Origin {
        val data = (2..6).map(::clip).reduce(ByteArray::plus)
        val hash = MessageDigest.getInstance("SHA-256").digest(data)
        val part = HlsLiveOverlap.Part(RepairSegment("old",9,0,15000000),data.size.toLong(),hash,540000)
        return HlsSceneAudit.Origin(part,offset,null)
    }

    @Test fun onlyCompleteGroupWithExclusionsCanNarrowNaturalLoads() {
        val p = playlist()
        val from = origin()
        val ok = HlsSceneAudit.check(from,p,10,{ true }) { id,_ -> clip(id.sequence.toInt()) }
        assertEquals(Status.UNIQUE,ok.status)
        val proof = checkNotNull(ok.evidence)
        assertTrue(proof.current(p,origin(2000000)))
        assertFalse(proof.current(playlist("stale"),from))
        assertFalse(proof.current(playlist(url="https://example.org/other.m3u8"),from))
        assertFalse(proof.current(p,origin(15000000)))
        val reader = HlsReverseOverlap(from.part,from.offsetUs,null)
        reader.suggest(proof,Long.MAX_VALUE)
        assertNull(reader.destination(p))
        for (i in 2..6) {
            val data = clip(i)
            val transfer = checkNotNull(reader.begin(p,HlsLiveOverlap.identity(p,i),data.size.toLong(),{ true },{}))
            transfer.update(data,0,data.size)
            assertNull(reader.destination(p))
            transfer.complete()
        }
        assertEquals(7000L,reader.destination(p))
        assertNull(reader.destination(playlist("stale")))
    }

    @Test fun duplicateUnseenMissingChangedClockAndCancellationAllFailClosed() {
        val from = origin()
        val p = playlist()
        for (mode in listOf("duplicate","short","order","corrupt","cancel","hint","missing","empty","reset")) {
            var running = true
            val result = HlsSceneAudit.check(from,p,10,{ running }) { id, prefix ->
                val i = id.sequence.toInt()
                when {
                    mode == "duplicate" && i in 8..12 -> clip(i-6)
                    mode == "hint" && !prefix -> null
                    mode == "missing" && i == 3 -> null
                    mode == "short" && i == 3 -> clip(i).copyOf(1503)
                    mode == "empty" && i == 4 -> byteArrayOf()
                    mode == "cancel" && i == 5 -> clip(i).also { running = false }
                    mode == "order" && i == 4 -> clip(5)
                    mode == "corrupt" && i == 5 -> clip(i).also { it[921]++ }
                    mode == "reset" && i == 10 -> clip(0)
                    else -> clip(i)
                }
            }
            assertNull(mode,result.evidence)
        }
        for (case in listOf("gap","cut","date")) {
            val result = HlsSceneAudit.check(HlsSceneAudit.Origin(from.part,1000,0),playlist(case),10,
                { true }) { id,_ -> clip(id.sequence.toInt()) }
            assertNull(result.evidence)
        }
        val unseen = HlsSceneAudit.check(from,p,12,{true}) { id,_ ->
            val i = id.sequence.toInt()
            if (i in 7..11) clip(i-5) else clip(i)
        }
        assertEquals(Status.AMBIGUOUS,unseen.status)
    }

    @Test fun onlyImmutableCompleteResponsesPermitAReviewToBeReused() {
        for (mode in listOf("complete","ignore","timeout","denied","mutable","redirect","truncated","private")) {
            var at = 0L
            val body = buildString {
                append("#EXTM3U\n#EXT-X-TARGETDURATION:3\n")
                repeat(13) { append("#EXTINF:3,\n$it.ts\n") }
            }.toByteArray()
            val base = OkHttpClient.Builder().addInterceptor { chain ->
                val req = chain.request()
                val prefix = req.header("Range") != null
                val manifest = req.url.toString()==root
                val data = if (manifest) body else clip(req.url.encodedPath.drop(1).substringBefore(".").toInt())
                val code = when {
                    mode=="denied" -> 403
                    mode=="redirect" -> 302
                    prefix && mode!="ignore" -> 206
                    else -> 200
                }
                if (mode=="timeout") at += 2000
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).message("fixture").code(code)
                    .header("Cache-Control",when (mode) {
                        "mutable" -> "public"
                        "private" -> "no-store"
                        else -> "public, immutable"
                    })
                    .header("Content-Length",data.size.toString())
                    .apply { if (code==206) header("Content-Range","bytes 0-1503/1504") }
                    .body((if (mode=="truncated") data.copyOf(5) else data).toResponseBody()).build()
            }.build()
            val probe = HlsSceneProbe(root.toHttpUrl(),base) { at }
            val result = probe.run(origin())
            assertEquals(mode,mode=="complete",result.evidence != null && probe.immutable)
            assertTrue(probe.requests <= HlsSceneProbe.MAX_CALLS && probe.bytes <= HlsSceneProbe.MAX_BYTES)
            if (mode=="ignore") assertEquals(body.size,probe.bytes)
            if (mode=="complete") assertEquals(body.size+(probe.requests-1)*1504,probe.bytes)
        }
    }

    @Test fun selectedVariantIsNotPermissionToRepair() {
        val text = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=250000,CODECS=\"avc1.42e01e,mp4a.40.2\"\na.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS=\"avc1.42e01e,mp4a.40.2\"\nb.m3u8\n"
        fun manifest(url: String, audio: Boolean = false): HlsManifest {
            val body = if (!audio) text else text.replace("BANDWIDTH=","AUDIO=\"a\",BANDWIDTH=").replace("#EXTM3U\n",
                "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,LANGUAGE=\"pt\",CHANNELS=\"2\",CHARACTERISTICS=\"public.accessibility.describes-video\",GROUP-ID=\"a\",NAME=\"a\",URI=\"audio.m3u8\"\n")
            val m = HlsPlaylistParser().parse(Uri.parse(root),body.byteInputStream()) as HlsMultivariantPlaylist
            return HlsManifest::class.java.declaredConstructors.single().apply { isAccessible = true }
                .newInstance(m,playlist(url=url)) as HlsManifest
        }
        val selected = manifest(root)
        assertTrue(HlsSceneAudit.selected(selected))
        val first = "https://example.org/0.ts"
        assertNull(selected.repairSegment(first))
        val overlap = HlsLiveOverlap().apply { observeLive(); applied(selected) }
        val data = clip(1)
        val reader = checkNotNull(overlap.begin(first,data.size.toLong()))
        reader.read(data,0,335)
        reader.read(data,335,data.size-335)
        assertEquals(270000L,overlap.origin(selected,200)?.part?.pts)
        assertNull(overlap.capture(selected,200,true))
        overlap.applied(manifest("https://example.org/b.m3u8"))
        assertNull(overlap.origin(selected,200))
        assertFalse(HlsSceneAudit.selected(manifest("https://example.org/c.m3u8")))
        assertFalse(HlsSceneAudit.selected(manifest(root,true)))
        assertTrue(HlsLiveOverlap.safeTail(selected.mediaPlaylist,31500000))
        assertFalse(HlsLiveOverlap.safeTail(selected.mediaPlaylist,31500001))
    }

    @Test fun coverWaitsForDecisionAndPostSeekFrameButAlwaysAllowsExit() {
        val gate = LiveFrameGate()
        gate.rendered(100)
        assertFalse(gate.release(true))
        gate.decide(120)
        gate.rendered(119)
        assertFalse(gate.release(true))
        gate.rendered(128)
        assertFalse(gate.release(false))
        assertTrue(gate.release(true))
        assertFalse(gate.release(true))
        assertTrue(LiveFrameGate().release(false,true))
    }

    @Test fun rangesPrivacyAndBudgetAreStrict() {
        val base = root.toHttpUrl()
        for (url in listOf("http://example.org/a","https://example.org:9443/a","https://test.example.org/a",
            "https://example.org/a?k=secret","https://name:secret@example.org/a")) {
            assertFalse(HlsSceneProbe.allowed(base,url.toHttpUrl()))
        }
        fun reply(code: Int, cache: String = "public", range: String = "bytes 0-1503/3008") =
            Response.Builder().code(code).protocol(Protocol.HTTP_1_1).message("test")
                .request(Request.Builder().url(root).build()).header("Content-Length","1504")
                .header("Content-Range",range).header("Cache-Control",cache).body(clip(1).toResponseBody()).build()
        assertEquals(1504,HlsSceneProbe.acceptedLength(reply(206),true,1504))
        for (code in listOf(200,302,403,404,416,503)) assertNull(HlsSceneProbe.acceptedLength(reply(code),true,1504))
        assertNull(HlsSceneProbe.acceptedLength(reply(206),true,1503))
        assertNull(HlsSceneProbe.acceptedLength(reply(206,"no-store"),true,1504))
        assertNull(HlsSceneProbe.acceptedLength(reply(206,range="bytes 1-1504/3008"),true,1504))
        val clock = longArrayOf(10)
        val probe = HlsSceneProbe(base,OkHttpClient()) { clock[0] }
        clock[0] += HlsSceneProbe.MAX_MS
        assertFalse(probe.active())
        assertEquals(Status.EXPIRED,probe.run(origin()).status)
        probe.cancel()
        assertEquals(Status.CANCELLED,probe.run(origin()).status)
        assertEquals(0,probe.requests)
    }
}
