@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.debug.TclPlaybackFixtureActivity
import com.nuvio.tv.ui.theme.NuvioTheme
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Test

/** Disposable TV emulator only. Uses the same numbered episode and C17 MP4 on C43 and C44. */
class C44VodSeekAndroidTest {
    @Test fun directRangeAndResume() = runEpisode(false)
    @Test fun transient502AndResume() = runEpisode(true)

    private fun runEpisode(failOnce: Boolean) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val bytes = inst.context.assets.open("c17-vod.mp4").use { it.readBytes() }
        val id = "c44-vod-${SystemClock.elapsedRealtime()}"
        val armed = AtomicBoolean()
        val failures = AtomicInteger()
        val partial = AtomicInteger()
        val firstPtsUs = AtomicLong(-1)
        val target = 142_138L
        val range = Regex("bytes=([0-9]+)-([0-9]*)")
        MockWebServer().use { http ->
            http.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val raw = request.getHeader("Range")
                    val match = raw?.let { range.matchEntire(it) }
                    val from = match?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    val end = minOf(bytes.lastIndex, match?.groupValues?.get(2)?.toIntOrNull() ?: bytes.lastIndex)
                    if (raw != null && match == null || from > end) return MockResponse().setResponseCode(416)
                    val head = request.method == "HEAD"
                    // Only arm the read at the rewind point. Ignore HEAD, startup and outstanding forward loads.
                    val rewind = armed.get() && !head && from in (bytes.size * 16 / 100)..(bytes.size * 19 / 100)
                    if (rewind && failOnce && failures.compareAndSet(0, 1)) return MockResponse().setResponseCode(502)
                    val reply = MockResponse().setHeader("Content-Type", "video/mp4")
                        .setHeader("Accept-Ranges", "bytes").setHeader("ETag", "\"c44\"")
                    if (match != null) reply.setResponseCode(206).setHeader("Content-Range", "bytes $from-$end/${bytes.size}")
                    val count = end - from + 1
                    if (head) return reply.setHeader("Content-Length", count)
                    if (rewind) partial.incrementAndGet()
                    return reply.setBody(Buffer().write(bytes, from, count)).throttleBody(65_536, 150, TimeUnit.MILLISECONDS)
                }
            }
            http.start()
            val intent = Intent(inst.targetContext, TclPlaybackFixtureActivity::class.java).apply {
                putExtra("streamUrl", http.url("/episode.mp4").toString())
                putExtra("contentId", id)
                putExtra("videoId", "$id:4:7")
                putExtra("contentType", "series")
                putExtra("season", "4")
                putExtra("episode", "7")
                putExtra("title", "C44 VOD")
                putExtra("startFromBeginning", "true")
            }
            withPlayer(intent) { scenario, c ->
                scenario.await("seekable audio and video") {
                    c._exoPlayer?.let { it.isPlaying && it.isCurrentMediaItemSeekable &&
                        it.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO) &&
                        it.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO) } == true
                }
                scenario.onActivity { c.onEvent(PlayerEvent.OnSeekTo(152_000), false) }
                scenario.await("start of rewind") {
                    c._exoPlayer?.let { it.isPlaying && it.currentPosition in 152_288L..157_000L } == true
                }
                val start = SystemClock.elapsedRealtime()
                fun note(detail: String) = Log.i("C44Vod", "fault=$failOnce ms=${SystemClock.elapsedRealtime()-start} $detail")
                scenario.onActivity {
                    val p = checkNotNull(c._exoPlayer)
                    p.addListener(object : Player.Listener {
                        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo,
                            newPosition: Player.PositionInfo, reason: Int) {
                            note("reason=$reason from=${oldPosition.positionMs} to=${newPosition.positionMs}")
                        }
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            note("state=$playbackState p=${p.currentPosition} reserve=${p.totalBufferedDuration}")
                        }
                        override fun onRenderedFirstFrame() { note("frame p=${p.currentPosition}") }
                    })
                    p.addAnalyticsListener(object : AnalyticsListener {
                        override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
                            note("audio p=${eventTime.eventPlaybackPositionMs}")
                        }
                    })
                    p.setVideoFrameMetadataListener { pts, _, _, _ ->
                        if (partial.get() > 0 && firstPtsUs.compareAndSet(-1, pts)) note("firstScheduledVideoUs=$pts")
                    }
                    armed.set(true)
                    note("origin=${p.currentPosition} target=$target reserve=${p.totalBufferedDuration}")
                    c.onEvent(PlayerEvent.OnSeekBy(target - p.currentPosition), false)
                }
                scenario.await("post-seek playback") {
                    c._exoPlayer?.let { it.isPlaying && it.currentPosition in 143_000L..150_000L &&
                        (it.videoDecoderCounters?.renderedOutputBufferCount ?: 0) > 0 &&
                        (it.audioDecoderCounters?.renderedOutputBufferCount ?: 0) > 0 } == true
                }
                armed.set(false)
                check(partial.get() > 0 && failures.get() == (if (failOnce) 1 else 0))
                // The synthetic file has a two-second GOP. Distinguish a scheduled PTS from an actual frame.
                check(firstPtsUs.get() in 140_000_000L..144_000_000L) { "video PTS ${firstPtsUs.get()}" }
                scenario.onActivity {
                    note("play=${c._exoPlayer?.currentPosition} 502=${failures.get()} partial=${partial.get()}")
                    c.saveWatchProgress()
                }
                val saved = runBlocking {
                    withTimeout(8_000L) {
                        c.watchProgressRepository.getEpisodeProgress(id, 4, 7, c.profileId)
                            .first { it?.position in 140_000L..151_000L }?.position
                    }
                }
                note("saved=$saved")
            }
            intent.putExtra("startFromBeginning", "false")
            withPlayer(intent) { scenario, c ->
                scenario.await("reopened episode") {
                    c._exoPlayer?.let { it.isPlaying && it.currentPosition > 1_000 } == true
                }
                scenario.onActivity {
                    val position = checkNotNull(c._exoPlayer).currentPosition
                    Log.i("C44Vod", "fault=$failOnce reopenedMs=$position")
                    check(position in 135_000L..160_000L && !c.hasMarkedCurrentEpisodeCompleted)
                }
            }
        }
    }

    private fun ActivityScenario<TclPlaybackFixtureActivity>.await(label: String, ready: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 25_000
        while (SystemClock.elapsedRealtime() < end) {
            var ok = false
            onActivity { ok = ready() }
            if (ok) return
            Thread.sleep(100)
        }
        error("Timed out waiting for $label")
    }

    private fun withPlayer(intent: Intent, run: (ActivityScenario<TclPlaybackFixtureActivity>, PlayerRuntimeController) -> Unit) {
        ActivityScenario.launch<TclPlaybackFixtureActivity>(intent).use { scenario ->
            lateinit var host: TclPlaybackFixtureActivity
            scenario.onActivity { host = it }
            val mode = host.playerPreferences.playbackHttpMode
            val original = runBlocking {
                withTimeout(8_000L) {
                    host.profileManager.activeProfileReady.first { it }
                    mode.awaitPolicy().mode
                }
            }
            fun setMode(value: PlaybackHttpMode) = runBlocking {
                mode.save(value)
                withTimeout(8_000L) { mode.state.first { it.policy?.mode == value && !it.saving } }
            }
            var controller: PlayerRuntimeController? = null
            try {
                setMode(PlaybackHttpMode.ALLOW)
                scenario.onActivity { activity ->
                    val model = ViewModelProvider(activity)[PlayerViewModel::class.java]
                    controller = model.controller
                    activity.setContent { NuvioTheme { PlayerScreen(viewModel = model, onBackPress = { _, _, _, _, _ -> }) } }
                    model.attachHostActivity(activity)
                    model.startInitialPlaybackIfNeeded()
                }
                run(scenario, checkNotNull(controller))
            } finally {
                try { scenario.onActivity { controller?.stopAndRelease() } } finally { setMode(original) }
            }
        }
    }
}
