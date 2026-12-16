@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import android.os.Debug
import android.os.Process
import android.os.SystemClock.elapsedRealtime as now
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicInteger

/** Synthetic clock advances with elapsedRealtime, including when a segment is blocked. */
internal class C17Live(private val mode: String) {
    val declared = mode.endsWith("Declared")
    private val adaptive = mode.startsWith("adaptive")
    private val origin = now()
    private val pending = AtomicInteger()
    private val hits = AtomicInteger()
    private val media = listOf("a", "v", "low", "high").associateWith { name ->
        InstrumentationRegistry.getInstrumentation().context.assets.open(if (mode=="highRate" && name=="low") "c17-tall.ts" else "c17-$name.ts").use { it.readBytes() }
    }
    @Volatile private var freeze = -1L
    private fun log(text: String) { Log.i("C17Live", "mode=$mode t="+now()+" "+text) }
    fun respond(path: String, request: RecordedRequest): MockResponse? {
        if (path != "/a.m3u8" && !path.startsWith("/bench/")) return null
        val type = if (path == "/a.m3u8") "low" else path.removePrefix("/bench/").substringBefore('/').substringBefore('.')
        val response = MockResponse()
        if (path.endsWith(".m3u8")) {
            val first = 100 + ((freeze.takeIf { it >= 0 } ?: now()) - origin) / 9000
            log("playlist=$type first=$first frozen="+(freeze >= 0))
            val list = when {
                path == "/a.m3u8" && adaptive -> """#EXTM3U
#EXT-X-STREAM-INF:BANDWIDTH=450000,RESOLUTION=320x180
/bench/low.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=1350000,RESOLUTION=640x360
/bench/high.m3u8
"""
                path == "/a.m3u8" && mode == "audio" -> """#EXTM3U
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aux",NAME="test",DEFAULT=YES,AUTOSELECT=YES,URI="/bench/a.m3u8"
#EXT-X-STREAM-INF:BANDWIDTH=450000,RESOLUTION=320x180,AUDIO="aux"
/bench/v.m3u8
"""
                else -> buildString {
                    append("#EXTM3U\n#EXT-X-VERSION:6\n#EXT-X-TARGETDURATION:9\n#EXT-X-START:TIME-OFFSET=-27.0\n")
                    append("#EXT-X-MEDIA-SEQUENCE:$first\n#EXT-X-DISCONTINUITY-SEQUENCE:$first\n")
                    for (n in first until first+5) {
                        if (n > first) append("#EXT-X-DISCONTINUITY\n")
                        append("#EXTINF:9.0,\n/bench/$type/$n.ts\n")
                    }
                }
            }
            return response.setHeader("Content-Type", "application/vnd.apple.mpegurl").setBody(list)
        }
        val bytes = media[type] ?: return response.setResponseCode(404)
        val start = request.getHeader("Range")?.substringAfter("bytes=")?.substringBefore("-")?.toIntOrNull() ?: 0
        if (start !in bytes.indices) return response.setResponseCode(416)
        if (start > 0) response.setResponseCode(206).setHeader("Content-Range", "bytes $start-"+bytes.lastIndex+"/"+bytes.size)
        response.setHeader("Content-Type", "video/mp2t").setBody(Buffer().write(bytes, start, bytes.size-start))
        val fire = (mode != "audio" || type == "a") && pending.getAndUpdate { maxOf(0,it-1) } > 0
        log("received=$type sequence="+path.substringAfterLast('/').substringBefore('.')+" start=$start stimulus=$fire")
        if (fire) {
            hits.incrementAndGet()
            when {
                mode == "body" -> response.setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
                adaptive || mode == "slow" -> response.throttleBody(if (adaptive) 85000 else 33000, 1, SECONDS)
                else -> response.setHeadersDelay(12, SECONDS)
            }
        }
        return response
    }

