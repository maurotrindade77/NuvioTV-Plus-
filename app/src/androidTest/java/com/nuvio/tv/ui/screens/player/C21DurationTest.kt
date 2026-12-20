package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Run the same ActivityScenario without installing the Compose test scheduler.
 * During long media waits Android must keep recomposing for replacement players.
 * No changes to the app, player, SurfaceView or playback events. */
@UnstableApi
class C24DisplayTest {
    @Test(timeout=950_000L)
    fun surfaceBinding() = C21DurationTest().surfaceBinding()

    @Test(timeout=1_600_000L)
    fun sportCases() = C21DurationTest().sportCases()
}

@UnstableApi
class C21DurationTest {
    private val host = ProductionPlaybackRecoveryTest()
    @get:Rule val compose = host.compose
    private val trial get() = checkNotNull(InstrumentationRegistry.getArguments().getString("trial"))

    /** Distinguish a failed decoder from a detached surface after player replacement. */
    @Test(timeout=950_000)
    fun surfaceBinding() {
        for ((index,mode) in listOf("healthy","swap","cache404","cache404","swap").withIndex()) {
            val clock=TestTimeline(trial,fault=if(mode=="cache404") mode else "")
            val limit=when(mode) { "healthy" -> 15000L; "swap" -> 38000L; else -> 93000L }
            host.sportProbe(clock) { c,main,switch ->
                var first=false
                var back=false
                val picture=PictureProbe()
                var last=0L
                var previous: Any?=null
                var players=0
                val origin=clock.start
                while(now()-origin<limit) {
                    main {
                        val t=now()-origin
                        val p=c._exoPlayer ?: return@main
                        if (p!==previous) { players++; previous=p }
                        val gen=c.playbackHttpConsent.generation
                        val view=c.exoPlayerView
                        val surface=view?.videoSurfaceView as? android.view.SurfaceView
                        val id=c.attemptDiagnostics.current(gen)?.id ?: -1L
                        picture.sample(c,gen,id,t)
                        if(t-last>=500L) {
                            val frames=p.videoDecoderCounters?.apply { ensureUpdated() }
                            val audio=p.audioDecoderCounters?.apply { ensureUpdated() }
                            log("binding=$mode index=$index t=$t attempt=$id gen=$gen players=$players playing=${p.isPlaying} state=${p.playbackState} current=${view?.player===p} attached=${view?.isAttachedToWindow} valid=${surface?.holder?.surface?.isValid} shown=${view?.isShown} height=${p.videoFormat?.height} selected=${p.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)} frames=${frames?.renderedOutputBufferCount} skipped=${frames?.skippedOutputBufferCount} dropped=${frames?.droppedBufferCount} audio=${audio?.renderedOutputBufferCount} pos=${p.currentPosition} ${picture.result()}")
                            last=t
                        }
                        if(mode=="swap" && !first && t>6000) { switch(true); first=true }
                        if(mode=="swap" && !back && t>21000) { switch(false); back=true }
                    }
                    Thread.sleep(170)
                }
                main {
                    log("bindingEnd=$mode index=$index players=$players requests=${clock.served.get()} failures=${clock.fired.get()} ${picture.result()}")
                    c.stopAndRelease()
                }
                check(clock.served.get()>0)
            }
        }
        log("passed=$trial surface=1")
    }

    @Test(timeout = 8_000_000L)
    fun sportCases() {
        SportStudy(host, trial).run()
        log("passed=$trial sport=1")
    }

