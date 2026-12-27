@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import android.os.SystemClock.elapsedRealtime as now
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.Timeline
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import com.nuvio.tv.core.util.findCause
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer

private fun record(line: String) { Log.i("C21Clock",line) }

/** The same encoded TS packets in 3.003 and 15.015 second groups. The source clock
 * is known to this server only. The player gets no artificial live position. */
internal class SportServer(val case: String, val direct: Boolean, val retryAfter: Boolean = false, val fourth: Boolean = false) {
    private val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir,"timeline")
    val study=C27Study(case)
    private val shift = if (study.extended) -10 else if (case.contains("skew")) 10 else 0
    val start = now()
    val age get() = now()-start
    val changes = AtomicInteger()
    val failures = AtomicInteger()
    private val pendingMisses = AtomicInteger()

    // The mock dispatcher can still be sleeping after a request was cancelled by
    // ExoPlayer. Let it finish *after* measurement, before MockWebServer.close().
    fun awaitServerIdle() {
        val until = now() + 12_000L
        while (pendingMisses.get() > 0 && now() < until) Thread.sleep(50)
        check(pendingMisses.get() == 0) { "Delayed mock response did not finish" }
    }

    val requests = AtomicInteger()
    val timeouts = AtomicInteger()
    val attempts = AtomicInteger()
    val delayedBodies = AtomicInteger()
    val delayedLists = AtomicInteger()
    val windowControl = case.startsWith("window-")
    private fun publishedA(t: Long): Int {
        // Keep serving valid 200 playlists while the simulated publisher pauses.
        val at = if (case == "window-list") t - (t - 12000).coerceIn(0L, 10500L) else t
        return 50 + (at / 3003).toInt()
    }
    @Volatile var reserve = -1L
    @Volatile var active = false
    @Volatile var armedAt = -1L
    @Volatile var firstError = -1L
    @Volatile var latest = -1
    val finite=case=="movie" || case=="series"
    val variant=C28Study(case)
    // Keep the historical "joint-healthy" (contains "alt") master as a control.
    private val alt=case.contains("alt") || variant.alternate
    private var nextFault = -1
    private val rejected=mutableMapOf<Int,Int>()
    private var previousRoute=-1
    private var issueAt = -1L
    // Keep the same URL unavailable through the retry. Only a later playlist
    // publication makes its original, unmodified bytes available.
    private val late = case == "late" || case == "ab-delayed-late"
    private var unavailableUntil = -1
    @Volatile private var vodMisses = 0
    private val failMedia = study.hole || late || case in setOf("single","persistent","timeout-single","alt","alt-both","joined")
    fun origin(b: Boolean): Int = if (b && (case=="ab-shared" || case=="ab-prior")) origin(false)-8 else if (b) 20-shift+(age/15015).toInt()*5 else publishedA(age)
    fun eligible(id: Int) = id in latest until latest+50

    @Synchronized private fun sequence(t: Long): Int {
        var next = origin(true)
        if (armedAt>=0 && failMedia && failures.get()<(if(study.hole) 1 else 2) && latest>=0 && next>latest && nextFault<0) {
            val target = if(firstError<0) armedAt+30000 else firstError+67000
            // Release an announced segment while previously delivered media still drains.
            // Record, rather than presume, the resulting reserve and actual error interval.
            if (t>=target-26000) {
                if (reserve>23900 && t<target+3500) next=latest
                else {
                    nextFault=next+45
                    issueAt=t
                    record("sportArm=$t target=$target clip=$nextFault ahead=$reserve")
                }
            }
        }
        if (nextFault>=0 && t-issueAt>23000) nextFault=-1
        if (next!=latest) record("sportList=$t prior=$latest first=$next last=${next+45} reserve=$reserve")
        latest=next
        return next
    }

    @Synchronized private fun reject(clip: Int, route: Int): Boolean {
        if (finite && armedAt>=0 && failures.get()==0 && reserve>8000 && age>armedAt+2000) {
            failures.incrementAndGet()
            if (retryAfter) { rejected[clip] = route; vodMisses++ }
            return true
        }
        if (retryAfter && rejected[clip] == route && vodMisses in 1..(if (fourth) 2 else 1)) {
            vodMisses++
            return true
        }
        if (previousRoute>=0 && previousRoute!=route) changes.incrementAndGet()
        previousRoute=route
        // In the original joined scenario the last advertised clip can expire
        // as a test target before the delayed viewer requests it. Keep that
        // fixture intact. The crossed probe faults a real GET, not a timer.
        if (case.startsWith("joint-") && case!="joint-healthy" && armedAt>=0 && failures.get()<2) {
            val since=if (firstError<0) armedAt else firstError
            val delay=if(firstError<0) 30000L else 67000L
            if(age>=since+delay && eligible(clip)) {
                failures.incrementAndGet()
                return true
            }
        }
        if (study.hole) {
            val armed = clip == nextFault
            if (armed) {
                nextFault = -1
                failures.incrementAndGet()
            }
            if (armed) variant.remember(clip,route,latest)
            if (variant.canServe(clip,route,latest)) return false
            return study.miss(clip,armed,age)
        }
        if(clip==nextFault && failures.get()<2) {
            nextFault=-1
            failures.incrementAndGet()
            rejected[clip]=route
            if (late) unavailableUntil = latest
            return true
        }
        if (late) return rejected.containsKey(clip) && latest == unavailableUntil
        return when(case) {
            "persistent","alt-both" -> rejected.containsKey(clip)
            "alt" -> rejected[clip]==route
            else -> false
        }
    }

    fun respond(path: String, request: RecordedRequest): MockResponse? {
        val t=age
        val playlist=path in setOf("/a.m3u8","/b.m3u8","/v1.m3u8","/v2.m3u8")
        if (playlist) {
            val b=path!="/a.m3u8"
            val response=MockResponse().setHeader("Cache-Control","no-store").setHeader("Content-Type","application/vnd.apple.mpegurl")
            if (finite) return response.setBody(buildString {
                append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:15\n#EXT-X-PLAYLIST-TYPE:VOD\n")
                repeat(22) { append("#EXTINF:15.015,\n/s/5/0/${5*it}.ts\n") }
                append("#EXT-X-ENDLIST\n")
            })
            if (alt && path=="/b.m3u8") {
                // The numbered synthetic segments start at independent GOPs.
                // Only the test publisher may advertise this property.
                val independent=if (variant.independent) "#EXT-X-INDEPENDENT-SEGMENTS\n" else ""
                return response.setBody("#EXTM3U\n${independent}#EXT-X-STREAM-INF:BANDWIDTH=2900000,RESOLUTION=1920x1080\n/v1.m3u8\n"+
                    "#EXT-X-STREAM-INF:BANDWIDTH=1900000,RESOLUTION=1920x1080\n/v2.m3u8\n")
            }
            val route=when(path){ "/v1.m3u8"->1; "/v2.m3u8"->2; else->0 }
            if (case.startsWith("timeout") && b && armedAt>=0 && t>armedAt+3000 &&
                timeouts.compareAndSet(0,1)) {
                record("sportTimeout=$t resource=manifest reserve=$reserve")
                response.setHeadersDelay(17500,TimeUnit.MILLISECONDS)
            }
            if (b && (case=="ab-shared" || case=="ab-prior")) {
                // Same published media, different window. B is two clips further ahead.
                val first=origin(true)
                return response.setBody(buildString {
                    append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:$first\n")
                    // The two feeds share exact segments through clip 68. Then their URLs
                    // diverge. A conservative start directive leaves a large replay on B.
                    if (case=="ab-prior") append("#EXT-X-START:TIME-OFFSET=-57.057\n")
                    repeat(30) {
                        val branch = if (case=="ab-prior" && first+it>=69) 1 else 0
                        append("#EXTINF:3.003,\n/s/1/$branch/${first+it}.ts\n")
                    }
                })
            }
            // A frozen 200 response for > 3.5 target durations triggers the
            // playlist-stuck path on both builds. Here the publisher still
            // pauses for 10.5 s, but the outstanding refresh waits for the
            // next real media sequence. No artificial seek or player retry.
            if (!b && case=="window-list" && t in 15500L until 22512L && delayedLists.compareAndSet(0,1)) {
                while (age<22512L) Thread.sleep(25)
                record("sportHeldRefresh=$t released=$age")
            }
            val suggestion = !b || variant.publish(this, study.switchContentMs)
            val first=if(b) sequence(age) else origin(false)
            val step=if(b) 5 else 1
            val count=if(b) 10 else 20
            if (windowControl) record("sportPublished=$age first=$first count=$count")
            val length=if(b) "15.015" else "3.003"
            return response.setBody(buildString {
                append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${step*3}\n#EXT-X-MEDIA-SEQUENCE:${first/step}\n")
                if (case.startsWith("ba-")) {
                    // Same TS in both feeds. A starts by loading the block B was
                    // showing. The negative control advertises an incorrect clock.
                    val skew = if (case == "ba-clock" && !b) 3003L else 0L
                    val stamp = java.time.Instant.ofEpochMilli(1767225600000L + first*3003L + skew)
                    append("#EXT-X-PROGRAM-DATE-TIME:$stamp\n")
                    if (!b) append("#EXT-X-START:TIME-OFFSET=${(55-first)*3.003}\n")
                }
                if (b && suggestion) append(study.start(first,age))
                repeat(count) {
                    val clip=first+step*it
                    if (b && study.gap(clip,t)) append("#EXT-X-GAP\n")
                    val pathId=variant.route(clip,first,route,study.countForSignal,age)
                    append("#EXTINF:$length,\n/s/$step/$pathId/$clip.ts\n")
                }
            })
        }
        if(!path.startsWith("/s/")) return null
        val parts=path.split('/')
        val step=parts[2].toInt()
        val route=parts[3].toInt()
        val clip=parts[4].substringBefore('.').toInt()
        requests.incrementAndGet()
        val oldest=if(step==5) latest else origin(false)
        val offset=(oldest+(if(step==5)50 else 20)-clip)*3003L
        val failed=step==5 && reject(clip,route)
        record("sportGet=$t clip=$clip step=$step route=$route ageMs=$offset first=$oldest reserve=$reserve fail=$failed")
        if(failed) {
            val wait=if(variant.fastFailure) 355L else if(variant.lateWindow) {
                // First miss 9.0 s after admission, then direct 404s. Only request 2
                // carries Retry-After, leaving the next publication AFTER request 3.
                if (study.countForSignal==1) 9000L else 355L
            } else if(case.startsWith("joint-") || finite || (study.signalled && study.countForSignal>=2)) 355L else (reserve-15000).coerceIn(0,9500)+355
            pendingMisses.incrementAndGet()
            try {
                Thread.sleep(wait)
                if (firstError<0) firstError=age
                if (variant.lateWindow && study.countForSignal==3) variant.thirdError=age
                record("sport404=$age clip=$clip route=$route reserve=$reserve inWindow=${eligible(clip)} wait=$wait")
                return MockResponse().setResponseCode(404).setHeader("Cache-Control","no-store").apply {
                    if (variant.lateWindow && study.countForSignal==2) setHeader("Retry-After","2")
                    if ((retryAfter && vodMisses in 2..3) || (study.signalled && study.countForSignal in 2..3)) {
                        setHeader("Retry-After", "1")
                    }
                }
            } finally {
                pendingMisses.decrementAndGet()
            }
        }
        val bytes=Buffer()
        repeat(step) { part ->
            val file=File(dir,(clip+part).toString().padStart(5,'0')+".ts")
            check(file.isFile)
            bytes.write(file.readBytes())
        }
        val pos=request.getHeader("Range")?.substringAfter("bytes=")?.substringBefore('-')?.toLongOrNull() ?: 0
        val n=bytes.size
        if (pos !in 0 until n) return MockResponse().setResponseCode(416)
        bytes.skip(pos)
        return MockResponse().setHeader("Content-Type","video/mp2t").setHeader("Cache-Control","no-store").apply {
            if (case=="window-body" && t>=12000 && delayedBodies.compareAndSet(0,1)) {
                record("sportBodyDelay=$t clip=$clip ms=10500")
                setBodyDelay(10500,TimeUnit.MILLISECONDS)
            }
            if (case=="ab-slow" && step==5) throttleBody(510000,550,TimeUnit.MILLISECONDS)
            if (study.paced && step==5 && clip==55) throttleBody(510000,study.paceMs,TimeUnit.MILLISECONDS)
            if (pos>0) setResponseCode(206).setHeader("Content-Range","bytes $pos-${n-1}/$n")
        }.setBody(bytes)
    }
}

