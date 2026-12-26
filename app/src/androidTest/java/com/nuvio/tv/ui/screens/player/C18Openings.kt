@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import android.graphics.Bitmap
import android.os.Debug
import android.os.Process
import android.os.SystemClock.elapsedRealtime as now
import android.util.Log
import android.view.SurfaceView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.nuvio.tv.NuvioApplication
import com.nuvio.tv.core.di.NetworkModule
import com.nuvio.tv.core.network.*
import com.nuvio.tv.debug.TclPlaybackFixtureActivity
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.ConnectionPool
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Test
import org.junit.runner.Description
import org.junit.runner.notification.RunListener
import org.xbill.DNS.*

/** Fingerprint the installed target, not the instrumentation APK or the build directory. */
class C18Installed : RunListener() {
    override fun testRunStarted(description: Description) {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val trial = InstrumentationRegistry.getArguments().getString("trial")
        if (trial?.startsWith("panel") == true && android.os.Build.VERSION.SDK_INT >= 33) {
            // Compose dialogs have their own Android view and can recreate resource locals.
            c.getSystemService(android.app.LocaleManager::class.java).applicationLocales =
                android.os.LocaleList.forLanguageTags("pt-BR")
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            Log.i("C18Lab","locale=" + c.resources.configuration.locales.toLanguageTags() +
                " fontScale=" + c.resources.configuration.fontScale)
        }
        val meter = (c.applicationContext as NuvioApplication).profileStores.get().usageMeter
        val args = InstrumentationRegistry.getArguments()
        val enabled = requireNotNull(args.getString("meterState")).toBooleanStrict()
        val prefs = c.getSharedPreferences("playback_meter",0)
        val deadline = android.os.SystemClock.elapsedRealtime()+8000
        meter.fixtureHost = { it == "localhost" || it == "127.0.0.1" || remoteMedia(it) }
        meter.setEnabled(enabled)
        while ((!prefs.contains("enabled") || prefs.getBoolean("enabled",!enabled)!=enabled ||
                meter.enabled.value!=enabled) && android.os.SystemClock.elapsedRealtime()<deadline) Thread.sleep(10)
        check(!meter.unavailable.value && meter.enabled.value == enabled)
        check(prefs.getBoolean("enabled",!enabled) == enabled)
        Log.i("C18Lab","trial=$trial enabled=${meter.enabled.value} persisted=${prefs.getBoolean("enabled",!enabled)} at=${System.currentTimeMillis()}")
        fun digest(path: String): String {
            val hash = MessageDigest.getInstance("SHA-256")
            File(path).inputStream().use { input ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    hash.update(buf,0,n)
                }
            }
            return hash.digest().joinToString("") { "%02x".format(it) }
        }
        val sha = digest(c.applicationInfo.sourceDir)
        val testSha = digest(InstrumentationRegistry.getInstrumentation().context.applicationInfo.sourceDir)
        val info = c.packageManager.getPackageInfo(c.packageName,0)
        val code = info.longVersionCode
        val abi = android.os.Build.SUPPORTED_ABIS.first()
        check(c.packageName=="com.nuviodebug.com" && abi=="x86_64" && android.os.Build.VERSION.SDK_INT==36)
        check(code in 1106L..1123L)
        Log.i("C18Lab","trial=$trial sha256=$sha code=$code testSha=$testSha package=${c.packageName} name=${info.versionName} abi=$abi sdk=${android.os.Build.VERSION.SDK_INT}")
    }
}