    @Test(timeout = 9_900_000L)
    fun stagnation() {
        val name = trial
        var samples = 0
        val quick = name.endsWith("-check")
        val routes = listOf("channel","tv","").flatMap { route -> listOf(true,false).map { route to it } }
        val lagStudy = name.startsWith("lag-")
        val loss = name.startsWith("loss-") || lagStudy
        for (pass in 0 until if (quick || loss) 1 else 3) {
            val variants = routes.map { (route,linked) ->
                TestTimeline(name,route,linked,"origin",listOf(1,3,5)[pass])
            } + listOf("proxy","stale","late","segment","permanent","discontinuity","restamped").map { cause ->
                TestTimeline(name,"channel",true,cause, listOf(1,3,5)[pass])
            } + listOf("tv","movie","event").map { TestTimeline(name,it,false,"finite") }
            // Supplemental smoke study only. Keep the full 48-case campaign unchanged.
            val replay = quick && InstrumentationRegistry.getArguments().getString("staleBoundary") == "true"
            val probes = if (replay) listOf(1, 10, 10, 1).map {
                TestTimeline(name, fault = "stale", staleResponse = it)
            } else emptyList()
            val experiments = when {
                lagStudy -> (if (quick) listOf("paced404","shifted404") else listOf("late404"))
                    .map { TestTimeline(name, fault=it) }
                loss -> (if (quick) listOf("single404") else listOf("single404","alt404","both404",
                    "cache404","permanent404","late404")).map { TestTimeline(name, fault=it) }
                quick -> variants.take(1) + probes
                else -> variants
            }
            for (clock in experiments) {
                host.durationProbe(clock) { c, main ->
                    val pictures = PictureProbe()
                    val gc = android.os.Debug.getRuntimeStat("art.gc.gc-count")
                    var lastTimer: Any? = null
                    var lastAttempt = -1L
                    var previous = -1L
                    var lastFrames = 0
                    var lastAudio = 0
                    var crossing = -1L
                    var advanced = 0L
                    var prior = -1L
                    var changes = 0
                    var rendered = false
                    var postVideo = -1L
                    var postAudio = -1L
                    var recovered = 0L
                    var returning = false
                    var prevSample = 0L
                    val duration = when {
                        clock.fault=="late404" -> 1_040_000
                        lagStudy -> 95_000
                        loss && !quick -> 155_000
                        clock.staleResponse != null -> 123000
                        quick -> 46000
                        !clock.live -> 20000
                        clock.fault == "permanent" -> 57000
                        else -> 123000
                    }
                    log("case=$samples pass=$pass route=${clock.route.ifEmpty { "absent" }} linked=${clock.linked} fault=${clock.fault} step=${clock.advance}")
                    clock.staleResponse?.let { log("edgeCase=$samples response=$it") }
                    var tick = 0
                    var shifted = false
                    while (now()-clock.start < duration) {
                        val posted = now()
                        main {
                            val p = c._exoPlayer
                            val gen = c.playbackHttpConsent.generation
                            val time = now()-clock.start
                            val attempt = c.attemptDiagnostics.current(gen)?.id ?: lastAttempt
                            pictures.sample(c,gen,attempt,time)
                            val timer = c.stableProgressResetJob
                            if (timer != null && timer !== lastTimer) {
                                lastTimer = timer
                                log("timer=$time generation=$gen continuous=${c.playbackRecoverySession.continuity.continuousLive} live=${p?.isCurrentMediaItemLive} dynamic=${p?.isCurrentMediaItemDynamic}")
                            }
                            val manifest = p?.currentManifest as? androidx.media3.exoplayer.hls.HlsManifest
                            val applied = manifest?.mediaPlaylist?.mediaSequence ?: -1
                            val pos = p?.currentPosition ?: -1
                            // Synthetic viewer action only in the predeclared counterfactual.
                            if (clock.fault=="shifted404" && !shifted && time>=5000 && p?.isPlaying==true && pos>=30030) {
                                shifted=true
                                log("viewer=$time from=$pos to=${pos-30030L}")
                                p.seekTo(pos-30030L)
                            }
                            if (lagStudy && tick%4==0) log("lagSample=$time cpu=${android.os.Process.getElapsedCpuTime()} speed=${p?.playbackParameters?.speed} height=${p?.videoFormat?.height} liveOffset=${p?.currentLiveOffset}")
                            val point = if (applied>=0 && pos>=0) applied*3003L+pos else -1L
                            val frames = p?.videoDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount } ?: 0
                            val audio = p?.audioDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount } ?: 0
                            if (attempt != lastAttempt) {
                                if (lastAttempt >= 0) changes++
                                prior = previous
                                advanced = 0L
                                crossing = -1L
                                lastAttempt = attempt
                                lastFrames = 0
                                lastAudio = 0
                                log("generation=$gen attempt=$attempt t=$time previous=$previous")
                            }
                            if (loss && time >= clock.first404.get()) {
                                val videoAdvanced = frames > lastFrames
                                val audioAdvanced = audio > lastAudio
                                if (videoAdvanced && postVideo < 0) postVideo = time
                                if (audioAdvanced && postAudio < 0) postAudio = time
                                if (p?.isPlaying == true && videoAdvanced && audioAdvanced) {
                                    if (returning) recovered += (time-prevSample).coerceIn(0L,450L)
                                    returning = true
                                } else returning = false
                                prevSample = time
                            }
                            if (point>=0 && frames>lastFrames && audio>lastAudio && p?.isPlaying == true) {
                                rendered = true
                                if (prior>=0 && point>prior) {
                                    if (crossing<0) {
                                        crossing = time
                                        log("beyondMs=$time point=$point prior=$prior jump=${point-prior}")
                                    } else advanced += (point-previous).coerceIn(0L,450L)
                                }
                                previous = point
                            }
                            lastFrames = frames
                            lastAudio = audio
                            if (tick++%4==0) log("t=$time main=${now()-posted} gen=$gen applied=$applied position=$pos point=$point frames=$frames audio=$audio buffer=${p?.totalBufferedDuration} playing=${p?.isPlaying} state=${p?.playbackState} dropped=${p?.videoDecoderCounters?.droppedBufferCount}")
                        }
                        Thread.sleep(220L)
                    }
                    main {
                        val trace = c.livePlaybackTrace.snapshot(now()).orEmpty()
                        log("result=$samples ${pictures.result()} reopens=$changes beyond=$crossing advanced=$advanced rendered=$rendered stuck=${trace.contains("playlist_stuck")} served=${clock.served.get()} ended=${c._exoPlayer?.playbackState==Player.STATE_ENDED}")
                        if (loss) {
                            log("loss=${clock.fault} first404=${clock.first404.get()} rejected=${clock.fired.get()} postVideo=$postVideo postAudio=$postAudio postBothMs=$recovered reopens=$changes routeSwitches=${clock.switches.get()} terminal=${c.uiState.value.error!=null}")
                            check(clock.fired.get()>0)
                            if (clock.fault=="shifted404") check(shifted)
                        }
                        c.stopAndRelease()
                    }
                    val runtime = Runtime.getRuntime()
                    val collected = android.os.Debug.getRuntimeStat("art.gc.gc-count")
                    log("memoryCase=$samples java=${runtime.totalMemory()-runtime.freeMemory()} native=${android.os.Debug.getNativeHeapAllocatedSize()} gcBefore=$gc gcAfter=$collected")
                    check(rendered && clock.served.get()>0)
                }
                samples++
            }
        }
        log("passed=$name samples=$samples")
    }

    @Test(timeout = 10_600_000L)
    fun continuous() {
        val name = trial
        val crossFilm = name.startsWith("vodclock-")
        val clock = TestTimeline(name.replace("vodclock-","film-"))
        host.durationProbe(clock) { c, main ->
            val start = now()
            val minutes = if (crossFilm) 18 else if (clock.live) 62 else 162
            val duration = if (clock.short) 58_000L else minutes*60_000L
            val required = if (clock.short) 30000L else if (crossFilm) 960000L else if (clock.live) 3600000L else 9600000L
            val player = checkNotNull(c._exoPlayer)
            val generation = c.playbackHttpConsent.generation
            val visit = c.usageVisit
            var frames = 0
            var audio = 0
            var lastFrames = 0
            var lastAudio = 0
            var dropCounters: androidx.media3.exoplayer.DecoderCounters? = null
            var previousDropped = 0
            var drops = 0L
            var stall = 0L
            var playing = 0L
            var playedAdvance = 0L
            var lastPosition = -1L
            var last = start
            var commands = 0
            val commandTimes = listOf(3000L,duration/2,duration-9000L)
            val paired = crossFilm || name.startsWith("clock-")
            val listener = object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    log("clockError=${now()-start} code=${error.errorCode} position=${player.currentPosition}")
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    log("clockState=${now()-start} playing=$isPlaying ready=${player.playWhenReady} state=${player.playbackState} buffer=${player.totalBufferedDuration}")
                }
                override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                    log("clockJump=${now()-start} from=${oldPosition.positionMs} to=${newPosition.positionMs} reason=$reason")
                }
            }
            if (paired) main { player.addListener(listener) }
            var tick = 0
            while (true) {
                val elapsed = now()-start
                val command = commandTimes.getOrNull(commands)?.let { elapsed >= it } == true
                val before = now()
                main {
                    player.videoDecoderCounters?.let { counters ->
                        counters.ensureUpdated()
                        val count = counters.droppedBufferCount
                        drops += if (dropCounters === counters && count >= previousDropped) count-previousDropped else count
                        previousDropped = count
                        dropCounters = counters
                    }
                    check(player === c._exoPlayer && generation == c.playbackHttpConsent.generation && visit === c.usageVisit)
                    check(player.playbackParameters.speed == 1f && player.playerError == null)
                    val format = checkNotNull(player.videoFormat)
                    check(format.width==1920 && format.height==1080)
                    check(player.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO))
                    frames = player.videoDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount } ?: 0
                    audio = player.audioDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount } ?: 0
                    val delta = now()-last
                    last = now()
                    val position = player.currentPosition
                    if (lastPosition >= 0) playedAdvance += (position-lastPosition).coerceIn(0,delta+100)
                    lastPosition = position
                    if (player.isPlaying) playing += delta
                    if (frames == lastFrames || audio == lastAudio) stall += delta else stall = 0L
                    check(stall < 15000)
                    lastFrames = frames
                    lastAudio = audio
                    if (tick++%12==0 || command || elapsed>=duration) {
                        val event = visit?.snapshot(now())?.item
                        val runtime = Runtime.getRuntime()
                        if (paired) {
                            val positionInfo=player.currentManifest as? androidx.media3.exoplayer.hls.HlsManifest
                            val seq=positionInfo?.mediaPlaylist?.mediaSequence ?: -1L
                            log("clockTick=$elapsed seq=$seq point=${seq*3003L+position} system=${System.currentTimeMillis()} monotonic=${System.nanoTime()/1000000L} speed=${player.playbackParameters.speed} audioRate=${player.audioFormat?.sampleRate}")
                        }
                        log("heapAt=$elapsed java=${runtime.totalMemory()-runtime.freeMemory()} native=${android.os.Debug.getNativeHeapAllocatedSize()} gc=${android.os.Debug.getRuntimeStat("art.gc.gc-count")}")
                        log("t=$elapsed mainMs=${now()-before} position=$position video=${format.width}x${format.height} frames=$frames audio=$audio dropped=${player.videoDecoderCounters?.droppedBufferCount} cumulativeDrops=$drops gc=${android.os.Debug.getRuntimeStat("art.gc.gc-count")} liveOffset=${player.currentLiveOffset} buffer=${player.totalBufferedDuration} playing=${player.isPlaying} bytes=${event?.bytes} attempts=${event?.attempts} cpu=${android.os.Process.getElapsedCpuTime()} pssKiB=${android.os.Debug.getPss()}")
                    }
                    if (command) c.onEvent(PlayerEvent.OnPlayPause)
                }
                if (command) {
                    Thread.sleep(550)
                    main {
                        check(!player.playWhenReady)
                        if (!clock.live) c.onEvent(PlayerEvent.OnSeekTo((player.currentPosition-1600).coerceAtLeast(0)))
                        c.onEvent(PlayerEvent.OnPlayPause)
                    }
                    Thread.sleep(2400)
                    main {
                        check(player.playWhenReady)
                        log("command=${++commands} resumed=${player.isPlaying} position=${player.currentPosition}")
                    }
                }
                // At 1x, an emulator's audio clock can lag elapsedRealtime. Keep the
                // same session running until both the clock and the movie qualify.
                if (elapsed >= duration) {
                    if (clock.short || clock.live || lastPosition >= required) break
                    check(elapsed < (if (crossFilm) 1_160_000L else 10_400_000L)) { "Movie below $required ms at $elapsed ms" }
                }
                Thread.sleep(1500)
            }
            check(commands == 3 && frames>0 && audio>0)
            check(playing >= required)
            main {
                check(player.isPlaying)
                if (!clock.live) check(player.currentPosition >= required)
                check(player.isCurrentMediaItemLive == clock.live)
                if (paired) player.removeListener(listener)
                log("passed=$name elapsed=${now()-start} playing=$playing advance=$playedAdvance frames=$frames audio=$audio position=${player.currentPosition} served=${clock.served.get()} commands=$commands")
                c.stopAndRelease()
            }
        }
    }
}