private class OneRetry(
    val server: SportServer, val parent: LoadErrorHandlingPolicy, val enabled: Boolean
) : LoadErrorHandlingPolicy by parent {
    private val seen=mutableSetOf<Int>()
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val normal=parent.getRetryDelayMsFor(loadErrorInfo)
        val status=loadErrorInfo.exception.findCause<HttpDataSource.InvalidResponseCodeException>()?.responseCode
        val clip=loadErrorInfo.loadEventInfo.dataSpec.uri.lastPathSegment?.substringBefore('.')?.toIntOrNull()
        val retry=enabled && normal==C.TIME_UNSET && status==404 && clip!=null &&
            loadErrorInfo.mediaLoadData.dataType==C.DATA_TYPE_MEDIA && loadErrorInfo.errorCount==1 &&
            server.active && server.reserve>8000 && server.eligible(clip) && seen.add(clip)
        record("sportRetry=${server.age} status=$status normal=$normal allow=$retry clip=$clip active=${server.active} reserve=${server.reserve}")
        if(retry) server.attempts.incrementAndGet()
        return if(retry) 750L else normal
    }
}

private class SportEvents(private val server: SportServer) : AnalyticsListener {
    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
        initializedTimestampMs: Long, initializationDurationMs: Long) {
        record("sportDecoder=${server.age} kind=video initMs=$initializationDurationMs")
    }
    override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
        initializedTimestampMs: Long, initializationDurationMs: Long) {
        record("sportDecoder=${server.age} kind=audio initMs=$initializationDurationMs")
    }
    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
        record("sportFrame=${server.age} callbackMs=${now()} renderMs=$renderTimeMs pos=${eventTime.eventPlaybackPositionMs}")
    }
    override fun onIsPlayingChanged(eventTime: AnalyticsListener.EventTime, isPlaying: Boolean) {
        record("sportPlaying=${server.age} active=$isPlaying callbackMs=${now()}")
    }
    override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
        record("sportClock=${server.age} callbackMs=${now()}")
    }
    var underruns=0
    override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int,
        bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
        underruns++
        record("sportUnderrun=${server.age} duration=$elapsedSinceLastFeedMs")
    }

    // Observe only actual applications. Manifest responses and server publications
    // are independent clocks, especially after a fatal error in STATE_IDLE.
    override fun onTimelineChanged(eventTime: AnalyticsListener.EventTime, reason: Int) {
        val timeline=eventTime.timeline
        if (eventTime.windowIndex !in 0 until timeline.windowCount) return
        val window=timeline.getWindow(eventTime.windowIndex,Timeline.Window())
        val list=(window.manifest as? HlsManifest)?.mediaPlaylist ?: return
        val step=if (list.segments.size==10) 5 else 1
        val point=window.defaultPositionMs
        val clip=list.segments.lastOrNull { it.relativeStartTimeUs/1000<=point }
            ?.takeUnless { it.hasGapTag }?.url?.substringAfterLast('/')?.substringBefore('.')?.toIntOrNull()
        record("sportApplied=${server.age} seq=${list.mediaSequence} step=$step default=$point clip=$clip fatal=$fatal")
    }
    var fatal=0
    var lastFatalMs=-1L
    var errors=0
    override fun onLoadError(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData, error: IOException, wasCanceled: Boolean) {
        errors++
        val status=error.findCause<HttpDataSource.InvalidResponseCodeException>()?.responseCode
        record("sportTask=${server.age} type=${mediaLoadData.dataType} status=$status error=${error.javaClass.simpleName} id=${loadEventInfo.loadTaskId} duration=${loadEventInfo.loadDurationMs} reserve=${eventTime.totalBufferedDurationMs} cancelled=$wasCanceled")
    }
    override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData) {
        if(mediaLoadData.dataType==C.DATA_TYPE_MANIFEST)
            record("sportManifest=${server.age} id=${loadEventInfo.loadTaskId} duration=${loadEventInfo.loadDurationMs}")
    }
    override fun onPlayerError(eventTime: AnalyticsListener.EventTime,error: PlaybackException) {
        fatal++
        lastFatalMs=server.age
        record("sportFatal=$lastFatalMs code=${error.errorCode} reserve=${eventTime.totalBufferedDurationMs}")
    }
    override fun onPositionDiscontinuity(eventTime: AnalyticsListener.EventTime, oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo, reason:Int) {
        record("sportSeek=${server.age} from=${oldPosition.positionMs} to=${newPosition.positionMs} reason=$reason")
    }
}

