package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Offline live timeline. Verify the actual Media3 requests, not just the computed target. */
@RunWith(AndroidJUnit4::class)
class C41ReturnAndroidTest {
    @Test fun firstFiveLoadsThenConfirmedPositionOrDefault() = verifyReturn(false)
}

@RunWith(AndroidJUnit4::class)
class C43ReturnAndroidTest {
    @Test fun naturalFiveLoadsAtHistoricalTimesOrStalled() = verifyReturn(true)
}

private fun verifyReturn(natural: Boolean) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context = instrumentation.targetContext
    val url = "https://example.org/live.m3u8"
    val clips = (52..71).associateWith {
        File(context.filesDir,"timeline/${it.toString().padStart(5,'0')}.ts").readBytes()
    }
    val text = buildString {
        append("#EXTM3U\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:52\n")
        if (natural) {
            append("#EXT-X-PROGRAM-DATE-TIME:2026-01-01T00:00:00Z\n")
            append("#EXT-X-START:TIME-OFFSET=9.009\n")
        }
        for (i in clips.keys) append("#EXTINF:3.003,\n$i.ts\n")
    }
    val playlist = HlsPlaylistParser().parse(Uri.parse(url),text.byteInputStream()) as HlsMediaPlaylist
    val data = (55..59).map { clips.getValue(it) }.reduce(ByteArray::plus)
    val part = HlsLiveOverlap.Part(RepairSegment("old",11,0,15_015_000),data.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(data),TsVideoClock.first(data))
    val epoch = if (natural) playlist.startTimeUs + 9_009_000L else null
    val from = HlsSceneAudit.Origin(part,6_313_000L,epoch)
    val audit = HlsSceneAudit.check(from,playlist,17,{true}) { id,prefix ->
        val bytes = clips.getValue(id.sequence.toInt())
        if (prefix) bytes.copyOf(TsVideoClock.PREFIX) else bytes
    }
    val evidence = checkNotNull(audit.evidence) { audit.status }
    for (expire in listOf(false,true)) {
        val reads = CopyOnWriteArrayList<Int>()
        val clock = AtomicLong()
        val reverse = HlsReverseOverlap(part,from.offsetUs,epoch,clock::get)
        val proof = HlsLiveOverlap.Proof(true,reverse) { _,_ -> null }
        reverse.manualStart = proof.startup
        if (!natural) reverse.suggest(evidence,1600L)
        val overlap = HlsLiveOverlap().apply { observeLive(); expect(proof) }
        val factory = DataSource.Factory {
            val child = ByteArrayDataSource { uri ->
                if (uri.toString() == url) text.toByteArray()
                else clips.getValue(uri.lastPathSegment!!.removeSuffix(".ts").toInt())
            }
            object : DataSource by child {
                var body: HlsLiveOverlap.Reader? = null
                override fun open(dataSpec: DataSpec): Long {
                    val size = child.open(dataSpec)
                    if (dataSpec.uri.toString() != url) {
                        val i = dataSpec.uri.lastPathSegment!!.removeSuffix(".ts").toInt()
                        reads.add(i)
                        if (natural && i in 55..59) {
                            clock.set(if (expire && i == 59) 2200L else
                                listOf(0L,120L,734L,1112L,1408L)[i-55])
                        } else if (!natural && expire && i == 59) clock.set(1600L)
                        body = overlap.begin(dataSpec.uri.toString(),size)
                    }
                    return size
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    val n = child.read(buffer,offset,length)
                    if (n > 0) body?.read(buffer,offset,n)
                    return n
                }
                override fun close() {
                    body?.closed()
                    body = null
                    child.close()
                }
            }
        }
        val source = HlsMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(url))
        val ready = CountDownLatch(1)
        lateinit var player: ExoPlayer
        instrumentation.runOnMainSync {
            player = ExoPlayer.Builder(context).build()
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) ready.countDown()
                }
                override fun onPlayerError(error: PlaybackException) = ready.countDown()
            })
            player.setMediaSource(overlap.observeFirstTimeline(source))
            player.prepare()
        }
        try {
            val finished = ready.await(15,TimeUnit.SECONDS)
            var position = -1L
            instrumentation.runOnMainSync {
                if (player.playbackState == Player.STATE_READY) position = player.currentPosition
            }
            val info = "reads=$reads result=${reverse.admission} status=${reverse.status} position=$position"
            assertTrue(info,finished)
            assertEquals(info,(55..59).toList(),reads.take(5))
            assertEquals(info,if (expire) "EXPIRED" else "CONFIRMED",reverse.admission)
            assertEquals(info,natural,reverse.natural)
            if (expire && natural) assertEquals(info,9009L,position)
            else if (expire) assertTrue(info,position in 48_000L..54_100L)
            else assertEquals(info,15_322L,position)
        } finally {
            instrumentation.runOnMainSync { player.release() }
        }
    }
}