private fun now() = SystemClock.elapsedRealtime()
private fun log(text: String) = Log.i("C21Clock",text)

internal class TestTimeline(
    val trial: String, val route: String = if (trial.startsWith("film")) "movie" else "channel",
    val linked: Boolean = true, val fault: String = "", val advance: Int = 1,
    val staleResponse: Int? = null, val sport: SportServer? = null
) {
    val live = !trial.startsWith("film") && fault != "finite" && sport?.finite != true
    val short = trial.endsWith("-check")
    private val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir,"timeline")
    private val playlist = File(dir,"timeline.m3u8").readText()
    val served = AtomicInteger()
    val fired = AtomicInteger()
    val first404 = java.util.concurrent.atomic.AtomicLong(Long.MAX_VALUE)
    val switches = AtomicInteger()
    private val previousRoute = AtomicInteger(-1)
    private val badRoute = AtomicInteger(-1)
    val start by lazy { now() }

    private var lastPoll = -1L
    private var refreshed = false
    // The original stale fixture switches at 32 s. At the second reopening we saw
    // requests just before and just after that boundary. Replay both observations
    // by request order so runner speed cannot choose the reply for the player.
    @Synchronized private fun boundaryReply(elapsed: Long, published: Int): Int {
        if (published >= 10 && lastPoll >= 0 && elapsed - lastPoll in 0L..700L) refreshed = true
        lastPoll = elapsed
        val first = if (refreshed) checkNotNull(staleResponse) else (published-9).coerceIn(0,1)
        log("edgeAt=$elapsed edgeSequence=$first clustered=$refreshed")
        return first
    }

    fun respond(path: String, request: RecordedRequest): MockResponse? {
        if (sport != null) return sport.respond(path,request)
        val alternate = fault == "alt404" || fault == "both404"
        if (alternate && (path == "/a.m3u8" || path == "/b.m3u8")) {
            return MockResponse().setHeader("Content-Type","application/vnd.apple.mpegurl").setBody(
                "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080\n/r1.m3u8\n" +
                "#EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1920x1080\n/r2.m3u8\n")
        }
        val routeId = when(path) { "/r1.m3u8" -> 1; "/r2.m3u8" -> 2; else -> 0 }
        if (path == "/a.m3u8" || path == "/vod.m3u8" || routeId>0 || (fault.endsWith("404") || trial.startsWith("surface-") || trial.startsWith("display-")) && path=="/b.m3u8") {
            val elapsed = now()-start
            val published = (elapsed / 3003L).toInt()
            val offset = if (elapsed < 59000 || fault=="permanent") 12000L else 59000L
            val phase = elapsed-offset
            val held = (offset/3003L).toInt()
            val first = when {
                phase < 0 -> published
                fault == "permanent" -> held
                staleResponse != null && elapsed in 26000L..35000L -> boundaryReply(elapsed, published)
                fault == "stale" && phase in 14000..20000 -> (published-9).coerceAtLeast(0)
                fault == "late" && phase < 15000 -> published
                fault !in setOf("origin","proxy","stale","restamped","discontinuity") -> published
                phase < 15800 -> held
                phase < 18803 -> held+advance
                else -> published
            }
            if (fault.isNotEmpty()) log("requested=$elapsed published=${if (fault=="origin") first else published} sent=$first fault=$fault")
            val delay = fault=="late" && phase in 0..3000
            if (delay) Thread.sleep(13000)
            val body = if (fault=="finite") {
                playlist.substringBefore("00006.ts").substringBeforeLast("#EXTINF")+"#EXT-X-ENDLIST\n"
            } else if (!live) playlist else buildString {
                append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n")
                append("#EXT-X-MEDIA-SEQUENCE:$first\n")
                for (n in first until first+20) {
                    if (fault=="discontinuity" && n==held+20) append("#EXT-X-DISCONTINUITY\n")
                    val prefix = if (routeId>0) "/r$routeId/" else ""
                    append("#EXTINF:3.003,\n$prefix${n.toString().padStart(5,'0')}.ts\n")
                }
            }
            return MockResponse().setHeader("Content-Type","application/vnd.apple.mpegurl").setBody(body)
        }
        if (!path.matches(Regex("/(?:r[12]/)?[0-9]{5}\\.ts"))) return null
        val clip = path.substringAfterLast('/')
        if (fault.endsWith("404")) {
            val elapsed = now()-start
            val route = if (alternate) path[2].digitToInt() else 0
            val previous = previousRoute.getAndSet(route)
            if (previous >= 0 && route != previous) switches.incrementAndGet()
            val threshold = when(fault) {
                "late404" -> 901000L
                "paced404", "shifted404" -> 25000L
                else -> 12000L
            }
            if (elapsed >= threshold) {
                badRoute.compareAndSet(-1,route)
                val reject = when (fault) {
                    "permanent404","both404" -> true
                    "alt404" -> route==badRoute.get()
                    "cache404" -> elapsed < threshold+25000L
                    else -> first404.get()==Long.MAX_VALUE
                }
                if (reject) {
                    first404.compareAndSet(Long.MAX_VALUE,elapsed)
                    fired.incrementAndGet()
                    log("task=segment status=404 t=$elapsed route=$route clip=$clip alternative=$alternate cache=${fault=="cache404"}")
                    return MockResponse().setResponseCode(404).apply {
                        if (fault=="cache404") setHeader("Cache-Control","max-age=30").setHeader("Age","4")
                        else setHeader("Cache-Control","no-store")
                    }
                }
            }
        }
        val oldImage = fault=="restamped" && (clip=="00023.ts" || clip=="00039.ts")
        val file = File(dir,if (oldImage) "old-$clip" else clip)
        if (!file.isFile) return MockResponse().setResponseCode(404)
        if (fault=="segment" && now()-start>12000 && fired.getAndIncrement()==0) Thread.sleep(12500)
        val bytes = file.readBytes()
        val offset = request.getHeader("Range")?.substringAfter("bytes=")?.substringBefore('-')?.toIntOrNull() ?: 0
        if (offset !in bytes.indices) return MockResponse().setResponseCode(416)
        served.incrementAndGet()
        val result = MockResponse().setHeader("Content-Type","video/mp2t")
        if (offset>0) result.setResponseCode(206).setHeader("Content-Range","bytes $offset-${bytes.lastIndex}/${bytes.size}")
        return result.setBody(Buffer().write(bytes,offset,bytes.size-offset))
    }
}