internal class SportStudy(private val host: ProductionPlaybackRecoveryTest, private val trial: String) {
    fun run() {
        val short=trial.endsWith("-check")
        val series=trial.substringBefore('-')
        val cases=C28Study.cases(trial) ?: C27Study.cases(trial) ?: when {
            short -> listOf("direct")
            trial.endsWith("-audit-full") -> listOf("hole-exhausted", "hole-fifth",
                "ab-prior", "ab-prior", "ab-prior", "hole-exhausted", "ba-proof", "ba-clock")
            trial.endsWith("-long-full") -> listOf("window-ok", "window-list", "window-body",
                "joint-healthy", "ba", "aba", "ab-delayed-pause", "ab-slow",
                "hole-third", "hole-exhausted", "hole-gap", "hole-falsegap")
            trial.startsWith("repair-") && "-p" in trial ->
                List(3) { listOf("ab-delayed", "joint-healthy", "ab-shared") }.flatten()
            series=="repair" -> listOf("ab-delayed","ab-shared","ab-delayed-full","ab-delayed-trim",
                "late","ab-delayed-late","late:hold","movie:retryAfter",
                "single","single:pause","persistent","movie","series","joint-healthy",
                "hole-absent","hole-return","hole-fourth","ab-delayed-trim-paced","ab-prior")
            series=="display" -> listOf("joint-healthy","joint-auto","joint-default","joint-aligned","single","persistent")
            series=="joint" -> listOf("joint-healthy","joint-auto","joint-default","joint-aligned")
            series=="swap" -> listOf("direct","ab","ba","aba","ab-skew","aba-skew","ab-delayed",
                "ab-explicit","ab-default","ab-aligned","ab-skew-aligned","ab-delayed-aligned")
            series=="local" -> listOf("single:normal","single:beta8","single:retry",
                "persistent:normal","persistent:beta8","persistent:retry",
                "single:pause","single:switch","single:exit")
            else -> listOf("healthy","single","persistent","timeout","timeout-single","alt","alt-both","joined")
        }
        for ((visit, item) in cases.withIndex()) {
            val case=item.substringBefore(':')
            val method=item.substringAfter(':',"production")
            val exerciseSwap=series=="swap" && !short
            val extended=trial.endsWith("-long-full")
            val checkReturn=(trial.endsWith("-audit-full") || extended) &&
                (case=="hole-exhausted" || case=="hole-fifth")
            val direct=!case.startsWith("window-") && !case.startsWith("ab") && !case.startsWith("joint-") && case!="joined"
            val server=SportServer(case,direct,method=="retryAfter" || method=="fourth",method=="fourth")
            // Retain the shared catalog ID across VOD and the following live switch
            // to exercise an unrelated resume entry in the progress database.
            val timeline=TestTimeline(trial,route=if (server.finite) case else "channel",sport=server)
            record("sportCase=$case policy=$method trial=$trial direct=$direct")
            host.sportProbe(timeline) { c,main,switch ->
                val probe=PictureProbe(true)
                val events=SportEvents(server)
                var observed: ExoPlayer?=null
                var lastAttempt=-1L
                var changes=0
                var first=false
                var firstAudio=false
                var firstBoth=false
                var frames=0
                var audio=0
                var lastPair=-1L
                var gap=0L
                var endState=false
                var timePlaying=0L
                var monitored=0L
                var did=false
                var second=false
                var selected=false
                var clicked=false
                var explicit=false
                var lastPrint=-1000L
                var pausedAt=-1L
                var resumed=false
                var lastSize: String?=null
                var lastSizeAt=-1L
                var lastGeneration=-1L
                var event=-1L
                var lastState=0
                val start=server.age
                if (method!="production" && series!="repair") main {
                    val url=c.currentStreamUrl
                    val client=PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=url,
                        httpAccess=MediaHttpAccess(MediaHttpPermit()))
                    val base=if(method=="beta8") C24Beta8Policy() else PlayerLoadErrorHandlingPolicy(c.mediaSourceFactory.loadFailures)
                    val policy=OneRetry(server,base,method !in setOf("normal","beta8"))
                    val p=checkNotNull(c._exoPlayer)
                    val media=HlsMediaSource.Factory(client).setLoadErrorHandlingPolicy(policy)
                        .createMediaSource(MediaItem.fromUri(url))
                    // Identical test-only entry before arming any fault. No controller
                    // recovery or seek is used to install the comparison policy.
                    p.setMediaSource(media)
                    p.prepare()
                }
                val budget=when {
                    short -> 5500L
                    case.startsWith("ba-") -> 24000L
                    server.windowControl -> 46000L
                    extended && case=="aba" -> 143000L
                    extended && !server.study.hole -> 82000L
                    // The final 15 s backoff can end at the old 87 s sampling boundary.
                    // Allow one more segment and decoder startup on both installations.
                    checkReturn -> 110000L
                    case=="hole-absent" -> 105000L
                    server.study.hole -> 87000L
                    server.study.screen -> 18000L
                    server.study.edge -> 35000L
                    exerciseSwap -> if(case.startsWith("aba")) 34000L else 22000L
                    case=="joint-healthy" || (series=="repair" && case.startsWith("ab-") && !case.endsWith("-late")) -> 26000L
                    series=="repair" && case in setOf("persistent","late","ab-delayed-late") -> 96000L
                    series=="repair" && server.finite -> 87000L
                    series=="repair" -> 150000L
                    series=="joint" || series=="display" -> 179000L
                    case=="healthy" -> 78000L
                    else -> 165000L
                }
                var stop=false
                var switchTime = -1L
                var lastScreen = -1L
                val sampleDisplay = trial.startsWith("repair-") && "-p" in trial && case == "ab-delayed"
                while(!stop && server.age-start < budget) {
                    main {
                        val t=server.age
                        val elapsed=t-start
                        val p=c._exoPlayer
                        if (p==null) {
                            if(c.uiState.value.error!=null) { endState=true; stop=true }
                            return@main
                        }
                        if(p!==observed) {
                            p.addAnalyticsListener(events)
                            observed=p
                            record("sportPlayer=$t")
                        }
                        val generation=c.playbackHttpConsent.generation
                        val id=c.attemptDiagnostics.current(generation)?.id ?: lastAttempt
                        if(lastAttempt!=id || generation!=lastGeneration) {
                            lastGeneration=generation
                            lastSize=null
                            lastSizeAt=-1L
                        }
                        if(lastAttempt!=id) {
                            if(lastAttempt>=0) changes++
                            lastAttempt=id
                            frames=0; audio=0; first=false; firstAudio=false; firstBoth=false
                            record("sportAttempt=$t id=$id generation=$generation")
                        }
                        if (sampleDisplay && switchTime >= 0 && t - switchTime < 4500) {
                            record("sportCover=$t id=$id loading=${c.uiState.value.showLoadingOverlay} playing=${p.isPlaying} state=${p.playbackState}")
                        }
                        probe.sample(c,generation,id,t)
                        val position=p.currentPosition
                        val window=p.currentTimeline
                        val default=if(p.currentMediaItemIndex in 0 until window.windowCount)
                            window.getWindow(p.currentMediaItemIndex,Timeline.Window()).defaultPositionMs else -1L
                        val playlist=(p.currentManifest as? HlsManifest)?.mediaPlaylist
                        if (server.variant.alternate && playlist!=null && lastState!=p.playbackState) {
                            record("sportIndependence=$t advertised=${server.variant.independent} parsed=${playlist.hasIndependentSegments}")
                        }
                        val seq=playlist?.mediaSequence ?: -1L
                        val step=if (playlist?.segments?.size==10) 5 else 1
                        val videoCount=p.videoDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount }
                        val audioCount=p.audioDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount }
                        // An absent counter cannot demonstrate progress or create a new zero baseline.
                        val v=videoCount ?: frames
                        val a=audioCount ?: audio
                        server.reserve=p.totalBufferedDuration
                        server.active=p.playWhenReady && !c.userPausedManually && p.playerError==null
                        if(!first && v>frames) { record("sportVideo=$t id=$id"); first=true }
                        if(!firstAudio && a>audio) { record("sportAudio=$t id=$id"); firstAudio=true }
                        if(v>frames && a>audio && p.isPlaying) {
                            if(!firstBoth) { record("sportBoth=$t id=$id"); firstBoth=true }
                            if(lastPair>=0) {
                                gap=maxOf(gap,t-lastPair)
                                timePlaying+=(t-lastPair).coerceAtMost(250L)
                            }
                            lastPair=t
                        }
                        frames=v; audio=a
                        val interval=if(server.study.screen || server.study.edge) 100L else if(exerciseSwap) 200L else 500L
                        if (server.study.screen) {
                            val ui=c.uiState.value
                            record("layers=$t id=$id state=${p.playbackState} playing=${p.isPlaying} overlay=${ui.showLoadingOverlay} enabled=${ui.loadingOverlayEnabled} pending=${ui.pendingSeekPosition} video=$v audio=$a")
                        }
                        if(t-lastPrint>=interval || lastState!=p.playbackState) {
                            val format=p.videoFormat
                            val output=p.videoSize
                            val net=com.nuvio.tv.core.network.AppDns.defaultNetworkChanges.value
                            val prior=lastSize
                            val priorAge=if (lastSizeAt>=0) t-lastSizeAt else null
                            if (format!=null && format.width>0 && format.height>0) {
                                lastSize="${format.width}x${format.height}"
                                lastSizeAt=t
                            }
                            if(series=="joint" || series=="display") {
                                val view=c.exoPlayerView
                                record("sportBinding=$t id=$id current=${view?.player===p} attached=${view?.isAttachedToWindow} frames=$v audio=$a")
                            }
                            record("sportTick=$t id=$id state=${p.playbackState} playing=${p.isPlaying} seq=$seq step=$step pos=$position default=$default total=${server.reserve} ahead=${p.bufferedPosition-position} frames=$videoCount audio=$audioCount resolution=${format?.width}x${format?.height} speed=${p.playbackParameters.speed} drop=${p.videoDecoderCounters?.droppedBufferCount}" +
                                " generation=$generation network=$net loading=${p.isLoading} renderer=${output.width}x${output.height}" +
                                " prior=$prior priorAge=$priorAge underruns=${events.underruns} visit=$visit")
                            lastPrint=t
                            lastState=p.playbackState
                        }
                        if(server.armedAt<0 && p.isPlaying && elapsed>=1500) server.armedAt=t
                        if(case.contains("delayed") && !selected && elapsed>=1800 && p.isPlaying) {
                            selected=true
                            // Two controlled initial delays, then an unmodified user source switch.
                            val manual=when (case) {
                                "ab-delayed-full" -> (55L-seq)*3003+300
                                "ab-delayed-trim", "ab-delayed-trim-plain", "ab-delayed-trim-paced",
                                "ab-delayed-trim-hint", "ab-delayed-trim-paced-hint", "ab-delayed-trim-paced-timeout" -> (56L-seq)*3003+300
                                "ab-delayed-pause" -> (position-30000).coerceAtLeast(0)
                                else -> 18000L
                            }
                            c.commandSeek(manual, p.seekParameters, SeekOrigin.ABSOLUTE)
                            record("sportManual=$t target=$manual")
                        }
                        if (case=="ab-delayed-pause" && selected && elapsed>3200 && pausedAt<0 && p.isPlaying) {
                            c.onEvent(PlayerEvent.OnSetPaused(true),showPlaybackControls=false)
                            pausedAt=t
                            record("sportPause=$t")
                        }
                        if (pausedAt>=0 && !resumed && t-pausedAt>2200) {
                            c.onEvent(PlayerEvent.OnSetPaused(false),showPlaybackControls=false)
                            resumed=true
                            record("sportResume=$t")
                        }
                        val back=case.startsWith("aba") && did && !second && elapsed>(if (extended) 74000 else 17500)
                        val go=!server.windowControl && (!direct || case.startsWith("ba")) && !did && elapsed>6000 &&
                            (case!="ab-prior" || seq*step*3003L+position>=207800L) &&
                            (case!="ab-delayed-pause" || resumed)
                        if((go || back) && p.isPlaying && seq>=0) {
                            val b=!back && !case.startsWith("ba")
                            val absolute=seq*step*3003L+position
                            val target=absolute-server.origin(b)*3003L
                            val extent=if (b && (case=="ab-shared" || case=="ab-prior")) 90090L else if(b) 150150L else 60060L
                            if (server.study.screen || server.study.edge) server.study.switchContentMs=absolute
                            switchTime=t
                            switch(b)
                            val proposed=c.uiState.value.pendingSeekPosition
                            val applied=when {
                                case.endsWith("-default")->null
                                case.endsWith("-aligned")->target.takeIf { it in 0 until extent }
                                else -> proposed
                            }
                            if(applied!=proposed) c._uiState.value=c.uiState.value.copy(pendingSeekPosition=applied)
                            record("sportSwitch=$t toB=$b old=$position absolute=$absolute newOrigin=${server.origin(b)} target=$target inside=${target in 0 until extent} proposed=$proposed applied=$applied")
                            if(back) second=true else did=true
                        }
                        if(case=="ab-explicit" && did && elapsed>12500 && !explicit && p.isPlaying) {
                            explicit=true
                            p.seekTo(65000)
                            record("sportManual=$t target=65000")
                        }
                        val commandBase=if(server.variant.lateWindow) server.variant.thirdError else server.firstError
                        if(method in setOf("pause","switch","exit","hold") && !clicked && commandBase>=0 &&
                            t-commandBase in (if (server.variant.lateWindow) 300L..1500L else if (method == "hold") 1800L..3600L else 100L..2000L)) {
                            clicked=true; event=t
                            record("sportCommand=$t action=$method")
                            when(method) {
                                "switch" -> switch(false)
                                "pause","hold" -> c.onEvent(PlayerEvent.OnSetPaused(true),showPlaybackControls=false)
                                "exit" -> { c.stopAndRelease(); stop=true }
                            }
                        }
                        if(clicked && t-event>6500) stop=true
                        if(c.uiState.value.error!=null) { endState=true; stop=true }
                        monitored=t
                    }
                    // Disposable synthetic display only. Both builds have identical sampling.
                    if (sampleDisplay && switchTime >= 0 && server.age - switchTime in 600L..4400L &&
                        server.age - lastScreen >= 200L) {
                        lastScreen = server.age
                        server.study.display(server)
                    }
                    if (server.study.screen && (switchTime<0L && server.age-start>4800L ||
                        switchTime>=0 && server.age-switchTime<5500)) {
                        server.study.display(server)
                        Thread.sleep(45)
                    } else Thread.sleep(125L)
                }
                main {
                    val t=server.age
                    c.loadingDiagnosticEvents.filter { it.phase=="hls_choice" || it.phase=="hls_handoff" || it.phase=="hls_segment_404" ||
                        (it.phase=="network_recovery" && it.message=="waiting") }
                        .forEach { record("sportAction=${it.elapsedMs} phase=${it.phase} event=${it.message} detail=${it.detail}") }
                    record("sportResult=$case policy=$method t=$t elapsed=${t-start} last=$lastPair worstGap=$gap bothMs=$timePlaying measured=$monitored errors=${events.errors} fatals=${events.fatal} injections=${server.failures.get()} first404=${server.firstError} manifestsDelayed=${server.timeouts.get()} requests=${server.requests.get()} routes=${server.changes.get()} attemptsChanged=$changes observedRetries=${server.attempts.get()} terminal=$endState did=$did second=$second explicit=$explicit command=$clicked ${probe.result()}")
                    if (method!="exit" || !clicked) c.stopAndRelease()
                }
                Thread.sleep(800)
                server.awaitServerIdle()
                record("sportPost=$case requests=${server.requests.get()} retries=${server.attempts.get()}")
                check(server.requests.get()>0)
                if ((case=="ab-prior" || case.startsWith("ba-")) && !short) {
                    check(did && firstBoth && !endState && lastPair>switchTime && events.fatal==0)
                }
                if ("-p" in trial && series=="repair" && !short) {
                    check(did && firstBoth && !endState && lastPair > switchTime && events.fatal == 0)
                }
                if (server.study.hole) check(server.failures.get()==1)
                if (checkReturn) {
                    check(!endState && firstBoth && events.lastFatalMs >= 0 &&
                        lastPair - events.lastFatalMs >= 5000L && lastPair >= start + budget - 5000L) {
                        "Expected sustained joint progress after the last missing segment error"
                    }
                }
                if (extended && !server.study.hole) {
                    check(firstBoth && !endState && events.fatal==0 && server.failures.get()==0)
                    if (server.windowControl) {
                        check(!did && lastPair>35000)
                        if (case=="window-body") check(server.delayedBodies.get()==1)
                        if (case=="window-list") check(server.delayedLists.get()==1)
                    } else {
                        check(did && lastPair-switchTime>=60000)
                        if (case=="aba") check(second)
                        if (case=="ab-delayed-pause") check(selected && resumed)
                    }
                }
                if (trial in setOf("repair-A-full","repair-C-full") && server.study.hole) {
                    check(!endState && firstBoth && lastPair > server.firstError)
                    if (case=="hole-absent") {
                        check(events.lastFatalMs >= 0 && lastPair > events.lastFatalMs) {
                            "Missing joint progress after the final failure"
                        }
                    }
                }
                if (server.variant.lateWindow) {
                    check(!endState && server.variant.thirdError>0)
                    if (method=="hold") check(clicked) else check(firstBoth && lastPair>server.variant.thirdError)
                }
                if (trial in setOf("repair-D-full","repair-E-full","repair-F-full","repair-N-full","repair-I-full","repair-O-full")) {
                    check(!endState && firstBoth && lastPair > maxOf(server.firstError,switchTime))
                }
                if (server.study.edge || server.study.screen) {
                    check(did && !endState && changes>0 && firstBoth && lastPair>switchTime) {
                        "The target source must demonstrate joint playback after the switch"
                    }
                }
                if (series=="repair" && !short && case in setOf("single","persistent","movie","series","late","ab-delayed-late")) {
                    check(server.failures.get()>=1)
                    if (method=="pause" || method=="hold") check(clicked)
                    if (case=="ab-delayed-late") check(did && selected)
                }
                if ((series=="joint" || series=="display") && case.startsWith("joint-") && !short && case!="joint-healthy") {
                    check(did && server.failures.get()==2)
                }
            }
        }
    }
}