    fun observe(c: PlayerRuntimeController, ui: (() -> Unit) -> Unit) {
        if (mode == "block") Thread.sleep(20000)
        val start = now()
        val active = mutableSetOf<Long>()
        var total = 0L
        var lost = 0L
        var at = 0L
        var pressure: ByteArray? = null
        val hour = mode == "hour"
        val end = if (mode=="block") 305000 else if (mode=="toggle") 42000 else if (hour) 3670000 else if (adaptive || mode == "slow") 115000 else 82000
        ui {
            val p = checkNotNull(c._exoPlayer)
            val initial = c.usageVisit?.snapshot(now())?.item
            log("initialBytes=${initial?.bytes} eligible=${initial?.measured} partial=${initial?.partial}")
            p.addAnalyticsListener(object : AnalyticsListener {
                override fun onLoadStarted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) {
                    active.add(loadEventInfo.loadTaskId)
                    log("start="+loadEventInfo.loadTaskId+" kind="+mediaLoadData.dataType+" track="+mediaLoadData.trackType+" event="+eventTime.realtimeMs)
                }
                private fun finish(info: LoadEventInfo, reason: String) {
                    active.remove(info.loadTaskId)
                    total += info.bytesLoaded
                    log("$reason="+info.loadTaskId+" bytes="+info.bytesLoaded+" elapsed="+info.loadDurationMs)
                }
                override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) = finish(loadEventInfo, "complete")
                override fun onLoadCanceled(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) = finish(loadEventInfo, "cancel")
                override fun onLoadError(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData, error: java.io.IOException, wasCanceled: Boolean) {
                    if (wasCanceled) active.remove(loadEventInfo.loadTaskId)
                    log("error="+loadEventInfo.loadTaskId+" bytes="+loadEventInfo.bytesLoaded+" canceled=$wasCanceled")
                }
                override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
                    log("estimate=$bitrateEstimate sampleMs=$totalLoadTimeMs sampleBytes=$totalBytesLoaded")
                }
            })
            p.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (!isPlaying && at == 0L) at = now()
                    if (isPlaying && at > 0) { lost += now()-at; at=0 }
                    log("playing=$isPlaying interruptedMs=$lost")
                }
            })
        }
        var phase = 0
        do {
            val ms = now()-start
            val inject = (phase == 0 && ms >= 18000) || (hour && phase == 1 && ms >= 3600000)
            if (freeze >= 0 && now()-freeze >= 24000) freeze = -1
            ui {
                val p = checkNotNull(c._exoPlayer)
                val video = p.videoDecoderCounters?.apply { ensureUpdated() }
                val audio = p.audioDecoderCounters?.apply { ensureUpdated() }
                val tracks = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.sumOf { group ->
                    (0 until group.length).count { group.isTrackSupported(it) }
                }
                val m = (p.currentManifest as? androidx.media3.exoplayer.hls.HlsManifest)?.mediaPlaylist
                log("elapsed=$ms inject=$inject playing="+p.isPlaying+" ahead="+p.totalBufferedDuration+
                    " offset="+p.currentLiveOffset+" windowUs="+m?.durationUs+" first="+m?.mediaSequence+
                    " position="+p.currentPosition+" height="+p.videoFormat?.height+" supported=$tracks"+
                    " loading="+p.isLoading+" active="+active.size+" transferred=$total interruptedMs=$lost"+
                    " allocated="+c._loadControl?.allocator?.totalBytesAllocated+" target="+c.currentBitrateAwareLoadControl?.configuredBudgetBytes+
                    " backMs="+c.effectiveBackBufferDurationMs+" rendered="+video?.renderedOutputBufferCount+
                    " dropped="+video?.droppedBufferCount+" audio="+audio?.renderedOutputBufferCount)
            }
            log("elapsed=$ms cpuMs="+Process.getElapsedCpuTime()+" pssKiB="+Debug.getPss()+" pressure="+pressure?.size)
            if (inject) {
                phase++
                when (mode) {
                    "memory" -> pressure = ByteArray(8*1024*1024) { 1 }
                    "healthy", "hour", "block", "highRate" -> Unit
                    "toggle" -> {
                        val v = checkNotNull(c.usageVisit)
                        fun toggle(enabled: Boolean) {
                            val deadline = now()+5000
                            c.usageMeter.setEnabled(enabled)
                            while (c.usageMeter.enabled.value!=enabled && now()<deadline) Thread.sleep(10)
                            check(c.usageMeter.enabled.value==enabled)
                        }
                        toggle(false)
                        val previous = v.snapshot(now()).item.bytes
                        Thread.sleep(11000)
                        check(v.snapshot(now()).item.bytes == previous && previous>0)
                        toggle(true)
                    }
                    "freeze" -> freeze = now()
                    else -> pending.set(if (mode.startsWith("adaptiveLong") || mode == "slow") 3 else 1)
                }
            }
            Thread.sleep(if (hour && ms in 90000..3580000) 30000 else 2000)
        } while (now()-start < end)
        ui {
            val measured = c.usageVisit?.snapshot(now())?.item
            log("meter=${c.usageMeter.enabled.value} bytes=${measured?.bytes} attempts=${measured?.attempts} writes=${c.usageMeter.version.value} disk="+
                java.io.File(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.noBackupFilesDir,"playback_usage.db").length())
            val dir = InstrumentationRegistry.getInstrumentation().targetContext.noBackupFilesDir
            val size = dir.listFiles()?.filter { it.name.startsWith("playback_usage.db") }?.sumOf { it.length() }
            log("allDbBytes=$size activeMs=${measured?.played} partial=${measured?.partial}")
            // C20-only metrics
            log("transactions=${c.usageMeter.transactions} queueMs=${c.usageMeter.maxDelay} observedMs=${measured?.observedMs}")
            if (mode=="toggle") check(measured?.partial==true)
            if (mode=="block") check(lost==0L)
            if (hour && c.usageMeter.enabled.value) check((measured?.bytes ?: 0L) > 0)
        }
        log("end elapsed="+(now()-start)+" hits="+hits.get()+" interruptedMs=$lost")
        check(phase == if (hour) 2 else 1)
        if (mode !in listOf("freeze","healthy","memory","hour","block","toggle","highRate")) check(hits.get() >= phase)
        ui { check(c._exoPlayer?.isPlaying == true) }
    }
}

class C17HourTest {
    private val host = ProductionPlaybackRecoveryTest()
    @get:Rule val compose = host.compose
    @Test(timeout = 4000000) fun warmedThenHour() = host.bench("hour")
}

class C17StressTest {
    private val host = ProductionPlaybackRecoveryTest()
    @get:Rule val compose = host.compose
    @Test fun higherBitrate() = host.bench("highRate")
    @Test fun healthy() = host.bench("healthy")
    @Test fun pressure() = host.bench("memory")
    @Test fun frozenList() = host.bench("freeze")
    @Test fun headerDelay() = host.bench("headers")
    @Test fun interruptBody() = host.bench("body")
    @Test fun slowBody() = host.bench("slow")
    @Test fun separateAudio() = host.bench("audio")
    @Test fun sustainedDeclared() = host.bench("adaptiveLongDeclared")
    @Test fun sustainedInferred() = host.bench("adaptiveLong")
    @Test fun transientDeclared() = host.bench("adaptiveBriefDeclared")
    @Test fun transientInferred() = host.bench("adaptiveBrief")
}

class C20PairedTest {
    private val host = ProductionPlaybackRecoveryTest()
    @get:Rule val compose = host.compose
    @Test(timeout=420000) fun healthyBlock() = host.bench("block")
    @Test(timeout=125000) fun toggleWhilePlaying() = host.bench("toggle")
}