// Read only the test pattern generated by timeline.sh. Keep frame numbers, never images.
internal class PictureProbe(private val verbose: Boolean = false) {
    private val bitmap = android.graphics.Bitmap.createBitmap(240,135,android.graphics.Bitmap.Config.ARGB_8888)
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var busy = false
    private var last = -1
    private var prior = -1
    private var attempt = -1L
    private var first = false
    private var crossed = false
    private var read = 0
    private var faults = 0
    private var latest = -1L
    private var crossing = -1
    fun sample(c: PlayerRuntimeController, gen: Long, id: Long, time: Long) {
        if (attempt != id) {
            attempt = id
            prior = last
            crossed = false
            first = true
            crossing = -1
        }
        if (busy) return
        val view = c.exoPlayerView?.videoSurfaceView as? android.view.SurfaceView ?: return
        if (!view.holder.surface.isValid) return
        busy = true
        try {
            android.view.PixelCopy.request(view,bitmap,{ status ->
                busy = false
                if (attempt != id || c.playbackHttpConsent.generation != gen || c.attemptDiagnostics.current(gen)?.id != id) return@request
                fun bright(x: Int) = android.graphics.Color.green(bitmap.getPixel(x,98))>160
                if (status != android.view.PixelCopy.SUCCESS || !bright(34) || bright(24)) {
                    faults++
                    return@request
                }
                var frame = 0
                for (i in 0 until 18) if (bright(44+10*i)) frame += 1 shl i
                read++
                if (verbose) log("visual=$frame gen=$gen id=$id t=$time")
                if (first || frame < last) {
                    log("picture=$frame gen=$gen attempt=$id t=$time last=$last lastAt=$latest prior=$prior")
                    first = false
                }
                if (prior>=0 && !crossed && frame>prior) {
                    crossed = true
                    crossing = frame
                    log("pictureBeyond=$frame gen=$gen attempt=$id t=$time prior=$prior")
                }
                last = frame
                latest = time
            },handler)
        } catch (_: IllegalArgumentException) {
            busy = false
            faults++
        }
    }
    fun result() = "pictures=$read faults=$faults lastPicture=$last crossedPicture=$crossing"
}
