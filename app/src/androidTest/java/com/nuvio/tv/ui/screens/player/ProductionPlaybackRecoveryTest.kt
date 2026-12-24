package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.content.Intent
import com.nuvio.tv.data.local.LiveTvLists
import com.nuvio.tv.data.local.LiveChannel
import com.nuvio.tv.data.local.liveOrigin
import android.net.ConnectivityManager
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.platform.ComposeView
import com.nuvio.tv.ui.screens.livetv.LiveTvContent
import com.nuvio.tv.ui.screens.livetv.TvGuide
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.R
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.mapper.toDomain
import com.nuvio.tv.debug.TclPlaybackFixtureActivity
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.ui.theme.NuvioTheme
import java.net.Inet4Address
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class ProductionPlaybackRecoveryTest {
    @get:Rule val compose = createEmptyComposeRule()

    // C17 diagnostics only. Use a disposable Android TV emulator without accounts.
    @Test(timeout = 105_000)
    fun c17MovieHealthySeek() = c17Probe("movie", "healthy")

    @Test(timeout = 105_000)
    fun c17SeriesTransient406() = c17Probe("series", "transient")

    @Test(timeout = 105_000)
    fun c17SeriesPersistent406Switch() = c17Probe("series", "persistent")

    @Test(timeout = 105_000)
    fun c17MoviePersistent406Switch() = c17Probe("movie", "persistent")

    @Test(timeout = 105_000)
    fun c17SeriesShortRewindKeys() = c17Probe("series", "rewind")

    @Test(timeout = 105_000)
    fun c17SeriesShortLeftKeys() = c17Probe("series", "left")

    @Test(timeout = 120_000)
    fun c17SeriesOrderedRefusal() = c17Probe("series", "ordered")

    @Test(timeout = 120_000)
    fun c17MovieDirect206() = c17Probe("movie", "direct")

    @Test(timeout = 120_000)
    fun c17MovieInterruptAtEighty() = c17Probe("movie","eighty")

    @Test(timeout = 120_000)
    fun c17SeriesRefusalExitAndResume() = c17Probe("series", "exit")

    @Test(timeout = 120_000)
    fun c17MoviePausedCancelAndHeldReverse() = c17Probe("movie", "paused")

    @Test(timeout = 120_000)
    fun c17MovieServerIgnoresRange() = c17Probe("movie", "ignore")

    @Test(timeout = 120_000)
    fun c17MovieParallel() = c17Probe("movie", "parallel")

    @Test(timeout = 120_000)
    fun c17MovieCache() = c17Probe("movie", "cache")

    @Test(timeout = 120_000)
    fun c17MovieLateResponse() = c17Probe("movie", "late")

    @Test(timeout = 120_000)
    fun c17MovieLateResponseReversed() = c17Probe("movie", "reverse")

    private fun c17Probe(kind: String, mode: String) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val bytes = inst.context.assets.open("c17-vod.mp4").use { it.readBytes() }
        val id = "c17-$kind-$mode-${SystemClock.elapsedRealtime()}"
        val eighty = mode == "eighty"
        val interrupted = mode in setOf("ordered", "exit")
        val late = mode == "late" || mode == "reverse"
        val persistent = mode == "persistent" || interrupted || late
        val lateDelivery = AtomicBoolean()
        val finalBand = AtomicInteger()
        val waiting = AtomicBoolean()
        val releaseLate = java.util.concurrent.CountDownLatch(1)
        val candidate = inst.targetContext.packageManager.getPackageInfo(inst.targetContext.packageName,0).versionCode > 1101
        val ignored = AtomicInteger()
        val armed = AtomicBoolean()
        val denied = AtomicInteger()
        val eligible = AtomicInteger()
        val bGets = AtomicInteger()
        val bRanges = AtomicInteger()
        val bActive = AtomicBoolean()
        val oldCalls = AtomicInteger()
        val startTime = SystemClock.elapsedRealtime()
        fun note(s: String) {
            android.util.Log.i("C17Vod", "$kind $mode t=${SystemClock.elapsedRealtime()-startTime} $s")
        }
        MockWebServer().use { http ->
            http.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = when (val raw = request.requestUrl?.encodedPath) {
                        "/a.mp4" -> if (mode == "reverse") "/b.mp4" else raw
                        "/b.mp4" -> if (mode == "reverse") "/a.mp4" else raw
                        else -> raw
                    }
                    val head = request.method == "HEAD"
                    if (path == "/a.mp4" && mode != "direct") {
                        note("redirect=302")
                        return MockResponse().setResponseCode(302).setHeader("Location", "/data.mp4")
                    }
                    if (path != "/a.mp4" && path != "/data.mp4" && path != "/b.mp4") return MockResponse().setResponseCode(404)
                    val range = request.getHeader("Range")
                    val match = range?.let { Regex("bytes=([0-9]+)-([0-9]*)").matchEntire(it) }
                    val from = match?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    val end = minOf(match?.groupValues?.get(2)?.toLongOrNull() ?: bytes.lastIndex.toLong(),
                        bytes.lastIndex.toLong())
                    if ((range != null && match == null) || from > end) {
                        return MockResponse().setResponseCode(416).setHeader("Content-Range","bytes */${bytes.size}")
                    }
                    if (!head) note("getB=${path == "/b.mp4"} from=$from end=$end ranged=${match != null}")
                    if (!head && path == "/b.mp4") {
                        bGets.incrementAndGet()
                        if (from > 0) bRanges.incrementAndGet()
                    }
                    if (!head && path == "/data.mp4") {
                        if (bActive.get()) oldCalls.incrementAndGet()
                        val inFaultBand = from > bytes.size / 3 && from < bytes.size * 3 / 4
                        if (armed.get() && inFaultBand && (persistent || mode == "transient")) {
                            // In the transient case only fault the last destination.
                            val n = if (mode == "transient" && from >= bytes.size * 3 / 5) 3
                                else eligible.incrementAndGet()
                            if (persistent || n <= 2) {
                                denied.incrementAndGet()
                                note("A response=406 ordinal=$n offset=$from")
                                if (late && from < bytes.size * 3 / 5 && finalBand.incrementAndGet() >= 2 && waiting.compareAndSet(false,true)) {
                                    releaseLate.await(18,TimeUnit.SECONDS)
                                    Thread.sleep(350)
                                    lateDelivery.set(bActive.get())
                                    note("lateResponseAfterSwitch="+lateDelivery.get())
                                }
                                return MockResponse().setResponseCode(406).setHeadersDelay(100, TimeUnit.MILLISECONDS)
                            }
                        }
                    }
                    val count = (end-from+1).toInt()
                    val response = MockResponse().setHeader("Content-Type","video/mp4")
                        .setHeader("Accept-Ranges","bytes")
                    if (mode == "ignore" && from > 0 && !head) {
                        ignored.incrementAndGet()
                        note("200 ignoring Range")
                        return MockResponse().setHeader("Content-Type","video/mp4").setBody(Buffer().write(bytes))
                    }
                    if (range != null) response.setResponseCode(206)
                        .setHeader("Content-Range", "bytes $from-$end/${bytes.size}")
                    if (head) return response.setHeader("Content-Length", count)
                    if (eighty && armed.get() && from>bytes.size*0.7 && count>16384 && denied.compareAndSet(0,1)) {
                        note("interruptedAt80 offset=$from")
                        return response.setBody(Buffer().write(bytes, from.toInt(),8192))
                            .setHeader("Content-Length",count)
                            .setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AT_END)
                    }
                    return response.setBody(Buffer().write(bytes, from.toInt(), count))
                        .throttleBody(64 * 1024L, 200, TimeUnit.MILLISECONDS)
                }
            }
            http.start()
            val a = http.url(if (mode == "reverse") "/b.mp4" else "/a.mp4").toString()
            val b = http.url(if (mode == "reverse") "/a.mp4" else "/b.mp4").toString()
            val intent = Intent(context, TclPlaybackFixtureActivity::class.java).apply {
                putExtra("streamUrl", a)
                putExtra("contentId", id)
                putExtra("videoId", if (kind == "series") "$id:4:7" else id)
                putExtra("title", "C17 VOD")
                putExtra("contentType", kind)
                putExtra("startFromBeginning", "true")
                if (kind == "series") {
                    putExtra("season", "4")
                    putExtra("episode", "7")
                }
            }
            ActivityScenario.launch<TclPlaybackFixtureActivity>(intent).use initial@{ scenario ->
                val (model, originalMode) = scenario.prepareFixturePlayer()
                val c = model.controller
                val pref = c.deviceLocalPlayerPreferences.playbackHttpMode
                val store = c.playerSettingsDataStore
                val options = if (mode == "parallel" || mode == "cache") runBlocking {
                    val settings = store.playerSettings.first()
                    store.setVodCacheEnabled(mode == "cache")
                    store.setUseParallelConnections(mode == "parallel")
                    store.setParallelNetworkEnabled(mode == "parallel")
                    settings
                } else null
                val isRemote = mode == "left" || mode == "rewind"
                val observedSeeks = java.util.concurrent.CopyOnWriteArrayList<Long>()
                fun readSaved(): Long? = runBlocking {
                    withTimeout(4_000L) {
                        val repo = c.watchProgressRepository
                        val progress = if (kind == "series") repo.getEpisodeProgress(id,4,7,c.profileId)
                            else repo.getProgress(id,c.profileId)
                        progress.first()?.position
                    }
                }
                fun reported406(): Int = c.attemptDiagnostics.current(c.playbackHttpConsent.generation)
                    ?.snapshot(SystemClock.elapsedRealtime())?.events?.count {
                        it.kind == AttemptEvent.LOAD_ERROR && it.failure?.http == 406
                    } ?: 0
                fun observe(label: String) {
                    val saved = readSaved()
                    val posted = SystemClock.elapsedRealtime()
                    scenario.onActivity {
                        val p = c._exoPlayer
                        val usage = c.usageVisit?.snapshot(SystemClock.elapsedRealtime())?.item
                        note("$label mediaBytesRead=${usage?.bytes} meterAttempts=${usage?.attempts} logged406=${reported406()} mainMs=${SystemClock.elapsedRealtime()-posted} saved=$saved " +
                            "position=${p?.currentPosition} ready=${p?.playbackState == Player.STATE_READY} " +
                            "playing=${p?.isPlaying} spinner=${c.uiState.value.isBuffering} " +
                            "generation=${c.playbackHttpConsent.generation} completed=${c.hasMarkedCurrentEpisodeCompleted}")
                    }
                }
                try {
                    scenario.showPlayer(model)
                    scenario.awaitPlayback(c, "C17 initial video") {
                        _exoPlayer?.let { it.isPlaying && it.isCurrentMediaItemSeekable &&
                            it.duration >= 899_000 && it.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO) &&
                            it.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO) && it.currentPosition > 300 } == true
                    }
                    scenario.onActivity { c.onEvent(PlayerEvent.OnSeekTo(if (eighty) 310_000L else 690_000L), false) }
                    scenario.awaitPlayback(c, "C17 stable initial position") {
                        _exoPlayer?.let { it.isPlaying && it.currentPosition in (if (eighty) 311_000L..330_000L else 691_000L..710_000L) } == true
                    }
                    var before = 0L
                    scenario.onActivity {
                        c.hideControls()
                        val p = checkNotNull(c._exoPlayer)
                        p.addListener(object : Player.Listener {
                            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo,
                                newPosition: Player.PositionInfo, reason: Int) {
                                if (reason == Player.DISCONTINUITY_REASON_SEEK) observedSeeks.add(newPosition.positionMs)
                                note("position old=${oldPosition.positionMs} new=${newPosition.positionMs} reason=$reason")
                            }
                        })
                        before = p.currentPosition
                    }
                    compose.waitForIdle()
                    if (mode == "paused") {
                        scenario.onActivity { c.onEvent(PlayerEvent.OnSetPaused(true),false) }
                        scenario.awaitPlayback(c,"manual pause") { _exoPlayer?.playWhenReady == false }
                        scenario.onActivity {
                            val original = checkNotNull(c._exoPlayer).currentPosition
                            c.onEvent(PlayerEvent.OnPreviewSeekBy(-10000),false)
                            c.onEvent(PlayerEvent.OnCancelPreviewSeek,false)
                            assertEquals(original, checkNotNull(c._exoPlayer).currentPosition)
                            c.hideControls()
                        }
                        compose.waitForIdle()
                        val down = SystemClock.uptimeMillis()
                        repeat(5) { repeat ->
                            inst.sendKeySync(KeyEvent(down,SystemClock.uptimeMillis(),KeyEvent.ACTION_DOWN,
                                KeyEvent.KEYCODE_DPAD_LEFT,repeat,0,KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,InputDevice.SOURCE_DPAD))
                            Thread.sleep(130)
                        }
                        inst.sendKeySync(KeyEvent(down,SystemClock.uptimeMillis(),KeyEvent.ACTION_UP,
                            KeyEvent.KEYCODE_DPAD_LEFT,0,0,KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,InputDevice.SOURCE_DPAD))
                        scenario.awaitPlayback(c,"held preview committed") {
                            _exoPlayer?.let { it.playbackState == Player.STATE_READY && !it.playWhenReady &&
                                it.currentPosition in (before-73500)..(before-66500) } == true
                        }
                        Thread.sleep(1350)
                        observe("paused-rewind")
                        val paused = checkNotNull(readSaved())
                        assertTrue(paused in (before-73500)..(before-66500))
                        scenario.onActivity { c.hideControls() }
                        compose.waitForIdle()
                        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                        scenario.awaitPlayback(c,"direction inverted") {
                            _exoPlayer?.let { it.playbackState == Player.STATE_READY && !it.playWhenReady &&
                                it.currentPosition in (before-64500)..(before-55500) } == true
                        }
                        scenario.onActivity { c.onEvent(PlayerEvent.OnSetPaused(false),false) }
                    }
                    observe("before")
                    armed.set(true)
                    val t0 = SystemClock.elapsedRealtime()
                    val points = if (eighty) listOf(720000L) else listOf(593958L,583531L,575189L,462259L)
                    val offsets = listOf(0L,156L,352L,1109L)
                    for ((index, target) in points.withIndex()) {
                        if (index == 3 && interrupted) {
                            scenario.awaitPlayback(c, "first 406 before final seek", 5000) { reported406() > 0 && denied.get() > 0 }
                            note("before-fourth refused=${denied.get()} observed=${reported406()}")
                        }
                        val wait = t0 + offsets[index] - SystemClock.elapsedRealtime()
                        if (wait > 0L) Thread.sleep(wait)
                        note("command=$index elapsed=${SystemClock.elapsedRealtime()-t0}")
                        if (isRemote) {
                            val key = if (mode == "left") KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_MEDIA_REWIND
                            val down = SystemClock.uptimeMillis()
                            for (action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP)) {
                                inst.sendKeySync(KeyEvent(down,SystemClock.uptimeMillis(),action,key,0,0,
                                    KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,InputDevice.SOURCE_DPAD))
                            }
                        } else scenario.onActivity { c.onEvent(PlayerEvent.OnSeekTo(target), false) }
                    }
                    if (persistent) {
                        scenario.awaitPlayback(c,"C17 repeated refusal",10_000L) {
                            denied.get() >= 2 && reported406() >= 1 && _exoPlayer?.playbackState == Player.STATE_BUFFERING
                        }
                        observe("early-refusal")
                        Thread.sleep(950)
                        observe("after-refusal")
                        val saved = readSaved()
                        scenario.onActivity {
                            assertTrue("Need a stalled A before switching", c._exoPlayer?.playbackState == Player.STATE_BUFFERING)
                            assertEquals(a, c.currentStreamUrl)
                            assertFalse(c.hasMarkedCurrentEpisodeCompleted)
                        }
                        note("before-switch savedNearFailedTarget=${saved != null && kotlin.math.abs(saved-points.last()) < 3000L}")
                        if (candidate) assertTrue("unprepared target persisted: $saved", saved != null && saved in 680000L..720000L)
                        if (interrupted) {
                            val dispatched = SystemClock.elapsedRealtime()
                            scenario.onActivity { c.onEvent(PlayerEvent.OnShowSourcesPanel, false) }
                            scenario.awaitPlayback(c, "sources open on stalled player", 4000) { uiState.value.showSourcesPanel }
                            note("sourcesMs=${SystemClock.elapsedRealtime()-dispatched}")
                            val back = SystemClock.elapsedRealtime()
                            inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                            scenario.awaitPlayback(c, "back closes sources", 4000) { !uiState.value.showSourcesPanel }
                            note("backMs=${SystemClock.elapsedRealtime()-back}")
                        }
                        if (mode == "exit") return@initial
                        if (late) scenario.awaitPlayback(c, "response pending at switch", 7000) { waiting.get() }
                        scenario.onActivity {
                            val next = com.nuvio.tv.data.remote.dto.StreamDto(url=b).toDomain("C17",null)
                            c.switchToSourceStream(next)
                        }
                        scenario.awaitPlayback(c, "C17 B started at meaningful position") {
                            currentStreamUrl == b && bGets.get() > 0 && _exoPlayer?.let {
                                it.isPlaying && it.currentPosition > 450000L &&
                                    it.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO) &&
                                    it.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
                            } == true
                        }
                        bActive.set(true)
                        releaseLate.countDown()
                    } else {
                        scenario.awaitPlayback(c,"C17 final seek") {
                            _exoPlayer?.let {
                                it.isPlaying && (if (isRemote) it.currentPosition in (before-55_000L)..(before-24_000L)
                                    else if (eighty) it.currentPosition in 717000L..732000L else it.currentPosition in 459_000L..474_000L)
                            } == true
                        }
                        if (mode == "transient") scenario.onActivity {
                            assertEquals("Expected two refusals", 2, denied.get())
                            assertTrue("Need a player-observed 406", reported406() > 0)
                        }
                        if (isRemote) assertTrue("No seek after short key presses",observedSeeks.isNotEmpty())
                    }
                    observe("resumed")
                    var active: Player? = null
                    var pos = 0L
                    var frames = 0
                    scenario.onActivity {
                        val p = checkNotNull(c._exoPlayer)
                        active = p
                        pos = p.currentPosition
                        frames = checkNotNull(p.videoDecoderCounters).apply { ensureUpdated() }.renderedOutputBufferCount
                    }
                    // Failures need a real half minute of progress. Preserve the historical
                    // short healthy/resume control and its original saved position assertion.
                    val sustained = persistent || eighty || mode=="transient"
                    var initialAudio = 0
                    scenario.onActivity { initialAudio = c._exoPlayer?.audioDecoderCounters?.renderedOutputBufferCount ?: 0 }
                    if (sustained) {
                        scenario.awaitPlayback(c,"30 s audiovisual progress",45000L) {
                            _exoPlayer?.let { p ->
                                p.isPlaying && p.currentPosition-pos>=30000L &&
                                    (p.audioDecoderCounters?.renderedOutputBufferCount ?: 0)>initialAudio &&
                                    (p.videoDecoderCounters?.renderedOutputBufferCount ?: 0)>frames
                            } == true
                        }
                    } else Thread.sleep(5200)
                    if (eighty) assertEquals(1,denied.get())
                    observe("stable")
                    scenario.onActivity {
                        val p = checkNotNull(c._exoPlayer)
                        val delta = checkNotNull(p.videoDecoderCounters).apply { ensureUpdated() }.renderedOutputBufferCount - frames
                        note("deltaFrames=$delta audioDelta=${(p.audioDecoderCounters?.renderedOutputBufferCount ?: 0)-initialAudio} advance=${p.currentPosition-pos} oldCalls=${oldCalls.get()} " +
                            "bRanges=${bRanges.get()} seeks=${observedSeeks.size}")
                        assertTrue(active === p && p.isPlaying && p.currentPosition-pos >= 3000L && delta > 0)
                        assertTrue(p.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO))
                        assertFalse(c.hasMarkedCurrentEpisodeCompleted)
                        assertNull(c.uiState.value.error)
                        assertFalse(c.uiState.value.isBuffering)
                        if (persistent) {
                            assertEquals(b,c.currentStreamUrl)
                            assertEquals(0,oldCalls.get())
                        } else assertEquals(a,c.currentStreamUrl)
                    }
                    if (late) assertTrue("delayed response did not overlap B",lateDelivery.get())
                    if (mode == "ignore") assertTrue(ignored.get() > 0)
                    val finalSaved = readSaved()
                    note("PASS transport-and-frames savedObserved=${finalSaved != null}")
                } finally {
                    releaseLate.countDown()
                    scenario.onActivity { try { c.stopAndRelease() } finally { pref.save(originalMode) } }
                    if (options != null) runBlocking {
                        store.setVodCacheEnabled(options.vodCacheEnabled)
                        store.setUseParallelConnections(options.useParallelConnections)
                        store.setParallelNetworkEnabled(options.parallelNetworkEnabled)
                    }
                }
            }
            if (mode == "exit" || mode == "healthy") {
                armed.set(false)
                Thread.sleep(800)
                intent.putExtra("startFromBeginning", "false")
                ActivityScenario.launch<TclPlaybackFixtureActivity>(intent).use { reopen ->
                    val (model, originalMode) = reopen.prepareFixturePlayer()
                    val c = model.controller
                    try {
                        reopen.showPlayer(model)
                        reopen.awaitPlayback(c, "resume from storage") {
                            _exoPlayer?.let { it.isPlaying && it.currentPosition > 1000L } == true
                        }
                        Thread.sleep(1200)
                        reopen.onActivity {
                            val position = checkNotNull(c._exoPlayer).currentPosition
                            if (candidate && mode == "exit") assertTrue("refused target resumed",position in 680000L..720000L)
                            if (mode == "healthy") assertTrue("lost valid resume",position in 460000L..490000L)
                            note("reopened position=$position completed=${c.hasMarkedCurrentEpisodeCompleted}")
                            assertFalse(c.hasMarkedCurrentEpisodeCompleted)
                        }
                    } finally {
                        reopen.onActivity { c.stopAndRelease(); c.deviceLocalPlayerPreferences.playbackHttpMode.save(originalMode) }
                    }
                }
            }
        }
    }

    @Test(timeout = 45_000)
    fun canceledRemotePreviewKeepsPositionAndPlayIntentWithAudioAndVideo() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val segments = List(4) { index -> instrumentation.context.assets.open("a11-fixture-$index.ts").use { it.readBytes() } }
        MockWebServer().use { http ->
            http.start()
            val fixture = PlaybackFixture(http, segments)
            val intent = Intent(context, TclPlaybackFixtureActivity::class.java).apply {
                putExtra("streamUrl", fixture.vod)
                putExtra("title", "A11 remote fixture")
                putExtra("contentType", "movie")
                putExtra("startFromBeginning", "true")
            }
            ActivityScenario.launch<TclPlaybackFixtureActivity>(intent).use { scenario ->
                val (model, originalMode) = scenario.prepareFixturePlayer()
                val controller = model.controller
                val httpMode = controller.deviceLocalPlayerPreferences.playbackHttpMode
                try {
                    scenario.showPlayer(model)
                    scenario.awaitPlayback(controller, "audio and video tracks playing") {
                        _exoPlayer?.let {
                            it.isPlaying && it.duration >= 55_000L &&
                                it.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO) &&
                                it.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
                        } == true
                    }
                    scenario.onActivity {
                        controller.onEvent(PlayerEvent.OnSetPaused(true), showPlaybackControls = false)
                        controller.onEvent(PlayerEvent.OnSeekTo(16_000L), showPlaybackControls = false)
                        controller.hideControls()
                    }
                    scenario.awaitPlayback(controller, "paused seek position") {
                        _exoPlayer?.let { !it.playWhenReady && it.playbackState == Player.STATE_READY && it.currentPosition >= 15_000L } == true
                    }
                    var start = 0L
                    scenario.onActivity { start = checkNotNull(controller._exoPlayer).currentPosition }

                    fun key(action: Int, code: Int, repeat: Int = 0, flags: Int = 0) {
                        val time = SystemClock.uptimeMillis()
                        instrumentation.sendKeySync(KeyEvent(time, time, action, code, repeat, 0,
                            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags, InputDevice.SOURCE_DPAD))
                        compose.waitForIdle()
                    }
                    repeat(5) { key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, it) }
                    scenario.onActivity { assertTrue(checkNotNull(controller.pendingPreviewSeekPosition) > start) }
                    key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT, flags = KeyEvent.FLAG_CANCELED)
                    scenario.onActivity {
                        assertNull(controller.pendingPreviewSeekPosition)
                        assertEquals(start, controller._exoPlayer?.currentPosition)
                        assertTrue(controller.userPausedManually)
                    }
                    key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)
                    scenario.onActivity {
                        assertTrue(checkNotNull(controller.pendingPreviewSeekPosition) < start)
                        controller.onEvent(PlayerEvent.OnShowSourcesPanel, showPlaybackControls = false)
                    }
                    scenario.awaitPlayback(controller, "panel discards preview without key up") {
                        uiState.value.showSourcesPanel && pendingPreviewSeekPosition == null
                    }
                    scenario.onActivity {
                        assertEquals(start, controller._exoPlayer?.currentPosition)
                        assertFalse(checkNotNull(controller._exoPlayer).playWhenReady)
                    }
                    key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT, flags = KeyEvent.FLAG_CANCELED)
                    scenario.onActivity {
                        controller.onEvent(PlayerEvent.OnDismissSourcesPanel, showPlaybackControls = false)
                        controller.reinitializeCurrentStream(startPaused = true)
                        assertNull(controller.pendingPreviewSeekPosition)
                        assertTrue(controller.userPausedManually)
                    }
                } finally {
                    scenario.onActivity { controller.stopAndRelease(); httpMode.save(originalMode) }
                }
            }
        }
    }

    @Test(timeout = 100_000)
    fun finishedHttpWarningRenewsThroughInstalledAddonAndKeepsTheChannelBudget() = channelPlayer { scenario, controller, fixture ->
        var healthyGeneration = 0L
        scenario.onActivity { healthyGeneration = controller.playbackHttpConsent.generation }
        val firstVisit = scenario.readVisit(controller, fixture)
        assertEquals("tv", firstVisit.type)
        val before = fixture.media.get()
        val startupProbes = fixture.probes.get()
        scenario.awaitPlayback(controller, "healthy media read") { fixture.media.get() > before }
        scenario.onActivity { assertEquals(healthyGeneration, controller.playbackHttpConsent.generation) }
        assertEquals(0, fixture.lookups.get())
        assertEquals("no further probes after healthy playback began", startupProbes, fixture.probes.get())
        android.util.Log.i("A11Fixture", "healthy media=${fixture.media.get() - before} extraLookups=0 extraProbes=0 rebuilds=0")

        // Model a reopen of the same source when the server starts returning its warning.
        // The actual Player.Listener, repository, renewal, and source switch own everything after it.
        val warningEnd = scenario.reopenWithWarning(controller, fixture, fixture.sourceA)
        scenario.awaitPlayback(controller, "warning clip progressed at least five seconds") {
            _exoPlayer?.let { it.isPlaying && !it.isCurrentMediaItemDynamic && it.currentPosition >= 5_000L } == true
        }
        assertEquals(firstVisit, scenario.readVisit(controller, fixture))
        scenario.awaitPlayback(controller, "renewed live source after ENDED", 33_000L) {
            currentStreamUrl == fixture.sourceB && _exoPlayer?.isPlaying == true &&
                _exoPlayer?.isCurrentMediaItemDynamic == true
        }
        assertEquals("the clip ended naturally, without a player error", "ENDED", warningEnd.get())
        assertEquals(1, fixture.lookups.get())
        android.util.Log.i("A11Fixture", "warning endedWithoutError=true directedLookups=1 renewedLive=true")
        scenario.awaitPlayback(controller, "live recovery confirmed by stable progress", 21_000L) {
            playbackRecovery == null && _exoPlayer?.isPlaying == true
        }

        assertEquals(firstVisit, scenario.readVisit(controller, fixture))
        val secondEnd = scenario.reopenWithWarning(controller, fixture, fixture.sourceB)
        scenario.awaitPlayback(controller, "second warning reached ENDED and opened recovery", 20_000L) {
            secondEnd.get() != null && playbackRecovery != null && uiState.value.isRenewingPlaybackSource
        }
        assertEquals("ENDED", secondEnd.get())
        assertEquals("one directed lookup survived two incidents", 1, fixture.lookups.get())
        scenario.onActivity {
            assertEquals(fixture.sourceB, controller.currentStreamUrl)
            assertTrue(controller.playbackRecoverySession.lookupWaitMs(SystemClock.elapsedRealtime()) > 0L)
            assertFalse(controller.uiState.value.playbackEnded)
        }
        android.util.Log.i("A11Fixture", "recovery media=${fixture.media.get()} " +
            "directedLookups=${fixture.lookups.get()} probes=${fixture.probes.get()} swaps=1 injectedReopens=2")
    }

    @Test(timeout = 55_000)
    fun productionFiltersDuringLivePlaybackDoNotConsultSourcesOrReplaceMedia() = channelPlayer { scenario, controller, fixture ->
        assertEquals(1, exerciseFiltersWhilePlaying(scenario, controller, fixture))
    }

    @Test(timeout = 65_000)
    fun gridAndHistoryLeaveAnActiveTransmissionAlone() = channelPlayer { scenario, controller, fixture ->
        val first = scenario.readVisit(controller, fixture)
        val other = first.copy(id = "other", title = "Other")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val installed = runBlocking { controller.addonRepository.getInstalledAddons().first() }
        val addon = installed.single { it.displayName == PlaybackFixture.ADDON }
        val lists = androidx.compose.runtime.mutableStateOf(LiveTvLists().watched(first))
        val lookups = fixture.lookups.get()
        val probes = fixture.probes.get()
        val resets = AtomicInteger()
        val attempts = recentPlaybackAttempts.read(controller.profileId).map { it.id }
        lateinit var active: Player
        scenario.onActivity { activity ->
            active = checkNotNull(controller._exoPlayer)
            active.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_IDLE) resets.incrementAndGet()
                }
            })
            val grid = ComposeView(activity).apply {
                setContent {
                    NuvioTheme {
                        LiveTvContent(TvGuide(controller.profileId, origins = mapOf(first.origin to addon),
                            lists = lists.value, loading = false), { _, _ -> error("unexpected catalog") },
                            { error("unexpected page") }, {}) { _, _ -> error("unexpected selection") }
                    }
                }
            }
            activity.addContentView(grid, android.view.ViewGroup.LayoutParams(-1, -1))
        }
        compose.onNodeWithText(context.getString(R.string.live_recent)).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText(context.getString(R.string.live_all_providers)).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasText(addon.displayName) and hasAnyAncestor(isPopup())).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText(first.title).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.runOnIdle { lists.value = lists.value.watched(other.copy(accessed = first.accessed + 1)) }
        compose.onNodeWithText(other.title).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        scenario.onActivity {
            assertTrue(controller._exoPlayer === active)
            assertTrue(active.isPlaying)
            assertEquals(fixture.sourceA, controller.currentStreamUrl)
        }
        // Demonstrate failure isolation with a test-only list endpoint. Production has no list client.
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("1"))
            server.enqueue(MockResponse().setBody("2").setBodyDelay(1100, TimeUnit.MILLISECONDS))
            server.enqueue(MockResponse().setResponseCode(503))
            val client = okhttp3.OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).build()
            repeat(3) { sample ->
                val response = java.util.concurrent.FutureTask {
                    client.newCall(okhttp3.Request.Builder().url(server.url("/list")).build()).execute().use {
                        if (it.isSuccessful) it.body?.string()?.toLong() else null
                    }
                }
                Thread(response).start()
                compose.onNodeWithText(first.title).performSemanticsAction(SemanticsActions.RequestFocus)
                val observed = response.get(5, TimeUnit.SECONDS)
                if (sample < 2) {
                    assertEquals((sample + 1).toLong(), observed)
                    compose.runOnIdle { lists.value = lists.value.watched(other.copy(accessed = first.accessed + observed!!)) }
                } else assertNull(observed)
                scenario.onActivity { assertTrue(controller._exoPlayer === active) }
            }
            assertEquals(3, server.requestCount)
        }
        assertEquals(attempts, recentPlaybackAttempts.read(controller.profileId).map { it.id })
        assertEquals(0, resets.get())
        assertEquals(lookups, fixture.lookups.get())
        assertEquals(probes, fixture.probes.get())
        android.util.Log.i("C15Fixture", "grid modes=off,active,delayed,unavailable extraLookups=0 extraProbes=0 newAttempts=0 idleTransitions=0 rebuiltPlayers=0")
    }

    @Test(timeout = 65_000)
    fun signaledHlsDiscontinuityChangesVideoDimensionsWithoutReselectingTheSource() =
        channelPlayer { scenario, controller, fixture ->
            scenario.awaitPlayback(controller, "320x180 representation") { _exoPlayer?.videoSize?.width == 320 }
            val initial = recentPlaybackAttempts.read(controller.profileId).first().id
            fixture.largerSegments.set(true)
            scenario.awaitPlayback(controller, "640x360 after EXT-X-DISCONTINUITY") {
                _exoPlayer?.let { it.videoSize.width == 640 && it.videoSize.height == 360 && it.isPlaying &&
                    it.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO) } == true
            }
            assertEquals(initial, recentPlaybackAttempts.read(controller.profileId).first().id)
            assertEquals(0, fixture.lookups.get())
            android.util.Log.i("C15Fixture", "hlsDiscontinuity=320x180-to-640x360 sameAttempt=true audioSelected=true")
        }

    @Test(timeout = 65_000)
    fun opaqueHlsWithMp4HeaderExercisesTheProductionRecoveryProbe() = channelPlayer { scenario, controller, fixture ->
        scenario.onActivity { controller.switchToSourceStream(fixture.stream(fixture.opaque)) }
        scenario.awaitPlayback(controller, "opaque HLS format detection") {
            fixture.opaqueHeads.get() > 0 || (currentStreamUrl == fixture.opaque &&
                _exoPlayer?.isPlaying == true && _exoPlayer?.isCurrentMediaItemDynamic == true)
        }
        assertTrue(fixture.opaqueGets.get() > 0)
        android.util.Log.i("C15Fixture", "opaqueHls gets=${fixture.opaqueGets.get()} heads=${fixture.opaqueHeads.get()}")
    }

    @Test(timeout = 75_000)
    fun explicitRepresentationChangeAndDelayedSelectionKeepLastPlayer() = channelPlayer { scenario, controller, fixture ->
        scenario.onActivity { controller.switchToSourceStream(fixture.stream(fixture.opaque, "hls")) }
        scenario.awaitPlayback(controller, "declared HLS on opaque URL") {
            currentStreamUrl == fixture.opaque && _exoPlayer?.isCurrentMediaItemDynamic == true && _exoPlayer?.isPlaying == true
        }
        fixture.serveMp4.set(true)
        scenario.onActivity { controller.switchToSourceStream(fixture.stream(fixture.opaque)) }
        scenario.awaitPlayback(controller, "same URL now plays finite MP4") {
            currentStreamUrl == fixture.opaque && _exoPlayer?.let {
                !it.isCurrentMediaItemDynamic && it.isPlaying && it.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO)
            } == true
        }
        scenario.onActivity { controller.switchToSourceStream(fixture.stream(fixture.slow)) }
        scenario.awaitPlayback(controller, "late playlist requested") { fixture.slowStarted.get() }
        scenario.onActivity { controller.switchToSourceStream(fixture.stream(fixture.sourceB)) }
        scenario.awaitPlayback(controller, "final source active") {
            currentStreamUrl == fixture.sourceB && _exoPlayer?.isPlaying == true
        }
        var active: Player? = null
        scenario.onActivity { active = controller._exoPlayer }
        Thread.sleep(3200)
        scenario.onActivity {
            assertTrue(active === controller._exoPlayer)
            assertEquals(fixture.sourceB, controller.currentStreamUrl)
            assertTrue(active!!.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO))
            assertTrue(active!!.isPlaying)
            assertNull(controller.uiState.value.error)
        }
        android.util.Log.i("C15Fixture", "explicitHlsToMp4=true delayedSelectionDiscarded=true audioSelected=true")
    }

    @Test(timeout = 65_000)
    fun episodeFiltersKeepTheOriginalPlaybackUntilSourceConfirmation() = episodeConfirmation()

    internal fun episodeConfirmation(chooseNext: ((PlayerRuntimeController, Video) -> Unit)? = null) = channelPlayer("series") { scenario, controller, fixture ->
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val episode = Video("a11-episode-2", "Second episode", null, null, season = 1, episode = 2, overview = null)
        scenario.onActivity {
            controller._uiState.update { it.copy(episodesAll = listOf(episode), episodesSelectedSeason = 1) }
            if (chooseNext != null) chooseNext(controller, episode)
            else {
                controller.onEvent(PlayerEvent.OnShowEpisodesPanel)
                controller.onEvent(PlayerEvent.OnEpisodeSelected(episode, manualSelection = true))
            }
        }
        scenario.awaitPlayback(controller, "controlled target episode sources") {
            uiState.value.showEpisodeStreams && uiState.value.episodeAllStreams.size == 4
        }
        var initialPlayer: Player? = null
        var generation = 0L
        scenario.onActivity {
            initialPlayer = controller._exoPlayer
            generation = controller.playbackHttpConsent.generation
        }
        if (chooseNext != null) {
            scenario.onActivity {
                assertEquals(episode.id, controller.uiState.value.episodeStreamsForVideoId)
                controller.onEvent(PlayerEvent.OnBackFromEpisodeStreams)
                assertEquals(fixture.vod, controller.currentStreamUrl)
                assertFalse(controller.uiState.value.showEpisodesPanel)
                chooseNext(controller, episode)
            }
            scenario.awaitPlayback(controller, "return to cached episode sources") {
                uiState.value.showEpisodeStreams && uiState.value.episodeAllStreams.size == 4
            }
        }
        val openLookups = fixture.lookups.get()
        val initialProbes = fixture.probes.get()
        assertEquals(1, openLookups)
        fun choose(label: String) {
            compose.onNodeWithText(label).performSemanticsAction(SemanticsActions.RequestFocus)
            compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        }
        fun count(label: String, count: Int) = context.getString(R.string.stream_filter_option_count, label, count)
        val dubbed = context.getString(R.string.stream_filter_dubbed)
        val legacy = context.packageManager.getPackageInfo(context.packageName,0).longVersionCode == 1105L
        // C23 groups the file label and description into a multiline Text. Check the label
        // inside the exact source card and send OK to that card, not to a child Text.
        val sources = controller.uiState.value.episodeAllStreams
        fun cardTag(name: String): String {
            val index = sources.indices.single { sources[it].name == name }
            return "manual-card-$index"
        }
        fun cardNamed(name: String) = compose.onNode(
            hasTestTag(cardTag(name)) and hasAnyDescendant(hasText(name, substring = true)),
            useUnmergedTree = true
        )
        if (legacy) {
            choose(count(dubbed, 2))
            choose(count("1080p", 1))
            compose.onNodeWithText("Episode dub 720p").assertDoesNotExist()
            choose(context.getString(R.string.stream_filter_clear))
        } else {
            manual("more")
            manual("option-1") // type
            manual("option-1") // dubbed
            manual("QUALITY")
            manual("option-1") // 1080p
            compose.onNodeWithTag(cardTag("Episode dub 720p")).assertDoesNotExist()
            cardNamed("Episode dub 1080p").assertExists()
            manual("clear")
        }
        if (legacy) compose.onNodeWithText("Episode dub 720p").assertExists()
        else cardNamed("Episode dub 720p").assertExists()
        scenario.onActivity {
            assertTrue(initialPlayer === controller._exoPlayer)
            assertEquals(generation, controller.playbackHttpConsent.generation)
            assertEquals(fixture.vod, controller.currentStreamUrl)
            assertTrue(checkNotNull(controller._exoPlayer).playWhenReady)
            assertEquals(4, controller.uiState.value.episodeAllStreams.size)
        }
        assertEquals(openLookups, fixture.lookups.get())
        assertEquals(initialProbes, fixture.probes.get())
        android.util.Log.i("C12Fixture", "episode-filters openLookups=1 extraLookups=0 extraProbes=0 rebuilds=0 swaps=0")
        if (legacy) choose("Episode dub 1080p")
        else {
            cardNamed("Episode dub 1080p").assertExists()
            manual(cardTag("Episode dub 1080p").removePrefix("manual-"))
        }
        scenario.awaitPlayback(controller, "target episode after source confirmation") {
            currentVideoId == episode.id && currentStreamUrl == fixture.episode && _exoPlayer?.isPlaying == true
        }
        scenario.onActivity {
            val history = recentPlaybackAttempts.read(controller.profileId)
            assertTrue(history.first().events.any { it.kind == AttemptEvent.READY })
            assertTrue(history[1].events.any { it.kind == AttemptEvent.CONFIRM_SOURCE })
            assertTrue(history[1].events.any { it.kind == AttemptEvent.CLOSED })
        }
        android.util.Log.i("C12Fixture", "episode-source-confirmed=true")
    }

    @Test(timeout = 65_000)
    fun controlledMediaDelayIsSavedWithItsLiveAttemptAfterExit() = checkMediaDelay { }

    internal fun checkMediaDelay(afterExit: (PlayerRuntimeController) -> Unit) = channelPlayer { scenario, controller, fixture ->
        var initial: Player? = null
        // A fixed six-second delay can be entirely absorbed by this eight-second
        // window. Require the real player to enter buffering while the GET is held.
        val waiting = java.util.concurrent.CountDownLatch(1)
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (fixture.segmentHeld.get() && playbackState == Player.STATE_BUFFERING) waiting.countDown()
            }
        }
        val deadline = SystemClock.elapsedRealtime() + 33_000L
        scenario.onActivity {
            initial = checkNotNull(controller._exoPlayer)
            initial?.addListener(listener)
            fixture.holdForBuffer.set(true)
        }
        try {
            check(waiting.await(15, TimeUnit.SECONDS)) { "No buffering observed during held segment" }
            // Keep the wait observable beyond a single playback callback.
            Thread.sleep(350)
        } finally {
            fixture.releaseSegment.countDown()
            scenario.onActivity { initial?.removeListener(listener) }
        }
        check(!fixture.expiredHold.get())
        scenario.awaitPlayback(controller, "brief rebuffer and live resume", deadline - SystemClock.elapsedRealtime()) {
            _exoPlayer?.isPlaying == true && livePlaybackTrace.snapshot(SystemClock.elapsedRealtime())
                ?.contains("rebuffer-end durationMs=") == true
        }
        scenario.onActivity {
            assertTrue(initial === controller._exoPlayer)
            assertEquals(fixture.sourceA, controller.currentStreamUrl)
            controller.stopAndRelease()
        }
        // The DataStore still emits the preceding session until the exit write commits.
        val expectedSession = controller.attemptDiagnostics.sessionId
        val recorded = runBlocking {
            withTimeout(8_000L) {
                controller.playerSettingsDataStore.lastLivePlaybackTrace.first {
                    it.contains("session=$expectedSession ") && it.contains("closed=true") &&
                        it.contains("rebuffer-end durationMs=")
                }
            }
        }
        assertTrue(recorded.contains("#1 rebuffer-start"))
        assertTrue(recorded.contains("#1 rebuffer-end durationMs="))
        assertTrue(recorded.contains("playlist-applied variant=1 sequence="))
        assertFalse(recorded.contains(fixture.sourceA))
        assertEquals(0, fixture.lookups.get())
        val history = recentPlaybackAttempts.read(controller.profileId).first()
        val buffer = history.events.indexOfLast { it.kind == AttemptEvent.BUFFERING }
        assertTrue(buffer >= 0)
        assertTrue(history.events.drop(buffer + 1).any { it.kind == AttemptEvent.PLAYING })
        assertTrue(history.events.any { it.kind == AttemptEvent.FIRST_FRAME })
        assertTrue(history.events.any { it.kind == AttemptEvent.SESSION_EXIT })
        assertTrue(history.events.any { it.kind == AttemptEvent.CLOSED })
        assertFalse(history.toString().contains(fixture.sourceA))
        assertTrue(history.lastAppliedPlaylist != null)
        assertEquals(expectedSession, history.sessionId)
        assertTrue(recorded.contains("session=${history.sessionId}"))
        assertTrue(recorded.contains("attempt-start id=${history.id}"))
        afterExit(controller)
        android.util.Log.i("C12Fixture", "live-delay savedAfterExit=true samePlayer=true renewals=0")
    }

    @Test(timeout = 130_000)
    fun frozenPlaylistStopsAfterTheSameIncidentBudgetSurvivesRecreation() = channelPlayer { scenario, controller, fixture ->
        var original: Player? = null
        scenario.onActivity {
            original = controller._exoPlayer
            controller.currentAddonSourceKey = null
        }
        fixture.sequenceOverride.set(fixture.lastSequence.get())
        scenario.awaitPlayback(controller, "frozen playlist reaches the bounded retry option", 105_000L) {
            uiState.value.canRetryLiveWindow
        }
        scenario.onActivity {
            val trace = checkNotNull(controller.livePlaybackTrace.snapshot(SystemClock.elapsedRealtime()))
            assertTrue(trace.contains("cause=playlist_stuck resource=manifest"))
            assertEquals(2, trace.lineSequence().count { " recovery=window_fast" in it })
            assertEquals(3, trace.lineSequence().count { " recovery=reopen" in it })
            assertTrue(trace.contains("recovery=waiting waitMs=2000"))
            assertTrue(trace.contains("recovery=terminal"))
            assertTrue(controller._exoPlayer !== original)
            assertEquals(0, fixture.lookups.get())
            assertFalse(trace.contains(fixture.sourceA))
            android.util.Log.i("C14Fixture", "frozen hls responses=200 fastReopens=2 delayedReopens=3 " +
                "replacement=true addonLookups=0 terminal=true")
        }
    }

    @Test(timeout = 100_000)
    fun playlistSequenceResetIsDistinctAndTheSameSourceCanRecoverOnce() =
        channelPlayer(startSequence = 100) { scenario, controller, fixture ->
            // A stale response may be superseded before the renderer drains.
            // End the incident at the player's fault callback, before another
            // prepare can fetch the stale list. Do not depend on Compose polling.
            val signaled = AtomicInteger()
            scenario.onActivity {
                checkNotNull(controller._exoPlayer).addListener(object : Player.Listener {
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        if (fixture.sequenceOverride.compareAndSet(0,-1)) {
                            signaled.incrementAndGet()
                            android.util.Log.i("C14Fixture","resetReleased code=${error.errorCode}")
                        }
                    }
                })
                fixture.sequenceOverride.set(0)
            }
            scenario.awaitPlayback(controller, "Media3 detected a playlist reset") {
                livePlaybackTrace.snapshot(SystemClock.elapsedRealtime())
                    ?.contains("cause=playlist_reset resource=manifest") == true
            }
            assertEquals(1,signaled.get())
            scenario.awaitPlayback(controller, "first frame after reset") {
                _exoPlayer?.isPlaying == true && livePlaybackTrace.snapshot(SystemClock.elapsedRealtime())
                    ?.contains("#2 video-first-frame") == true
            }
            var video = 0
            var audio = 0
            scenario.onActivity {
                val p = checkNotNull(controller._exoPlayer)
                video = checkNotNull(p.videoDecoderCounters).apply { ensureUpdated() }.renderedOutputBufferCount
                audio = checkNotNull(p.audioDecoderCounters).apply { ensureUpdated() }.renderedOutputBufferCount
            }
            var advancing = 0
            var samples = 0
            while (advancing < 30 && samples < 40) {
                Thread.sleep(1000)
                samples++
                scenario.onActivity {
                    val p = checkNotNull(controller._exoPlayer)
                    val v = checkNotNull(p.videoDecoderCounters).apply { ensureUpdated() }.renderedOutputBufferCount
                    val a = checkNotNull(p.audioDecoderCounters).apply { ensureUpdated() }.renderedOutputBufferCount
                    if (p.isPlaying && v>video && a>audio) advancing++
                    video = v
                    audio = a
                }
            }
            scenario.onActivity {
                val trace = checkNotNull(controller.livePlaybackTrace.snapshot(SystemClock.elapsedRealtime()))
                assertEquals(1, trace.lineSequence().count { " recovery=window_fast" in it })
                assertEquals(0, fixture.lookups.get())
                android.util.Log.i("C14Fixture", "playlist_reset firstFrame=true fastReopens=1 addonLookups=0 samples=$samples advancing=$advancing")
                assertEquals(30,advancing)
            }
        }

    @Test(timeout = 55_000)
    fun segmentHttpErrorIsRetriedWithoutClassifyingItAsAPlaylistReset() = channelPlayer { scenario, controller, fixture ->
        val initial = recentPlaybackAttempts.read(controller.profileId).first().id
        fixture.failNextMediaSegment.set(true)
        scenario.awaitPlayback(controller, "segment HTTP 503 followed by playback") {
            _exoPlayer?.isPlaying == true && recentPlaybackAttempts.read(profileId).first().events.any {
                it.kind == AttemptEvent.LOAD_ERROR && it.failure?.resource == TraceResource.SEGMENT && it.failure?.http == 503
            }
        }
        assertEquals(initial, recentPlaybackAttempts.read(controller.profileId).first().id)
        assertEquals(0, fixture.lookups.get())
        android.util.Log.i("C14Fixture", "segment status=503 sameAttempt=true addonLookups=0")
    }

    @Test(timeout = 60_000)
    fun streamSubtitleDtoKeepsItsLabelAndHeadersThroughSelectionAndRouteDeduplication() =
        channelPlayer("movie") { scenario, controller, fixture ->
            val dto = com.nuvio.tv.data.remote.dto.SubtitleDto(
                id = "caption",
                url = fixture.vod + ".vtt",
                lang = "eng",
                label = "  English captions  ",
                headers = mapOf("X-Subtitle-Fixture" to "caption"),
            )
            val stream = com.nuvio.tv.data.remote.dto.StreamDto(url = fixture.vod, subtitles = listOf(dto, dto))
                .toDomain(addonName = "Fixture", addonLogo = null)
            scenario.onActivity {
                controller.streamSubtitles = stream.subtitles
                val visible = controller.withStreamSidecarSubtitles(emptyList())
                val subtitle = visible.single()
                assertTrue(subtitle.isStreamProvided)
                assertEquals("English captions", subtitle.label)
                assertEquals("eng", subtitle.lang)
                val route = controller.subtitleRoutes(visible).values.single()
                assertEquals(dto.url, route.url)
                assertEquals(dto.headers, route.headers)
            }
        }

    internal fun compareWindow(loss: Boolean, edge: Boolean = false, twice: Boolean = false) =
        channelPlayer(startSequence = 100) { scenario, controller, fixture ->
        fixture.includeNext.set(edge)
        lateinit var player: Player
        scenario.onActivity { player = checkNotNull(controller._exoPlayer) }
        val start = SystemClock.elapsedRealtime()
        val first = recentPlaybackAttempts.read(controller.profileId).first()
        val code = AtomicInteger()
        var inactiveAt = 0L
        var interrupted = 0L
        val cpu = android.os.Process.getElapsedCpuTime()
        val pss = android.os.Debug.getPss()
        scenario.onActivity {
            player.addListener(object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    code.compareAndSet(0, error.errorCode)
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    val t = SystemClock.elapsedRealtime()
                    if (!isPlaying && inactiveAt == 0L) inactiveAt = t
                    if (isPlaying && inactiveAt != 0L) { interrupted += t-inactiveAt; inactiveAt=0 }
                }
            })
        }
        if (twice) {
            fixture.delayNextMediaSegment.set(true)
            scenario.awaitPlayback(controller, "recovery before second delivery fault", 40000) {
                livePlaybackTrace.snapshot(SystemClock.elapsedRealtime())?.contains("rebuffer-end durationMs=") == true &&
                    _exoPlayer?.isPlaying == true
            }
            Thread.sleep(5000)
        }
        if (loss) fixture.loseNext.set(true) else fixture.delayNextMediaSegment.set(true)
        scenario.awaitPlayback(controller, "held segment completed and playback active", 45000) {
            val now = SystemClock.elapsedRealtime()
            val delivered = if (loss) fixture.releasedAt.get() > 0 && now - fixture.releasedAt.get() > 2500
                else livePlaybackTrace.snapshot(now)?.contains("rebuffer-end durationMs=") == true
            delivered && _exoPlayer?.isPlaying == true
        }
        val resumed = SystemClock.elapsedRealtime()
        var beforeFrames = 0
        var beforeAudio = 0
        var frames = 0
        var audio = 0
        var playing = 0
        var offset = C.TIME_UNSET
        var endOffset = C.TIME_UNSET
        var discontinuities = 0
        var sequence = -1L
        var endSequence = -1L
        var lastPosition = 0L
        var firstPosition = 0L
        repeat(7) { sample ->
            if (sample > 0) Thread.sleep(5000)
            compose.waitForIdle()
            scenario.onActivity {
                val current = checkNotNull(controller._exoPlayer)
                if (current.isPlaying) playing++
                if (current !== player) discontinuities++
                frames = current.videoDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount } ?: -1
                audio = current.audioDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount } ?: -1
                endOffset = current.currentLiveOffset
                lastPosition = current.currentPosition
                endSequence = (current.currentManifest as? androidx.media3.exoplayer.hls.HlsManifest)?.mediaPlaylist?.mediaSequence ?: -1L
                if (sample == 0) {
                    beforeFrames = frames
                    beforeAudio = audio
                    offset = endOffset
                    sequence = endSequence
                    firstPosition = lastPosition
                }
            }
        }
        scenario.onActivity {
            val trace = checkNotNull(controller.livePlaybackTrace.snapshot(SystemClock.elapsedRealtime()))
            val attempts = recentPlaybackAttempts.read(controller.profileId).filter { it.sessionId == first.sessionId }
            val last = attempts.first()
            fun at(kind: AttemptEvent) = last.events.firstOrNull { it.kind == kind }?.atMs ?: -1L
            val pauses = trace.lineSequence().filter { "rebuffer-end" in it }.map { it.substringAfter("durationMs=").substringBefore(" ") }.toList()
            val fast = trace.lineSequence().count { "recovery=window_fast" in it }
            for (attempt in attempts) {
                val network = attempt.events.filter { it.kind in listOf(AttemptEvent.DNS_START, AttemptEvent.DNS_END, AttemptEvent.LOAD_ERROR) }
                android.util.Log.i("C18Lab", "window id="+attempt.id+" events="+network.map { it.kind.name+"@"+it.atMs })
                check(network.none { it.kind == AttemptEvent.DNS_START })
            }
            trace.lineSequence().filter { it.contains("aheadMs=") || it.contains("recovery=") || it.contains("player-error") }
                .forEach { android.util.Log.i("C18Lab", "window "+it) }
            val result = when {
                code.get() == 1002 -> "behind_window"
                code.get() != 0 -> "other_error"
                else -> "buffering"
            }
            android.util.Log.i("C17Live", "edge=$edge twice=$twice sameInstance=${player === controller._exoPlayer} " +
                "inactiveMs=$interrupted cpuMs=${android.os.Process.getElapsedCpuTime()-cpu} pssKiB=$pss " +
                "dropped=${controller._exoPlayer?.videoDecoderCounters?.droppedBufferCount}")
            val usage = controller.usageVisit?.snapshot(SystemClock.elapsedRealtime())?.item
            android.util.Log.i("C16Window", "loss=$loss kind=$result code=${code.get()} held=${fixture.held.get()} " +
                "firstAtRelease=${fixture.firstAtRelease.get()} segments=4 durationMs=8000 " +
                "resumeMs=${resumed-start} observeMs=${SystemClock.elapsedRealtime()-resumed} pausesMs=$pauses " +
                "frameMs=${at(AttemptEvent.FIRST_FRAME)} readyMs=${at(AttemptEvent.READY)} playingMs=${at(AttemptEvent.PLAYING)} " +
                "audioClockMs=${at(AttemptEvent.FIRST_AUDIO_CLOCK)} frames=${frames-beforeFrames} audioBuffers=${audio-beforeAudio} " +
                "activeSamples=$playing/7 sequence=$sequence..$endSequence positionMs=$firstPosition..$lastPosition " +
                "offsetMs=$offset..$endOffset attempts=${attempts.size} meterAttempts=${usage?.attempts} mediaBytesRead=${usage?.bytes} fast=$fast changedPlayerSamples=$discontinuities lookups=${fixture.lookups.get()}")
            if (edge) assertEquals(fixture.held.get()+1, fixture.firstAtRelease.get())
            assertTrue(frames > beforeFrames)
            assertTrue(endSequence > sequence)
            assertTrue(controller._exoPlayer?.isPlaying == true)
            assertEquals(0, fixture.lookups.get())
            if (!loss) assertEquals(first.id, last.id)
            if (code.get() == 1002) assertTrue(fast in 1..2)
        }
    }

    internal fun bench(mode: String) {
        val lab = C17Live(mode)
        var measured: com.nuvio.tv.data.local.UsageVisit? = null
        var meter: com.nuvio.tv.data.local.PlaybackUsageMeter? = null
        channelPlayer(lab = lab) { scenario, c, fixture ->
            measured = c.usageVisit
            meter = c.usageMeter
            val initialPlayer = c._exoPlayer
            lab.observe(c) { read -> scenario.onActivity { read() } }
            if (mode in listOf("block","hour","toggle")) org.junit.Assert.assertSame(initialPlayer,c._exoPlayer)
            assertEquals(0, fixture.lookups.get())
        }
        if (mode in listOf("block","hour","toggle")) {
            val v = checkNotNull(measured)
            val m = checkNotNull(meter)
            val final = v.snapshot(SystemClock.elapsedRealtime())
            val deadline = SystemClock.elapsedRealtime()+6000
            while (true) {
                val report = checkNotNull(runBlocking { m.read(v.scope) })
                if (!m.enabled.value) {
                    check(report.items.isEmpty() && final.item.bytes == 0L)
                    break
                }
                val saved = report.items.singleOrNull { it.id==v.id }
                if (saved != null && saved.bytes==final.item.bytes && saved.played==final.item.played && saved.bytes>0L) {
                    android.util.Log.i("C18Lab","controller=$mode dbBytes=${saved.bytes} watched=${saved.played} partial=${saved.partial} attempts=${saved.attempts}")
                    break
                }
                check(SystemClock.elapsedRealtime()<deadline)
                Thread.sleep(50)
            }
            if (mode=="block") {
                val report = checkNotNull(runBlocking { m.read(v.scope) })
                val enabled = m.enabled.value
                assertEquals(if (enabled) 1 else 0, report.items.size)
                val inst = InstrumentationRegistry.getInstrumentation()
                val context = inst.targetContext
                ActivityScenario.launch(TclPlaybackFixtureActivity::class.java).use { panel ->
                    val cpu = android.os.Process.getElapsedCpuTime()
                    val opened = SystemClock.elapsedRealtime()
                    panel.onActivity { activity ->
                        activity.setContent {
                            NuvioTheme {
                                com.nuvio.tv.ui.screens.settings.UsageContent(report,enabled,false,{}, {}, {})
                            }
                        }
                    }
                    compose.waitForIdle()
                    val ready = SystemClock.elapsedRealtime()
                    compose.onNodeWithText(context.getString(R.string.usage_recent))
                        .performSemanticsAction(SemanticsActions.OnClick)
                    val expected = report.items.singleOrNull()?.title?.ifBlank { "—" }
                        ?: context.getString(R.string.usage_back)
                    compose.waitForIdle()
                    compose.onNodeWithText(expected).assertExists()
                    val history = SystemClock.elapsedRealtime()
                    inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    compose.waitForIdle()
                    android.util.Log.i("C18Lab","panelMs=${ready-opened} historyMs=${history-ready} " +
                        "flowMs=${SystemClock.elapsedRealtime()-opened} cpuMs=${android.os.Process.getElapsedCpuTime()-cpu} " +
                        "pssKiB=${android.os.Debug.getPss()} items=${report.items.size}")
                }
                assertEquals(report.items,runBlocking { m.read(v.scope) }?.items)
            }
        }
    }

    internal fun sportProbe(timeline: TestTimeline, run: (PlayerRuntimeController,(() -> Unit) -> Unit,
        (Boolean) -> Unit) -> Unit) = channelPlayer(timeline.sport?.takeIf { it.finite }?.case ?: "channel", timeline=timeline) { scenario,c,fixture ->
        run(c,{ action -> scenario.onActivity { action() } }, { useB ->
            c.onEvent(PlayerEvent.OnSourceStreamSelected(fixture.stream(if (useB) fixture.sourceB else fixture.sourceA)),
                showPlaybackControls = false)
        })
        android.util.Log.i("C21Clock","sportLookups=${fixture.lookups.get()} media=${fixture.media.get()}")
    }

    internal fun durationProbe(timeline: TestTimeline, run: (PlayerRuntimeController,(() -> Unit) -> Unit) -> Unit) =
        channelPlayer(timeline.route, timeline=timeline) { scenario,c,_ ->
            run(c) { action -> scenario.onActivity { action() } }
        }

    /** Same synthetic HLS, non-loopback server, clock and controller for both APKs. */
    @Test(timeout = 90_000)
    fun c24PartialBody() = slowVod("partial")

    @Test(timeout = 90_000)
    fun c24ResidualHold() = slowVod("residual")

    // The fixture also compiles against C23, which lacks the C24 string resources.
    @Test(timeout = 105_000)
    fun c24WaitForSlowBody() = slowVod("patience")

    private fun slowVod(stimulus: String) = channelPlayer("movie", stimulus = stimulus) { scenario, c, fixture ->
        val original = checkNotNull(c._exoPlayer)
        val attempt = c.attemptDiagnostics.current(c.playbackHttpConsent.generation)?.id
        val start = SystemClock.elapsedRealtime()
        var blocked = -1L
        var resumed = -1L
        var last = -1L
        var next = 0L
        var partial = false
        var checked = 0
        var watched = 0
        var beforeFrames = 0
        var beforeAudio = 0
        var advanced = false
        var returned = false
        val patience = stimulus == "patience"
        var notice = false
        var choice = false
        var focused = false
        var cleared = false
        var inspectedNotice = false
        var inspectedChoice = false
        val accept = c.usageMeter.enabled.value
        fun label(name: String, fallback: String): String {
            val id = c.context.resources.getIdentifier(name,"string",c.context.packageName)
            return if (id == 0) fallback else c.context.getString(id)
        }
        val waitText = label("vod_wait","Keep waiting")
        val loadingText = label("vod_still_loading","Still loading. Your position is preserved.")
        fun visible(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        val limit = if (patience) 85_000L else 60_000L
        while (SystemClock.elapsedRealtime() - start < limit && !advanced) {
            if (patience && blocked >= 0) {
                val age = SystemClock.elapsedRealtime() - start - blocked
                if (!inspectedNotice && age >= 18_000) {
                    inspectedNotice = true
                    notice = visible(loadingText)
                    android.util.Log.i("C18Lab","patience age=$age notice=$notice")
                }
                if (!inspectedChoice && age >= 47_500) {
                    inspectedChoice = true
                    choice = visible(waitText)
                    focused = compose.onAllNodes(hasText(waitText) and isFocused()).fetchSemanticsNodes().size == 1
                    if (accept && focused) {
                        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                        Thread.sleep(500)
                        cleared = !visible(waitText)
                    }
                    android.util.Log.i("C18Lab","patience age=$age choice=$choice focus=$focused accept=$accept cleared=$cleared")
                }
            }
            scenario.onActivity {
                val time = SystemClock.elapsedRealtime() - start
                val p = c._exoPlayer ?: return@onActivity
                val pos = p.currentPosition
                val ahead = p.bufferedPosition - pos
                val total = p.totalBufferedDuration
                val frames = p.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                val audio = p.audioDecoderCounters?.renderedOutputBufferCount ?: 0
                if (p.playbackState == Player.STATE_BUFFERING && c.hasRenderedFirstFrame) {
                    if (blocked < 0) {
                        blocked = time
                        beforeFrames = frames
                        beforeAudio = audio
                    }
                    if (ahead > 0 || total > 0) partial = true
                    if (time-blocked in 18000L..20500L && ahead>0 && total>0) {
                        checked++
                        if (c.stallWatchdogJob?.isActive==true) watched++
                    }
                }
                if (time >= next) {
                    android.util.Log.i("C18Lab", "$stimulus t=$time pos=$pos ahead=$ahead total=$total state=${p.playbackState} frames=$frames audio=$audio watch=${c.stallWatchdogJob?.isActive == true} pending=${c.playbackRecovery != null} request=${fixture.injections.get()}")
                    next = time + 900
                }
                if (blocked >= 0 && p.isPlaying && frames > beforeFrames && audio > beforeAudio) {
                    if (resumed < 0) { resumed = time; last = pos }
                    returned = true
                    advanced = pos - last >= 5000
                }
            }
            Thread.sleep(125)
        }
        val clean = !patience || (!visible(loadingText) && !visible(waitText))
        scenario.onActivity {
            val same = c._exoPlayer === original && c.attemptDiagnostics.current(c.playbackHttpConsent.generation)?.id == attempt
            val code = c.context.packageManager.getPackageInfo(c.context.packageName,0).longVersionCode
            android.util.Log.i("C18Lab", "slow stimulus=$stimulus checked=$checked watched=$watched code=$code meter=${c.usageMeter.enabled.value} blocked=$blocked resumed=$resumed partial=$partial same=$same returned=$returned advanced=$advanced requests=${fixture.injections.get()} lookups=${fixture.lookups.get()}")
            check(fixture.injections.get() >= 1 && blocked >= 0 && advanced)
            if (patience) {
                android.util.Log.i("C18Lab","patience code=$code meter=$accept notice=$notice choice=$choice focus=$focused cleared=$cleared clean=$clean")
                check(inspectedChoice && clean)
                if (code >= 1109L) check(notice && choice && focused && (!accept || cleared))
            }
            if (stimulus=="residual" || patience) {
                check(checked > 0)
                if (code >= 1109L) check(watched == checked)
            }
            if (code >= 1109L) check(same && fixture.injections.get() == 1 && fixture.lookups.get() == 0)
        }
    }

    @Test(timeout = 70_000)
    fun c24TransientSegment404() = channelPlayer(stimulus = "missing") { scenario, c, fixture ->
        val start = SystemClock.elapsedRealtime()
        var after = -1L
        var firstAudio = -1L
        var last = -1L
        var frames = 0
        var audio = 0
        var reopens = 0
        var attempt = c.attemptDiagnostics.current(c.playbackHttpConsent.generation)?.id
        fixture.missing.set(true)
        var returned = false
        while (!returned && SystemClock.elapsedRealtime() - start < 45_000) {
            scenario.onActivity {
                val p = c._exoPlayer ?: return@onActivity
                val time = SystemClock.elapsedRealtime() - start
                val now = c.attemptDiagnostics.current(c.playbackHttpConsent.generation)?.id
                if (attempt != now && now != null) { reopens++; attempt = now; frames = 0; audio = 0 }
                val v = p.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                val a = p.audioDecoderCounters?.renderedOutputBufferCount ?: 0
                if (fixture.injections.get() > 0) {
                    if (a > audio && firstAudio < 0) firstAudio = time
                    if (v > frames && after < 0) after = time
                    if (v > frames && a > audio && p.isPlaying) last = time
                    returned = last >= 15_000 && after >= 0 && firstAudio >= 0
                }
                frames = v
                audio = a
            }
            Thread.sleep(100)
        }
        android.util.Log.i("C18Lab", "segment404 injections=${fixture.injections.get()} returned=$returned firstFrames=$after firstAudio=$firstAudio last=$last reopens=$reopens lookups=${fixture.lookups.get()}")
        check(fixture.injections.get() == 1 && returned)
    }

    /** The local repair can recover on the original attempt. Require a complete load of
     * the exact missing segment and sustained output after it, even if other data was buffered. */
    @Test(timeout=75_000)
    fun c24SameSegment() = channelPlayer(stimulus="fixed") { scenario,c,fixture ->
        val start=SystemClock.elapsedRealtime()
        var current=checkNotNull(c.attemptDiagnostics.current(c.playbackHttpConsent.generation)).id
        val original = checkNotNull(c._exoPlayer)
        var loadedAt = -1L
        var loadedBytes = -1L
        val observer = object : AnalyticsListener {
            override fun onLoadCompleted(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData,
            ) {
                if (mediaLoadData.dataType != C.DATA_TYPE_MEDIA ||
                    loadEventInfo.uri.path != "/segment/6.ts" || fixture.fixedBodies.get() == 0) return
                loadedAt = SystemClock.elapsedRealtime()
                loadedBytes = loadEventInfo.bytesLoaded
            }
        }
        scenario.onActivity { original.addAnalyticsListener(observer) }
        var reopens=0
        var video=0
        var audio=0
        var atVideo=-1L
        var atAudio=-1L
        var atBoth=-1L
        var durable=-1L
        var lastOld=-1L
        var switched=-1L
        var playingAt=-1L
        var healthy=false
        fixture.missing.set(true)
        while(SystemClock.elapsedRealtime()-start < 45_000 && !healthy) {
            scenario.onActivity {
                val now=SystemClock.elapsedRealtime()
                val p=c._exoPlayer ?: return@onActivity
                val id=c.attemptDiagnostics.current(c.playbackHttpConsent.generation)?.id
                val injected=fixture.failureAt.get()
                if(id!=null && id!=current) {
                    reopens++
                    current=id
                    video=0
                    audio=0
                    if (switched<0) switched=now
                    playingAt=-1L
                }
                val v=p.videoDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount } ?: 0
                val a=p.audioDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount } ?: 0
                if (injected < 0 && v > video && a > audio) lastOld=now
                if (injected > 0 && loadedAt >= injected && id != null && p === original) {
                    if (v>video && atVideo<0) atVideo=now-injected
                    if (a>audio && atAudio<0) atAudio=now-injected
                    if (p.isPlaying && a>audio && v>video) {
                        if(atBoth<0) atBoth=now-injected
                        if(playingAt<0) playingAt=now
                        if(now-playingAt>=5000 && now-injected>=15000) {
                            healthy=true
                            durable=now-injected
                        }
                    }
                    if(!p.isPlaying) playingAt=-1L
                }
                video=v
                audio=a
            }
            Thread.sleep(100)
        }
        val t=fixture.failureAt.get()
        android.util.Log.i("C18Lab","fixed segment=6 errorMs=${t-start} hits=${fixture.injections.get()} switchMs=${if(switched<0)-1 else switched-t} videoMs=$atVideo audioMs=$atAudio bothMs=$atBoth durableMs=$durable gapMs=${if(atBoth<0 || lastOld<0)-1 else t+atBoth-lastOld} reopens=$reopens lookups=${fixture.lookups.get()} healthy=$healthy")
        scenario.onActivity { original.removeAnalyticsListener(observer) }
        android.util.Log.i("C18Lab", "fixed bodyCount=${fixture.fixedBodies.get()} bytes=$loadedBytes expected=${fixture.fixedSize} loadedMs=${loadedAt-t}")
        check(t > start && fixture.injections.get() == 1 && healthy)
        check(fixture.fixedBodies.get() == 1 && loadedBytes == fixture.fixedSize.toLong())
        check(reopens == 0 && fixture.lookups.get() == 0 && atBoth >= loadedAt - t)
    }

    private fun channelPlayer(
        contentType: String = "channel",
        startSequence: Int = 0,
        lab: C17Live? = null,
        timeline: TestTimeline? = null,
        stimulus: String = "",
        exercise: (ActivityScenario<TclPlaybackFixtureActivity>, PlayerRuntimeController, PlaybackFixture) -> Unit,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val network = context.getSystemService(ConnectivityManager::class.java)
        val address = checkNotNull(network.getLinkProperties(network.activeNetwork))
            .linkAddresses.map { it.address }.filterIsInstance<Inet4Address>().first { !it.isLoopbackAddress }
        val segments = List(4) { index ->
            instrumentation.context.assets.open(if (startSequence == 100) "c17-step-$index.ts" else "a11-fixture-$index.ts").use { it.readBytes() }
        }
        MockWebServer().use { http ->
            http.start(address, 0)
            val fixture = PlaybackFixture(http, segments, startSequence, lab, checkNotNull(address.hostAddress),timeline,stimulus)
            val live = timeline?.live ?: (contentType == "channel")
            val initialUrl = if (timeline?.sport?.direct == true) fixture.sourceB else if (live) fixture.sourceA else fixture.vod
            // This server binds to the emulator NIC (not necessarily loopback).
            val meter = (context.applicationContext as com.nuvio.tv.NuvioApplication).profileStores.get().usageMeter
            val origin = android.net.Uri.parse(initialUrl).host
            meter.fixtureHost = { it == origin || it == address.hostAddress ||
                it == "localhost" || it == "127.0.0.1" || remoteMedia(it) }
            val addonKey = MessageDigest.getInstance("SHA-256").digest(fixture.addonUrl.toByteArray())
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val intent = Intent(context, TclPlaybackFixtureActivity::class.java).apply {
                putExtra("streamUrl", initialUrl)
                if (lab?.declared == true) putExtra("streamType", "hls")
                putExtra("title", "A11 fixture")
                if (contentType.isNotEmpty()) putExtra("contentType", contentType)
                if (!live && timeline?.route != "movie") {
                    putExtra("season", "1")
                    putExtra("episode", "1")
                }
                putExtra("contentId", "a11-fixture")
                putExtra("videoId", "a11-fixture")
                putExtra("startFromBeginning", "true")
                putExtra("addonName", PlaybackFixture.ADDON)
                putExtra("addonSourceKey", addonKey)
                if (live && timeline?.linked != false) putExtra("liveChannel", kotlinx.serialization.json.Json.encodeToString(
                    LiveChannel(addonKey, "tv", "a11-fixture", "Synthetic channel", PlaybackFixture.ADDON)
                ))
                putExtra("streamName", PlaybackFixture.STREAM)
            }
            ActivityScenario.launch<TclPlaybackFixtureActivity>(intent).use { scenario ->
                val (model, originalMode) = scenario.prepareFixturePlayer()
                val controller = model.controller
                val httpMode = controller.deviceLocalPlayerPreferences.playbackHttpMode
                try {
                    runBlocking {
                        withTimeout(12_000L) {
                            controller.addonRepository.addAddon(fixture.addonUrl)
                            controller.addonRepository.getInstalledAddons().first { addons ->
                                addons.any { it.displayName == PlaybackFixture.ADDON }
                            }
                        }
                    }
                    scenario.showPlayer(model)
                    scenario.awaitPlayback(controller, "initial fixture playback") {
                        currentStreamUrl == initialUrl && _exoPlayer?.isPlaying == true &&
                            (timeline != null || !live || playbackRecoverySession.continuity.continuousLive) && fixture.media.get() > 0
                    }
                    exercise(scenario, controller, fixture)
                } finally {
                    scenario.onActivity { controller.stopAndRelease(); httpMode.save(originalMode) }
                    runBlocking { withTimeout(5_000L) { controller.addonRepository.removeAddon(fixture.addonUrl) } }
                }
            }
        }
    }

    private fun ActivityScenario<TclPlaybackFixtureActivity>.readVisit(
        controller: PlayerRuntimeController, fixture: PlaybackFixture
    ): LiveChannel {
        lateinit var host: TclPlaybackFixtureActivity
        onActivity { host = it }
        val hash = liveOrigin(fixture.addonUrl)
        return runBlocking {
            // Wait for the actual progress tick and asynchronous DataStore write on the emulator.
            val started = SystemClock.elapsedRealtime()
            val snapshot = kotlinx.coroutines.withTimeoutOrNull(12_000L) {
                host.stores.get(controller.profileId, LiveTvLists.FEATURE).data.first { prefs ->
                    LiveTvLists.read(prefs).recent.any { it.origin == hash }
                }
            } ?: error("No persisted visit for the playing origin after 12 s")
            val visit = LiveTvLists.read(snapshot).recent.single { it.origin == hash }
            assertTrue("Confirmed visit needs an actual timestamp", visit.accessed > 0)
            android.util.Log.i("C15Fixture", "visitConfirmed waitMs=${SystemClock.elapsedRealtime() - started}")
            visit
        }
    }

    private fun manual(tag: String, key: Key = Key.DirectionCenter) {
        val target = compose.onNodeWithTag("manual-$tag")
        target.performSemanticsAction(SemanticsActions.RequestFocus)
        target.performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test(timeout = 90_000)
    fun c21NavigateWhilePlaying() = channelPlayer("series") { scenario,c,fixture ->
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val version = context.packageManager.getPackageInfo(context.packageName,0).longVersionCode
        check(version in 1106L..1120L)
        val originalOrderOnly = version >= 1108L
        val baseline = version == 1106L
        val meter = (context.applicationContext as com.nuvio.tv.NuvioApplication).profileStores.get().usageMeter
        val enabled = meter.enabled.value
        val episode = Video("a11-episode-2", "Second episode", null, null, season=1, episode=2, overview=null)
        scenario.onActivity { c.onEvent(PlayerEvent.OnShowSourcesPanel) }
        scenario.awaitPlayback(c,"current series panel") { uiState.value.sourceAllStreams.size == 4 }
        val player = checkNotNull(c._exoPlayer)
        val visit = c.usageVisit
        val gen = c.playbackHttpConsent.generation
        val attempts = visit?.snapshot(SystemClock.elapsedRealtime())?.item?.attempts
        var position = -1L
        var frames = 0
        var sound = 0
        scenario.onActivity {
            position = player.currentPosition
            frames = player.videoDecoderCounters?.renderedOutputBufferCount ?: 0
            sound = player.audioDecoderCounters?.renderedOutputBufferCount ?: 0
        }
        val opened = fixture.lookups.get()
        val probes = fixture.probes.get()
        run {
            manual("QUALITY")
            manual("option-2")
            compose.onNodeWithTag("manual-card-0").assertDoesNotExist()
            if (originalOrderOnly) {
                compose.onNodeWithTag("manual-ORDER").assertDoesNotExist()
            } else {
                manual("ORDER")
                manual(if (baseline) "option-1" else "option-3")
            }
            if (baseline) {
                manual("ORIGIN")
                manual("option-1")
            } else {
                manual("card-1",Key.DirectionRight)
            }
            val origin = c.uiState.value.sourceSelectedAddonFilter
            check(!origin.isNullOrEmpty())
            assertEquals(origin,c.uiState.value.sourceFallbackAddonFilter)
            if (baseline) {
                manual("ORIGIN")
                manual("option-0")
            } else {
                manual("strip",Key.DirectionLeft)
                manual("strip",Key.DirectionRight)
                manual("clear")
                assertEquals(origin,c.uiState.value.sourceFallbackAddonFilter)
                manual("strip")
                manual("strip")
            }
            assertEquals(null,c.uiState.value.sourceSelectedAddonFilter)
            assertEquals(null,c.uiState.value.sourceFallbackAddonFilter)
            assertEquals(opened,fixture.lookups.get())
            assertEquals(probes,fixture.probes.get())
        }
        scenario.onActivity {
            c.onEvent(PlayerEvent.OnDismissSourcesPanel)
            c._uiState.update { it.copy(episodesAll=listOf(episode),episodesSelectedSeason=1) }
            c.onEvent(PlayerEvent.OnShowEpisodesPanel)
            c.onEvent(PlayerEvent.OnEpisodeSelected(episode,manualSelection=true))
        }
        scenario.awaitPlayback(c,"second series panel") { uiState.value.episodeAllStreams.size == 4 }
        assertEquals(opened+1,fixture.lookups.get())
        run {
            if (originalOrderOnly) {
                compose.onNodeWithTag("manual-ORDER").assertDoesNotExist()
            } else {
                manual("ORDER")
                manual("option-2")
            }
            manual("card-0",Key.DirectionDown)
        }
        scenario.onActivity {
            c.onEvent(PlayerEvent.OnBackFromEpisodeStreams)
            c.onEvent(PlayerEvent.OnDismissEpisodesPanel)
            c.onEvent(PlayerEvent.OnShowSourcesPanel)
        }
        scenario.awaitPlayback(c,"same playback and clocks") {
            uiState.value.showSourcesPanel && player.isPlaying && player.currentPosition > position+500 &&
                (player.videoDecoderCounters?.renderedOutputBufferCount ?: 0)>frames &&
                (!player.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO) ||
                    (player.audioDecoderCounters?.renderedOutputBufferCount ?: 0)>sound)
        }
        scenario.onActivity {
            assertTrue(player === c._exoPlayer)
            assertTrue(visit === c.usageVisit)
            assertEquals(attempts,c.usageVisit?.snapshot(SystemClock.elapsedRealtime())?.item?.attempts)
            assertEquals(gen,c.playbackHttpConsent.generation)
            assertEquals(enabled,meter.enabled.value)
            assertEquals(fixture.vod,c.currentStreamUrl)
            android.util.Log.i("C18Lab","navigation baseline=$baseline meter=$enabled positionDelta=${player.currentPosition-position} frames=${(player.videoDecoderCounters?.renderedOutputBufferCount ?: 0)-frames} audio=${(player.audioDecoderCounters?.renderedOutputBufferCount ?: 0)-sound} extraLookups=0 extraProbes=0 newVisits=0 swaps=0")
        }
        assertEquals(opened+1,fixture.lookups.get())
        assertEquals(probes,fixture.probes.get())
        if (!baseline) {
            // Extra C22 observation after the common C21/C22 measurements.
            scenario.onActivity {
                c.onEvent(PlayerEvent.OnDismissSourcesPanel)
                c.onEvent(PlayerEvent.OnShowMoreDialog)
            }
            compose.waitForIdle()
            compose.onNodeWithTag("plus-action-STATS").performSemanticsAction(SemanticsActions.OnClick)
            compose.onNodeWithTag("plus-stats-panel").assertExists()
            scenario.onActivity {
                c.hideControls()
                c.onEvent(PlayerEvent.OnShowSourcesPanel)
                position = player.currentPosition
            }
            scenario.awaitPlayback(c,"sources with statistics") { uiState.value.sourceAllStreams.size == 4 }
            manual("strip",Key.DirectionRight)
            check(!c.uiState.value.sourceSelectedAddonFilter.isNullOrEmpty())
            manual("strip",Key.DirectionLeft)
            assertEquals(null,c.uiState.value.sourceSelectedAddonFilter)
            compose.onNodeWithTag("plus-stats-panel").assertExists()
            scenario.onActivity {
                c.onEvent(PlayerEvent.OnDismissSourcesPanel)
                c.hideControls()
            }
            compose.waitForIdle()
            compose.onNodeWithTag("plus-stats-panel").assertExists()
            scenario.onActivity {
                check(c._exoPlayer === player && player.isPlaying)
                check(!c.uiState.value.showSourcesPanel && !c.uiState.value.showMoreDialog)
                android.util.Log.i("C18Lab","stats beforeBack=true playing=true")
            }
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.onNodeWithTag("plus-stats-panel").assertDoesNotExist()
            scenario.onActivity {
                android.util.Log.i("C18Lab","stats afterBack=true same=${c._exoPlayer===player} ended=${c.uiState.value.playbackEnded}")
                check(c._exoPlayer === player)
            }
            scenario.awaitPlayback(c,"close statistics without exit") {
                _exoPlayer === player && player.isPlaying && player.currentPosition > position+500
            }
            assertEquals(opened+1,fixture.lookups.get())
            assertEquals(probes,fixture.probes.get())
            assertTrue(visit === c.usageVisit)
            assertEquals(gen,c.playbackHttpConsent.generation)
            android.util.Log.i("C18Lab","stats opened=true navigated=true closed=true continued=true meter=$enabled")
        }
    }

    private fun exerciseFiltersWhilePlaying(
        scenario: ActivityScenario<TclPlaybackFixtureActivity>,
        controller: PlayerRuntimeController,
        fixture: PlaybackFixture,
    ): Int {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fixture.browseSources.set(true)
        scenario.onActivity { controller.onEvent(PlayerEvent.OnShowSourcesPanel) }
        scenario.awaitPlayback(controller, "source panel loaded its full results") {
            !uiState.value.isLoadingSourceStreams && uiState.value.sourceMatchingCount == 108
        }
        val lookups = fixture.lookups.get()
        val probes = fixture.probes.get()
        var generation = 0L
        var player: Player? = null
        scenario.onActivity {
            generation = controller.playbackHttpConsent.generation
            player = controller._exoPlayer
        }
        val locales = context.resources.configuration.locales
        val label = Locale.forLanguageTag("pt").getDisplayLanguage(locales[0]).replaceFirstChar { it.titlecase(locales[0]) }
        compose.onNodeWithText(context.getString(R.string.stream_filter_option_count, label, 105))
            .performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        scenario.awaitPlayback(controller, "language applied before paging") {
            uiState.value.sourceMatchingCount == 105 && uiState.value.sourceFilteredStreams.size == 100
        }
        compose.onNodeWithText(context.getString(R.string.stream_filter_clear))
            .performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        scenario.awaitPlayback(controller, "cleared filters") { uiState.value.sourceMatchingCount == 108 }
        scenario.onActivity {
            assertTrue(controller._exoPlayer === player)
            assertEquals(generation, controller.playbackHttpConsent.generation)
            assertEquals(fixture.sourceA, controller.currentStreamUrl)
            assertTrue(checkNotNull(controller._exoPlayer).playWhenReady)
            controller.onEvent(PlayerEvent.OnDismissSourcesPanel)
        }
        assertEquals(lookups, fixture.lookups.get())
        assertEquals(probes, fixture.probes.get())
        fixture.browseSources.set(false)
        android.util.Log.i("A11Fixture", "filters total=108 matched=105 page=100 extraLookups=0 probes=0 rebuiltPlayers=0 swaps=0")
        return lookups
    }

    private fun ActivityScenario<TclPlaybackFixtureActivity>.prepareFixturePlayer(): Pair<PlayerViewModel, PlaybackHttpMode> {
        lateinit var host: TclPlaybackFixtureActivity
        onActivity { host = it }
        val mode = host.playerPreferences.playbackHttpMode
        val original = runBlocking {
            withTimeout(8_000L) {
                host.profileManager.activeProfileReady.first { it }
                val saved = mode.awaitPolicy().mode
                mode.save(PlaybackHttpMode.ALLOW)
                mode.state.first { it.policy?.mode == PlaybackHttpMode.ALLOW && !it.saving }
                saved
            }
        }
        lateinit var model: PlayerViewModel
        onActivity { model = ViewModelProvider(it)[PlayerViewModel::class.java] }
        return model to original
    }

    private fun ActivityScenario<TclPlaybackFixtureActivity>.showPlayer(model: PlayerViewModel) {
        onActivity { activity ->
            activity.setContent {
                NuvioTheme { PlayerScreen(viewModel = model, onBackPress = { _, _, _, _, _ -> }) }
            }
            model.attachHostActivity(activity)
            model.startInitialPlaybackIfNeeded()
        }
    }

    private fun ActivityScenario<TclPlaybackFixtureActivity>.reopenWithWarning(
        controller: PlayerRuntimeController,
        fixture: PlaybackFixture,
        url: String,
    ): AtomicReference<String?> {
        fixture.warningUrl.set(url)
        val end = AtomicReference<String?>()
        onActivity {
            controller.releasePlayer(flushPlaybackState = false, keepPlaybackRecovery = true)
            controller.reinitializeCurrentStream(keepPlaybackRecovery = true)
        }
        awaitPlayback(controller, "new engine for the warning") { _exoPlayer != null }
        onActivity {
            checkNotNull(controller._exoPlayer).addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) end.compareAndSet(null, "ENDED")
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    end.compareAndSet(null, "error ${error.errorCode}")
                }
            })
        }
        return end
    }

    private fun ActivityScenario<TclPlaybackFixtureActivity>.awaitPlayback(
        controller: PlayerRuntimeController,
        milestone: String,
        timeoutMs: Long = 25_000L,
        condition: PlayerRuntimeController.() -> Boolean,
    ) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        var observed = false
        var status = ""
        while (SystemClock.elapsedRealtime() < deadline) {
            // C24DisplayTest deliberately runs with the platform frame clock.
            val trial = InstrumentationRegistry.getArguments().getString("trial").orEmpty()
            if (!trial.startsWith("display-") && !trial.startsWith("repair-")) {
                compose.waitForIdle()
            }
            onActivity {
                observed = controller.condition()
                val player = controller._exoPlayer
                status = "state=${player?.playbackState} live=${player?.isCurrentMediaItemDynamic} " +
                    "position=${player?.currentPosition} phase=${controller.currentLoadingPhase} " +
                    "started=${controller.initialPlaybackStarted} engine=${controller.currentInternalPlayerEngine} " +
                    "preparing=${controller.playbackPreparationJob?.isActive} " +
                    "duration=${player?.duration} video=${player?.videoSize?.width} " +
                    "audioSelected=${player?.currentTracks?.isTypeSelected(C.TRACK_TYPE_AUDIO)} " +
                    "videoSelected=${player?.currentTracks?.isTypeSelected(C.TRACK_TYPE_VIDEO)} errorPresent=${controller.uiState.value.error != null}"
            }
            if (observed) return
            Thread.sleep(50)
        }
        throw AssertionError("Timed out at $milestone ($status)")
    }

    private class PlaybackFixture(http: MockWebServer, private val segments: List<ByteArray>, private val startSequence: Int = 0, private val lab: C17Live? = null,
        host: String = http.url("/").host,
        private val timeline: TestTimeline? = null,
        private val stimulus: String = "",
    ) {
        val injections = AtomicInteger()
        val missing = AtomicBoolean()
        val failureAt = java.util.concurrent.atomic.AtomicLong(-1L)
        val fixedBodies = AtomicInteger()
        val fixedSize get() = segments[6 % segments.size].size
        // Explicit numeric address keeps the no-DNS window scenario independent of emulator reverse DNS.
        private val base = http.url("/").newBuilder().host(host).build()
        private fun url(path: String) = checkNotNull(base.resolve(path))
        val addonUrl = url("/addon").toString()
        val sourceA = url("/a.m3u8").toString()
        val sourceB = url("/b.m3u8").toString()
        val opaque = url("/opaque").toString()
        val slow = url("/slow.m3u8").toString()
        val slowStarted = AtomicBoolean()
        val serveMp4 = AtomicBoolean()
        val largerSegments = AtomicBoolean()
        private val larger by lazy {
            InstrumentationRegistry.getInstrumentation().context.assets.open("c15-360p.ts").use { it.readBytes() }
        }
        val opaqueGets = AtomicInteger()
        val opaqueHeads = AtomicInteger()

        fun stream(url: String, type: String? = null) =
            com.nuvio.tv.data.remote.dto.StreamDto(url = url).toDomain(ADDON, null)
                .copy(declaredType = type, addonSourceKey = liveOrigin(addonUrl))

        val vod = url("/vod.m3u8").toString()
        val episode = url("/episode.m3u8").toString()
        val warningUrl = AtomicReference<String?>()
        val browseSources = AtomicBoolean()
        val delayNextMediaSegment = AtomicBoolean()
        val holdForBuffer = AtomicBoolean()
        val segmentHeld = AtomicBoolean()
        val expiredHold = AtomicBoolean()
        val releaseSegment = java.util.concurrent.CountDownLatch(1)
        val includeNext = AtomicBoolean()
        val loseNext = AtomicBoolean()
        val held = AtomicInteger(-1)
        val firstAtRelease = AtomicInteger(-1)
        val releasedAt = java.util.concurrent.atomic.AtomicLong()
        val failNextMediaSegment = AtomicBoolean()
        val sequenceOverride = AtomicInteger(-1)
        val lastSequence = AtomicInteger(startSequence)
        val media = AtomicInteger()
        val probes = AtomicInteger()
        val lookups = AtomicInteger()
        private val openedAt = SystemClock.elapsedRealtime()

        init {
            http.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl?.encodedPath.orEmpty()
                    timeline?.respond(path, request)?.let { media.incrementAndGet(); return it }
                    lab?.respond(path, request)?.let { media.incrementAndGet(); return it }
                    return when {
                        path == "/addon/manifest.json" -> json("""{
                            "id":"local.a11.fixture","version":"1.0.0","name":"$ADDON",
                            "resources":["stream"],"types":["channel","series"],"catalogs":[],"idPrefixes":["a11-"]
                        }""".trimIndent())
                        path.startsWith("/addon/stream/channel/") -> {
                            lookups.incrementAndGet()
                            if (browseSources.get()) {
                                val sources = (1..107).joinToString(",") { index ->
                                    val description = if (index <= 105) "Audio: Portuguese" else "Audio: English"
                                    """{"name":"Synthetic 360p $index","description":"$description","url":"$sourceB?fixture=$index"}"""
                                }
                                json("""{"streams":[{"name":"$STREAM","url":"$sourceA"},$sources]}""")
                            } else {
                                json("""{"streams":[{"name":"$STREAM","url":"$sourceB"}]}""")
                            }
                        }
                        path == "/slow.m3u8" -> {
                            slowStarted.set(true)
                            MockResponse().setBody(playlist(false)).setBodyDelay(3, TimeUnit.SECONDS)
                        }
                        path == "/opaque" -> {
                            val response = MockResponse().setHeader("Content-Type", "video/mp4")
                            if (request.method == "HEAD") {
                                opaqueHeads.incrementAndGet()
                                return response
                            }
                            opaqueGets.incrementAndGet()
                            if (serveMp4.get()) {
                                val bytes = InstrumentationRegistry.getInstrumentation().context.assets
                                    .open("c15-fixture.mp4").use { it.readBytes() }
                                val start = request.getHeader("Range")?.substringAfter("bytes=")?.substringBefore("-")
                                    ?.toIntOrNull() ?: 0
                                if (start > 0) response.setResponseCode(206)
                                    .setHeader("Content-Range", "bytes $start-${bytes.lastIndex}/${bytes.size}")
                                response.setBody(Buffer().write(bytes, start, bytes.size - start))
                            } else response.setBody(playlist(false))
                        }
                        path == "/a.m3u8" || path == "/b.m3u8" -> {
                            if (request.method == "HEAD" || request.getHeader("Range") == "bytes=0-2048") probes.incrementAndGet()
                            else media.incrementAndGet()
                            val url = if (path == "/a.m3u8") sourceA else sourceB
                            MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl")
                                .setBody(playlist(warningUrl.get() == url))
                        }
                        path.startsWith("/addon/stream/series/") -> {
                            lookups.incrementAndGet()
                            json("""{"streams":[
                                {"name":"Episode dub 1080p","description":"Dublado","url":"${if (path.contains("a11-episode-2")) episode else vod}"},
                                {"name":"Episode dub 720p","description":"Dublado","url":"$episode?720"},
                                {"name":"Episode original 1080p","description":"Audio: English","url":"$episode?original"},
                                {"name":"Episode unknown","url":"$episode?unknown"}
                            ]}""".trimIndent())
                        }
                        path == "/vod.m3u8" || path == "/episode.m3u8" -> {
                            if (request.method == "HEAD" || request.getHeader("Range") == "bytes=0-2048") probes.incrementAndGet()
                            else media.incrementAndGet()
                            MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl")
                                .setBody(playlist(finite = true, count = 32))
                        }
                        path.startsWith("/segment/") -> {
                            media.incrementAndGet()
                            if (holdForBuffer.compareAndSet(true, false)) {
                                val heldAt = SystemClock.elapsedRealtime()
                                segmentHeld.set(true)
                                try {
                                    if (!releaseSegment.await(12, TimeUnit.SECONDS)) expiredHold.set(true)
                                } finally {
                                    segmentHeld.set(false)
                                }
                                android.util.Log.i("C18Lab", "log heldMs=${SystemClock.elapsedRealtime()-heldAt} expired=${expiredHold.get()}")
                            }
                            if (failNextMediaSegment.compareAndSet(true, false)) {
                                return MockResponse().setResponseCode(503).setHeader("Retry-After", "1")
                            }
                            val number = path.substringAfterLast('/').substringBefore('.').toInt()
                            if ((stimulus == "residual" || stimulus == "patience") && number == 4 && injections.getAndIncrement() == 0) {
                                // Valid MPEG-TS null packets keep the socket active without advancing
                                // audio or video. The real segment follows at the original timestamp.
                                val bytes = segments[number % segments.size]
                                check(bytes.size % 188 == 0)
                                val packet = ByteArray(188) { 0xff.toByte() }.apply {
                                    this[0]=0x47; this[1]=0x1f; this[3]=0x10
                                }
                                val body = Buffer()
                                val intervals = if (stimulus == "patience") 5 else 2
                                repeat(intervals * (bytes.size / 188)) { body.write(packet) }
                                body.write(bytes)
                                return MockResponse().setHeader("Content-Type","video/mp2t")
                                    .setBody(body).setBodyDelay(10, TimeUnit.SECONDS)
                                    .throttleBody(bytes.size.toLong(),10,TimeUnit.SECONDS)
                            }
                            if (stimulus == "partial" && number == 4 && injections.getAndIncrement() == 0) {
                                val bytes = segments[number % segments.size]
                                return MockResponse().setHeader("Content-Type", "video/mp2t")
                                    .setBody(Buffer().write(bytes)).setBodyDelay(10, TimeUnit.SECONDS)
                                    .throttleBody(bytes.size.toLong() / 3 + 1, 10, TimeUnit.SECONDS)
                            }
                            if (stimulus == "fixed" && number == 6 && missing.compareAndSet(true,false)) {
                                failureAt.set(SystemClock.elapsedRealtime())
                                injections.incrementAndGet()
                                return MockResponse().setResponseCode(404).setHeader("Cache-Control","no-store")
                            }
                            if (stimulus == "fixed" && number == 6 && failureAt.get() > 0) {
                                check(request.method == "GET" && request.getHeader("Range") == null)
                                fixedBodies.incrementAndGet()
                            }
                            if (stimulus == "missing" && missing.compareAndSet(true, false)) {
                                injections.incrementAndGet()
                                android.util.Log.i("C18Lab", "resource=segment status=404 number=$number t=${SystemClock.elapsedRealtime()}")
                                return MockResponse().setResponseCode(404).setHeader("Cache-Control", "no-store")
                            }
                            if (loseNext.compareAndSet(true, false)) {
                                // Keep updates overlapping until the next required sequence falls outside the window.
                                held.set(number)
                                val deadline = SystemClock.elapsedRealtime() + 11500
                                while (lastSequence.get() < number + (if (includeNext.get()) 1 else 2) && SystemClock.elapsedRealtime() < deadline) {
                                    Thread.sleep(50)
                                }
                                Thread.sleep(400)
                                firstAtRelease.set(lastSequence.get())
                                releasedAt.set(SystemClock.elapsedRealtime())
                            }
                            MockResponse().setHeader("Content-Type", "video/mp2t")
                                .setBody(Buffer().write(if (largerSegments.get()) larger else segments[number % segments.size]))
                                .apply {
                                    if (delayNextMediaSegment.compareAndSet(true, false)) setBodyDelay(6, TimeUnit.SECONDS)
                                }
                        }
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
        }

        private fun playlist(finite: Boolean, count: Int = segments.size): String = buildString {
            val first = if (finite) 0 else sequenceOverride.get().takeIf { it >= 0 }
                ?: when {
                    releasedAt.get() > 0 -> firstAtRelease.get() + ((SystemClock.elapsedRealtime() - releasedAt.get()) / 2000).toInt()
                    held.get() >= 0 -> minOf(lastSequence.get() + 2, held.get() + (if (includeNext.get()) 1 else 2))
                    else -> startSequence + ((SystemClock.elapsedRealtime() - openedAt) / 2_000L).toInt()
                }
            if (!finite) lastSequence.set(first)
            append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:$first\n")
            if (!finite) append("#EXT-X-DISCONTINUITY-SEQUENCE:$first\n")
            repeat(count) { index ->
                if (index > 0 && (!finite || index % segments.size == 0)) append("#EXT-X-DISCONTINUITY\n")
                append("#EXTINF:2.0,\n/segment/${first + index}.ts\n")
            }
            if (finite) append("#EXT-X-ENDLIST\n")
        }

        private fun json(payload: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(payload)

        companion object {
            const val ADDON = "A11 Recovery Fixture"
            const val STREAM = "Synthetic 360p channel"
        }
    }
}

@UnstableApi
@RunWith(AndroidJUnit4::class)
class WindowBoundaryTest {
    private val host = ProductionPlaybackRecoveryTest()
    @get:Rule val compose = host.compose
    @Test(timeout = 125000) fun justInside() = host.compareWindow(true, edge = true)
    @Test(timeout = 140000) fun refillThenLoss() = host.compareWindow(true, twice = true)
}

class WindowPairTest {
    private val host = ProductionPlaybackRecoveryTest()
    @get:Rule val compose = host.compose
    @Test(timeout = 125000) fun delayInsideWindow() = host.compareWindow(false)
    @Test(timeout = 125000) fun segmentOutsideWindow() = host.compareWindow(true)
}
