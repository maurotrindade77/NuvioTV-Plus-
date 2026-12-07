package com.nuvio.tv.ui.screens.player

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class PlaybackSourceTimelineIntegrationTest {
    @Test fun realLiveTimelineThenHttp200ClipDispatchesRecoveryWithoutPlayerError() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val silence = instrumentation.context.assets.open("c11-silence.ts").use { it.readBytes() }
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:2
            #EXT-X-MEDIA-SEQUENCE:1
            #EXTINF:2,
            /segment.ts
            #EXTINF:2,
            /segment.ts
            #EXTINF:2,
            /segment.ts
        """.trimIndent() + "\n"
        MockWebServer().use { http ->
            val clipRequests = AtomicInteger()
            http.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    "/live.m3u8", "/renewed.m3u8" -> MockResponse()
                        .setHeader("Content-Type", "application/vnd.apple.mpegurl").setBody(playlist)
                    "/clip.ts", "/segment.ts" -> {
                        if (request.path == "/clip.ts") clipRequests.incrementAndGet()
                        MockResponse().setHeader("Content-Type", "video/mp2t").setBody(Buffer().write(silence))
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
            http.start()
            val established = CountDownLatch(1)
            val renewed = CountDownLatch(1)
            val fatalError = AtomicReference<PlaybackException?>()
            val renewals = AtomicInteger()
            val continuity = PlaybackSourceContinuity()
            lateinit var player: ExoPlayer
            var attempt = 1L
            instrumentation.runOnMainSync {
                player = ExoPlayer.Builder(instrumentation.targetContext).build()
                player.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        val live = player.isCurrentMediaItemLive
                        val dynamic = player.isCurrentMediaItemDynamic
                        continuity.observeWindow(attempt, true, live, dynamic, player.duration)
                        if (state == Player.STATE_READY && live && dynamic) {
                            if (attempt == 1L) established.countDown()
                            if (attempt == 3L) renewed.countDown()
                        }
                        continuity.dispatchEnd(state, true, false, live, dynamic, player.duration) {
                            if (it == PlaybackSourceContinuity.UnexpectedEnd.LIVE) {
                                renewals.incrementAndGet()
                                attempt = 3L
                                player.setMediaItem(MediaItem.fromUri(http.url("/renewed.m3u8").toString()))
                                player.prepare()
                            }
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        fatalError.set(error)
                    }
                })
                player.setMediaItem(MediaItem.fromUri(http.url("/live.m3u8").toString()))
                player.prepare()
                player.play()
            }
            try {
                assertTrue("Live source never reached READY", established.await(25, TimeUnit.SECONDS))
                assertEquals(0, renewals.get())
                instrumentation.runOnMainSync {
                    attempt = 2L
                    player.setMediaItem(MediaItem.fromUri(http.url("/clip.ts").toString()))
                    player.prepare()
                }
                assertTrue("Clip ENDED did not lead back to READY on a live window", renewed.await(30, TimeUnit.SECONDS))
                assertEquals(1, renewals.get())
                assertTrue(clipRequests.get() > 0)
                assertNull(fatalError.get())
            } finally {
                instrumentation.runOnMainSync { player.release() }
            }
        }
    }
}