class C18Openings {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as NuvioApplication
    private val segment by lazy { inst.context.assets.open("c17-low.ts").use { it.readBytes() } }
    private val png by lazy {
        ByteArrayOutputStream().apply {
            Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,this)
        }.toByteArray()
    }

    @Test fun pairedColdWarmAndGrid() {
        ActivityScenario.launch(TclPlaybackFixtureActivity::class.java).use { activity ->
            lateinit var surface: SurfaceView
            activity.onActivity { surface=SurfaceView(it); it.setContentView(surface) }
            val limit=now()+5000
            while (!surface.holder.surface.isValid && now()<limit) Thread.sleep(10)
            check(surface.holder.surface.isValid)
            check(segment.isNotEmpty() && png.isNotEmpty())
            val trial = InstrumentationRegistry.getArguments().getString("trial").orEmpty()
            if (trial.startsWith("dns-")) {
                repeat(3) { sample(trial,surface,it) }
                return@use
            }
            repeat(10) {
                val cases = listOf("cold","warm","reuse","cold302","reuse302")
                for (condition in if (it%2==0) cases else cases.reversed())
                    sample(condition,surface,it)
            }
            repeat(2) { sample("shared",surface,it); sample("distinct",surface,it) }
        }
    }

    private fun sample(condition:String, surface:SurfaceView, index:Int) {
        val redirect=condition.endsWith("302")
        val preconnect=condition.startsWith("reuse")
        val firstSequence=AtomicInteger(-1)
        val redirects=AtomicInteger()
        val grid=condition=="shared" || condition=="distinct"
        val comparison = condition.startsWith("dns-")
        val custom = condition.contains("-custom-")
        val system = condition.startsWith("dns-system-")
        val target = if (!comparison) InetAddress.getByName("127.0.0.1") else {
            val network = app.getSystemService(android.net.ConnectivityManager::class.java)
            checkNotNull(network.getLinkProperties(network.activeNetwork)).linkAddresses.map { it.address }
                .filterIsInstance<java.net.Inet4Address>().first { !it.isLoopbackAddress }
        }
        val a=AtomicInteger()
        val aaaa=AtomicInteger()
        val media=AtomicInteger()
        val reused=AtomicInteger()
        val playlists=AtomicInteger()
        val segments=AtomicInteger()
        val observed=ConcurrentHashMap.newKeySet<String>()
        val covers=AtomicInteger()
        val catalogs=AtomicInteger()
        val dns=CloudflareDns({_,wire,_,_ ->
            val question=Message(wire)
            val q=question.question
            val v4=q.type==Type.A
            (if(v4) a else aaaa).incrementAndGet()
            Thread.sleep(if(grid) 100 else 40)
            Message(question.header.id).apply {
                header.setFlag(Flags.QR.toInt())
                addRecord(q,Section.QUESTION)
                if(v4) addRecord(ARecord(q.name,DClass.IN,60,target),Section.ANSWER)
                else addRecord(SOARecord(q.name,DClass.IN,60,q.name,q.name,1,1,1,1,60),Section.AUTHORITY)
            }.toWire()
        })
        val systemQueries = AtomicInteger()
        val systemStub = object : okhttp3.Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                check(hostname == "video.example")
                systemQueries.incrementAndGet()
                Thread.sleep(40)
                return listOf(target)
            }
        }
        val session=AppDns.Session(!system,systemDns=systemStub,createResolver={dns})
        val expectedDns=if(system) AttemptDns.SYSTEM else AttemptDns.CLOUDFLARE
        // Process-local injection only in this isolated test. No setting is written.
        val field=AppDns::class.java.getDeclaredField("session").apply { isAccessible=true }
        val previous=field.get(null)
        val pool=ConnectionPool()
        val executor=Executors.newFixedThreadPool(12)
        var player: ExoPlayer?=null
        var loader: coil3.ImageLoader?=null
        try {
            field.set(null,session)
            MockWebServer().use { server ->
                server.start(target,0)
                server.dispatcher=object:okhttp3.mockwebserver.Dispatcher() {
                    override fun dispatch(request:RecordedRequest):MockResponse {
                        val path=request.path.orEmpty()
                        val reply=MockResponse().setHeader("Cache-Control","no-store")
                        if(path.startsWith("/cover")) {
                            covers.incrementAndGet()
                            return reply.setHeader("Content-Type","image/png").setBody(Buffer().write(png))
                        }
                        if(path.startsWith("/catalog")) {
                            catalogs.incrementAndGet()
                            return reply.setHeader("Content-Type","application/json").setBody("{\"metas\":[]}")
                        }
                        if (path=="/prime") return reply.setBody("prime")
                        firstSequence.compareAndSet(-1,request.sequenceNumber)
                        if (path=="/move.m3u8") {
                            redirects.incrementAndGet()
                            return reply.setResponseCode(302).setHeader("Location","/live.m3u8")
                        }
                        media.incrementAndGet()
                        if(request.sequenceNumber>0) reused.incrementAndGet()
                        if (path=="/live.m3u8") {
                            playlists.incrementAndGet()
                            return reply.setHeader("Content-Type","application/vnd.apple.mpegurl")
                            .setBody("#EXTM3U\n#EXT-X-TARGETDURATION:9\n#EXT-X-MEDIA-SEQUENCE:1\n"+
                                (1..3).joinToString("#EXT-X-DISCONTINUITY\n") { "#EXTINF:9,\n/$it.ts\n" })
                        }
                        if (path !in listOf("/1.ts","/2.ts","/3.ts")) return reply.setResponseCode(404)
                        segments.incrementAndGet()
                        observed.add(path)
                        return reply.setHeader("Content-Type","video/mp2t").setBody(Buffer().write(segment))
                    }
                }
                fun url(host:String,path:String)=server.url(path).newBuilder().host(host).build()
                val entry=url("video.example",if (redirect) "/move.m3u8" else "/live.m3u8").toString()
                if(condition=="warm") {
                    session.dns.lookup("video.example")
                    check(a.getAndSet(0)==1 && aaaa.getAndSet(0)==1)
                }
                val base=AppDns.configure(PlayerPlaybackNetworking.playbackHttpClient.newBuilder())
                    .connectionPool(pool).build()
                if (preconnect) {
                    // The player installs its own shared connection pool after it clones base.
                    val warm = PlayerPlaybackNetworking.createHttpClient(sourceUrl=entry, baseClient=base,
                        httpAccess=MediaHttpAccess(MediaHttpPermit()))
                    warm.newCall(Request.Builder().url(url("video.example","/prime")).build()).execute().use {
                        check(it.body.string()=="prime")
                    }
                    check(a.getAndSet(0)==1 && aaaa.getAndSet(0)==1)
                }
                if (comparison) {
                    check(AppDns.isSessionResolver(base.dns) && AppDns.activeCloudflare == !system)
                    val routes=base.proxy?.let { listOf(it) } ?: base.proxySelector.select(java.net.URI(entry))
                    check(routes.all { it.type()==java.net.Proxy.Type.DIRECT })
                    Log.i("C18Lab","grid=$condition index=$index pid=${Process.myPid()} resolver=$expectedDns proxy=${base.proxy} route=direct cache=cold loopback=${target.isLoopbackAddress} custom=$custom")
                }
                val record=recentPlaybackAttempts.open(8031,AttemptEngine.MEDIA3,expectedDns)
                val meter = app.profileStores.get().usageMeter
                val visit = if (meter.enabled.value) meter.begin("fixture", "HLS") else null
                visit?.attempt(null,true)
                val factory=PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=entry,baseClient=base,
                    httpAccess=MediaHttpAccess(MediaHttpPermit(),connectionTrace={record},usage=visit?.let { PlaybackUsageListener(it) }))
                val source=HlsMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(entry))
                val addon=if(grid) NetworkModule.provideAddonValidatedOkHttpClient(app,
                    NetworkModule.provideOkHttpClient(app)).newBuilder().cache(null).build() else null
                if (grid) loader=app.newImageLoader(app)
                val gridStart=now()
                val jobs=if(!grid) emptyList() else List(12) { i ->
                    executor.submit(Callable {
                        val host=if(condition=="shared") "tile.example" else "tile$i.example"
                        if(i<8) {
                            val req=ImageRequest.Builder(app).data(url(host,"/cover$i.png").toString())
                                .size(32,32).build()
                            check(runBlocking { loader!!.execute(req) } is SuccessResult)
                        } else {
                            addon!!.newCall(Request.Builder().url(url(host,"/catalog$i")).build())
                                .execute().use { check(it.isSuccessful); it.body.string() }
                        }
                        now()-gridStart
                    })
                }
                var ready=-1L
                var frame=-1L
                val audioClock = OpeningAudioClock()
                var playing=-1L
                var stopped=-1L
                var stalls=0
                var lost=0L
                val opened=CountDownLatch(2)
                val cpu=Process.getElapsedCpuTime()
                val start=now()
                inst.runOnMainSync {
                    val builder=ExoPlayer.Builder(app)
                    if (comparison) {
                        val b = com.nuvio.tv.data.local.BufferSettings()
                        val budget = com.nuvio.tv.ui.screens.settings.MemoryBudget.budgetMb * 1024L * 1024L
                        builder.setLoadControl(if (custom) com.nuvio.tv.core.player.BitrateAwareLoadControl(
                            b.minBufferMs,b.maxBufferMs,b.bufferForPlaybackMs,b.bufferForPlaybackAfterRebufferMs,
                            true,b.backBufferDurationMs,true,budget
                        ) else androidx.media3.exoplayer.DefaultLoadControl.Builder().setBackBuffer(1500,true).build())
                    }
                    val p=builder.build()
                    player=p
                    audioClock.start = start
                    p.addAnalyticsListener(audioClock)
                    p.setVideoSurfaceView(surface)
                    p.addListener(object:Player.Listener {
                        override fun onRenderedFirstFrame() {
                            if(frame<0) { frame=now()-start; opened.countDown() }
                        }
                        override fun onPlaybackStateChanged(state:Int) {
                            if(state==Player.STATE_READY && ready<0) ready=now()-start
                            if(state==Player.STATE_BUFFERING && playing>=0) stalls++
                        }
                        override fun onIsPlayingChanged(isPlaying:Boolean) {
                            if(isPlaying && playing<0) { playing=now()-start; opened.countDown() }
                            if(playing<0) return
                            if(isPlaying && stopped>=0) { lost+=now()-stopped; stopped=-1 }
                            if(!isPlaying && stopped<0) stopped=now()
                        }
                    })
                    p.setMediaSource(source)
                    p.prepare()
                    p.play()
                }
                var active=0
                var waiting=0
                var shared=0
                do {
                    val load=dns.load()
                    active=maxOf(active,load.active)
                    waiting=maxOf(waiting,load.waiting)
                    shared=maxOf(shared,load.callers-load.active-load.waiting)
                } while (!opened.await(5,TimeUnit.MILLISECONDS) && now()-start<10000)
                check(opened.count==0L)
                Thread.sleep(1000)
                val times=jobs.map { it.get(10,TimeUnit.SECONDS) }
                val snap=record.snapshot(now())
                fun at(kind:AttemptEvent)=snap.events.first { it.kind==kind }.atMs
                check(firstSequence.get()>=0 && (firstSequence.get()>0)==preconnect) {
                    "Media connection mismatch for $condition first=$firstSequence"
                }
                check((redirects.get()>0)==redirect)
                val duration=if (preconnect) -1L else at(AttemptEvent.DNS_END)-at(AttemptEvent.DNS_START)
                var typed = -1L
                // Compare the same one-origin call on C17 and C18. Only C18 has typed evidence.
                if (!preconnect) snap.javaClass.methods.firstOrNull { it.name=="getDnsSummary" }?.let { method ->
                    val summary=checkNotNull(method.invoke(snap))
                    typed = summary.javaClass.getMethod("getDurationMs").invoke(summary) as Long
                    check(summary.javaClass.getMethod("getObserved").invoke(summary)==expectedDns)
                }
                inst.runOnMainSync {
                    val p=player!!
                    check(p.isPlaying && p.playerError==null && stalls==0)
                    val elapsed=now()-start
                    val counters=p.videoDecoderCounters!!.apply { ensureUpdated() }
                    Log.i("C18Lab","condition=$condition index=$index firstSequence=$firstSequence redirects=$redirects dns=$duration typed=$typed frame=$frame ready=$ready playing=$playing firstAudioMs=${audioClock.firstMs}"+
                        " elapsed=$elapsed stalls=$stalls lost=$lost ahead="+p.totalBufferedDuration+
                        " dropped="+counters.droppedBufferCount+" rendered="+counters.renderedOutputBufferCount+
                        " cpu="+(Process.getElapsedCpuTime()-cpu)+" pss="+Debug.getPss()+
                        " media=$media playlists=$playlists segments=$segments unique="+observed.size+" reused=$reused a=$a aaaa=$aaaa active=$active waiting=$waiting shared=$shared"+
                        " covers=$covers catalogs=$catalogs coverMs="+(times.take(8).maxOrNull()?:0)+
                        " catalogMs="+(times.drop(8).maxOrNull()?:0))
                    p.release()
                    player=null
                }
                val playlist = "#EXTM3U\n#EXT-X-TARGETDURATION:9\n#EXT-X-MEDIA-SEQUENCE:1\n"+
                    (1..3).joinToString("#EXT-X-DISCONTINUITY\n") { "#EXTINF:9,\n/$it.ts\n" }
                val expected = playlist.length.toLong()*playlists.get() + segment.size.toLong()*segments.get()
                visit?.let {
                    it.playing(true,true,now())
                    val received = it.snapshot(now()).item.bytes
                    Log.i("C18Lab","mediaBytes=$received served=$expected")
                    check(received == expected)
                    meter.checkpoint(it, true)
                }
                if (visit == null) {
                    check(!meter.enabled.value)
                    check(runBlocking { meter.read("fixture") }?.days?.isEmpty() == true)
                    Log.i("C18Lab","mediaBytes=0 served=$expected")
                }
                record.close()
                check(reused.get()>0 && playlists.get()>0 && observed.isNotEmpty())
                check(media.get()==playlists.get()+segments.get())
                if(system) {
                    check(systemQueries.get()>=1 && a.get()==0 && aaaa.get()==0)
                } else if(!grid) {
                    val dnsQueries=if(condition=="warm" || preconnect) 0 else 1
                    check(a.get()==dnsQueries && aaaa.get()==dnsQueries)
                } else check(covers.get()==8 && catalogs.get()==4)
            }
        } finally {
            inst.runOnMainSync { player?.release() }
            executor.shutdownNow()
            loader?.shutdown()
            field.set(null,previous)
            pool.evictAll()
            dns.close()
        }
    }
}
