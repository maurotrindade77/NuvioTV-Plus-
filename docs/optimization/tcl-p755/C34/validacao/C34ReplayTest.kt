package com.nuvio.tv.ui.screens.player
import android.net.Uri
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.*
import java.io.File
import org.junit.*
import org.junit.Assert.*

class C34ReplayTest {
    private val fixture = PlaybackRedirectTest()
    @Before fun setup() = fixture.installUriFixture()
    @After fun close() = fixture.removeUriFixture()
    private fun list(first: Int, step: Int): HlsManifest {
        val root = "https://example.org/$step.m3u8"
        val contents = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:${step*3}\n#EXT-X-MEDIA-SEQUENCE:${first/step}\n")
            repeat(if (step == 1) 20 else 10) {
                append("#EXTINF:${if(step==1) "3.003" else "15.015"},\n/$step/${first+it*step}.ts\n")
            }
        }
        val p = HlsPlaylistParser().parse(Uri.parse(root),contents.byteInputStream()) as HlsMediaPlaylist
        return HlsManifest::class.java.declaredConstructors.single().apply { isAccessible = true }
            .newInstance(HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(root),p) as HlsManifest
    }
    private fun segment(i: Int) = File(System.getenv("MEDIA"),"%05d.ts".format(i)).readBytes()

    // After a pause the first GET was 57. Replay the actual scene with an ideal
    // complete read of every requested segment, then add 56 as a control only.
    @Test fun pause() {
        val a = list(52,1)
        val b = list(20,5)
        val block = (55..59).map(::segment).reduce(ByteArray::plus)
        for (pos in listOf(18200L,17580L)) for (start in listOf(57,56)) {
            val first = HlsLiveOverlap()
            first.applied(a)
            first.timeShifted()
            for (i in start..71) {
                val bytes = segment(i)
                first.begin("https://example.org/1/$i.ts",bytes.size.toLong())!!
                    .read(bytes,0,bytes.size)
            }
            val evidence = first.capture(a,pos)
            val second = HlsLiveOverlap()
            second.expect(evidence)
            second.applied(b)
            second.begin("https://example.org/5/55.ts",block.size.toLong())?.read(block,0,block.size)
            val hit = evidence?.destination(b.mediaPlaylist,a.mediaPlaylist,pos)
            println("pause pos=$pos first=$start match=$hit")
            if (start == 57) assertNull(hit) else assertEquals(pos + (52-20)*3003L,hit)
        }
    }

    @Test fun replay() {
        val candidate = System.getenv("EDITION") == "C34"
        val rows = File(System.getenv("WINDOWS")).readLines().drop(1)
        val bytes = (50..72).associateWith(::segment)
        val block = (55..59).map { bytes.getValue(it) }.reduce(ByteArray::plus)
        val player = io.mockk.mockk<androidx.media3.exoplayer.ExoPlayer>()
        val controller = io.mockk.mockk<PlayerRuntimeController>(relaxed = true)
        val timeline = io.mockk.mockk<androidx.media3.common.Timeline>()
        val session = PlaybackRecoverySession()
        io.mockk.every { controller._exoPlayer } returns player
        io.mockk.every { controller.playbackRecoverySession } returns session
        io.mockk.every { player.isCurrentMediaItemLive } returns true
        io.mockk.every { player.isCurrentMediaItemDynamic } returns true
        io.mockk.every { player.currentMediaItemIndex } returns 0
        io.mockk.every { player.currentTimeline } returns timeline
        io.mockk.every { timeline.windowCount } returns 1
        io.mockk.every { timeline.getWindow(0,any()) } answers {
            secondArg<androidx.media3.common.Timeline.Window>().apply { defaultPositionUs = 51_051_000 }
        }
        val preview = HlsLiveOverlap::class.java.declaredMethods.singleOrNull { it.name.startsWith("preview") }
        assertEquals(candidate,preview!=null)
        val b = list(20,5)
        for (race in listOf("normal","lateA","lateB","both","corrupt","cancel")) {
            var correct = 0
            var original = -1L
            for (line in rows) {
                val row = line.split(',')
                val a = list(row[3].toInt(),1)
                val pos = row[4].toLong()
                val target = row[5].toLong()
                val first = HlsLiveOverlap()
                io.mockk.every { controller.exoHttpAttempt!!.hls!!.repair.overlap } returns first
                first.applied(list(row[6].substringBefore(" ").toInt()-5,1))
                controller.recordLiveSeekIntent(player,18000)
                for ((i,clip) in row[6].split(" ").map { it.toInt() }.withIndex()) {
                    if (i!=0 || race !in listOf("lateA","both")) first.timeShifted()
                    if (clip>=70) first.applied(a)
                    val s = bytes.getValue(clip)
                    first.begin("https://example.org/1/$clip.ts",s.size.toLong())?.read(s,0,s.size)
                }
                first.applied(a)
                val proof = first.capture(a,pos)
                val second = HlsLiveOverlap()
                second.expect(proof)
                if (race=="cancel") second.expect(null)
                // Synchronous callback from Media3 is simulated by passing its real HLS manifest.
                // The application callback comes after open in lateB and both.
                preview?.invoke(second,b)
                if (race !in listOf("lateB","both")) second.applied(b)
                val reader = second.begin("https://example.org/5/55.ts",block.size.toLong())
                val payload = if (race=="corrupt") block.copyOf().apply { this[lastIndex]++ } else block
                reader?.read(payload,0,payload.size)
                second.applied(b)
                val match = proof?.destination(b.mediaPlaylist,a.mediaPlaylist,pos)
                if (match != null) {
                    assertEquals(target,match)
                    correct++
                }
                if (row[7]=="0") original = match ?: -1L
            }
            println("replay $race n=${rows.size} matches=$correct original=$original")
            if (race=="corrupt" || race=="cancel") assertEquals(0,correct)
            else if (candidate || race=="normal") assertEquals(12,correct)
        }
    }
}
