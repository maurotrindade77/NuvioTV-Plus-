package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.net.Uri
import androidx.media3.datasource.*
import androidx.media3.datasource.cache.*
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.data.local.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class C19PlaybackUsageAndroidTest {
    private val app: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val now get() = System.currentTimeMillis()

    private fun read(source: DataSource, spec: DataSpec, direct: Boolean = false, limit: Int = Int.MAX_VALUE): Int {
        val bytes = ByteArray(8192)
        val buffer = ByteBuffer.allocateDirect(bytes.size)
        var n = 0
        try {
            source.open(spec)
            while (n < limit) {
                val size = minOf(limit - n, bytes.size)
                buffer.clear()
                val count = if (direct) (source as androidx.media3.common.ByteBufferDataReader).read(buffer, size) else source.read(bytes,0,size)
                if (count < 0) break
                n += count
            }
        } finally { source.close() }
        return n
    }

    @Test fun dashManifestAndMediaAcrossMeterPause() {
        val meter = (app.applicationContext as com.nuvio.tv.NuvioApplication).profileStores.get().usageMeter
        val owner = "fixture-" + UUID.randomUUID()
        val visit = checkNotNull(meter.begin(owner, "DASH"))
        val listener = PlaybackUsageListener(visit) { true }
        val factory = DefaultDataSource.Factory(app, OkHttpDataSource.Factory(OkHttpClient()).setTransferListener(listener))
        val clock = { android.os.SystemClock.elapsedRealtime() }
        fun await(check: () -> Boolean) {
            val deadline = clock() + 5000
            while (!check()) {
                assertTrue("meter timeout", clock() < deadline)
                Thread.sleep(10)
            }
        }
        try {
            MockWebServer().use { server ->
                server.start()
                val mpd = """<MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" mediaPresentationDuration="PT4S">
                  <Period><AdaptationSet mimeType="video/mp4"><Representation id="test" bandwidth="128000">
                  <BaseURL>media.mp4</BaseURL></Representation></AdaptationSet></Period></MPD>"""
                val manifest = Uri.parse(server.url("/test.mpd").toString())
                server.enqueue(MockResponse().setBody(mpd))
                val parsed = DataSourceInputStream(factory.createDataSource(), DataSpec(manifest)).use {
                    androidx.media3.exoplayer.dash.manifest.DashManifestParser().parse(manifest, it)
                }
                val url = parsed.getPeriod(0).adaptationSets.single().representations.single().baseUrls.single().url
                fun load(n: Int) {
                    server.enqueue(MockResponse().setBody(Buffer().write(ByteArray(n))))
                    assertEquals(n, read(factory.createDataSource(), DataSpec(Uri.parse(url))))
                }
                visit.playing(true, false, clock())
                load(125)
                meter.setEnabled(false)
                await { !meter.enabled.value && visit.snapshot(clock()).item.partial }
                load(200)
                val pausedAt = visit.snapshot(clock()).item.played
                meter.setEnabled(true)
                await { meter.enabled.value && visit.snapshot(clock()).item.played > pausedAt }
                load(375)
                val expected = mpd.toByteArray().size + 500L
                meter.checkpoint(visit)
                fun report() = checkNotNull(kotlinx.coroutines.runBlocking { meter.read(owner) })
                await { report().items.singleOrNull()?.bytes == expected }
                assertEquals(expected, report().days.sumOf { it.bytes })
                assertTrue(report().items.single().partial)
                meter.clear(owner, true)
                await { report().items.isEmpty() }
                assertEquals(expected, report().days.sumOf { it.bytes })
                meter.clear(owner, false)
                await { report().since == null }
                load(87)
                assertEquals(expected, visit.snapshot(clock()).item.bytes)
                assertEquals(5, server.requestCount)
            }
        } finally {
            meter.setEnabled(true)
            meter.checkpoint(visit, finish = true)
            meter.clear(owner, false)
        }
    }

    @Test fun cases1to3PlaylistAndGrid() {
        val visit = UsageVisit("C","Channel",now)
        val listener = PlaybackUsageListener(visit) { true }
        val client = OkHttpClient()
        val media = OkHttpDataSource.Factory(client).setTransferListener(listener)
        val grid = OkHttpDataSource.Factory(client)
        MockWebServer().use { server ->
            server.start()
            var served = 0L
            fun transfer(factory: DataSource.Factory, n: Int) {
                server.enqueue(MockResponse().setBody(Buffer().write(ByteArray(n))))
                served += read(factory.createDataSource(), DataSpec(Uri.parse(server.url("/asset").toString())))
            }
            transfer(media,1200)
            transfer(media,1800)
            repeat(3) { transfer(media,300000) }
            repeat(8) { transfer(grid,40000) }
            repeat(4) { transfer(grid,25000) }
            val received = visit.snapshot(0).item.bytes
            assertEquals(903000L,received)
            assertEquals(1323000L,served)
            assertEquals(420000L,served - received)
            assertEquals(17, server.requestCount)
        }
    }

    @Test fun cases4to8RangesCacheAndCancellation() {
        val visit = UsageVisit("A","Film",now)
        val upstream = OkHttpDataSource.Factory(OkHttpClient()).setTransferListener(PlaybackUsageListener(visit) { true })
        val path = File(app.cacheDir, UUID.randomUUID().toString())
        val cache = SimpleCache(path,NoOpCacheEvictor(),StandaloneDatabaseProvider(app))
        try {
            val factory = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream)
                .setFlags(CacheDataSource.FLAG_BLOCK_ON_CACHE)
            MockWebServer().use { server ->
                server.start()
                val uri = Uri.parse(server.url("/film").toString())
                fun range(offset: Int, count: Int): DataSpec {
                    server.enqueue(MockResponse().setResponseCode(206)
                        .setHeader("Content-Range", "bytes $offset-${offset+count-1}/1000000")
                        .setBody(Buffer().write(ByteArray(count))))
                    return DataSpec.Builder().setUri(uri).setPosition(offset.toLong()).setLength(count.toLong()).build()
                }
                repeat(4) { assertEquals(250000, read(factory.createDataSource(), range(it*250000,250000))) }
                assertEquals(1000000L,visit.snapshot(0).item.bytes)
                val cached = DataSpec.Builder().setUri(uri).setPosition(100000).setLength(125000).build()
                assertEquals(125000,read(factory.createDataSource(),cached))
                assertEquals(1000000L,visit.snapshot(0).item.bytes)
                assertEquals(4,server.requestCount)
                read(upstream.createDataSource(),range(100000,125000),direct=true)
                assertEquals(1125000L,visit.snapshot(0).item.bytes)
                val other = UsageVisit("B","Film",now)
                val source = upstream.setTransferListener(PlaybackUsageListener(other) { true }).createDataSource()
                read(source, range(0,1000000), limit=125000)
                read(source, range(0,1000000))
                assertEquals(1125000L,other.snapshot(0).item.bytes)
            }
        } finally {
            cache.release()
            path.deleteRecursively()
        }
    }

    @Test fun skipOn200AndProductionLoopback() {
        MockWebServer().use { server ->
            server.start()
            val uri = Uri.parse(server.url("/range").toString())
            val visit = UsageVisit("X","Test",now)
            val factory = OkHttpDataSource.Factory(OkHttpClient())
            server.enqueue(MockResponse().setBody("1234567890"))
            read(factory.setTransferListener(PlaybackUsageListener(visit)).createDataSource(), DataSpec(uri))
            assertEquals(0L,visit.snapshot(0).item.bytes)
            server.enqueue(MockResponse().setBody("1234567890"))
            val source = factory.setTransferListener(PlaybackUsageListener(visit) { true }).createDataSource()
            assertEquals(6, read(source,DataSpec.Builder().setUri(uri).setPosition(4).build()))
            assertEquals(10L,visit.snapshot(0).item.bytes)
        }
    }

    @Test fun refusedThenRenewedAndExternalSubtitle() {
        val visit = UsageVisit("A","Film",now)
        val observer = PlaybackUsageListener(visit) { true }
        val source = OkHttpDataSource.Factory(OkHttpClient()).setTransferListener(observer).createDataSource()
        MockWebServer().use { server ->
            server.start()
            val uri = Uri.parse(server.url("/film").toString())
            for (status in listOf(403,406)) {
                server.enqueue(MockResponse().setResponseCode(status).setBody("ignored"))
                val error = runCatching { read(source,DataSpec(uri)) }.exceptionOrNull()
                assertEquals(status,(error as HttpDataSource.InvalidResponseCodeException).responseCode)
            }
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location","/renewed"))
            server.enqueue(MockResponse().setBody("0123456789"))
            assertEquals(10,read(source,DataSpec(uri)))
            assertEquals(4,server.requestCount)
            observer.subtitle("media.example",5)
            val memory = ByteArrayDataSource(ByteArray(5))
            assertEquals(5,read(memory,DataSpec(uri)))
            assertEquals(15L,visit.snapshot(0).item.bytes)
        }
    }

    @Test fun partialCache() {
        val visit = UsageVisit("A","Film",now)
        val upstream = OkHttpDataSource.Factory(OkHttpClient()).setTransferListener(PlaybackUsageListener(visit) { true })
        val path = File(app.cacheDir, UUID.randomUUID().toString())
        val cache = SimpleCache(path,NoOpCacheEvictor(),StandaloneDatabaseProvider(app))
        try {
            val factory = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream)
            MockWebServer().use { server ->
                server.start()
                val uri = Uri.parse(server.url("/film").toString())
                server.enqueue(MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes 0-4/10").setBody("01234"))
                read(factory.createDataSource(),DataSpec.Builder().setUri(uri).setLength(5).build())
                server.enqueue(MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes 5-9/10").setBody("56789"))
                assertEquals(10,read(factory.createDataSource(),DataSpec.Builder().setUri(uri).setLength(10).build()))
                assertEquals(10L,visit.snapshot(0).item.bytes)
                assertEquals(2,server.requestCount)
            }
        } finally {
            cache.release()
            path.deleteRecursively()
        }
    }

    @Test fun concurrentChildren() {
        MockWebServer().use { server ->
            server.start()
            val visit = UsageVisit("A","Film",now)
            val factory = OkHttpDataSource.Factory(OkHttpClient()).setTransferListener(PlaybackUsageListener(visit) { true })
            val pool = Executors.newFixedThreadPool(4)
            try {
                val jobs = List(8) { i ->
                    server.enqueue(MockResponse().setBody(Buffer().write(ByteArray(125000))))
                    pool.submit<Int> { read(factory.createDataSource(),DataSpec(Uri.parse(server.url("/$i").toString())), i%2==0) }
                }
                jobs.forEach { assertEquals(125000,it.get(10,TimeUnit.SECONDS)) }
                assertEquals(1000000L,visit.snapshot(0).item.bytes)
            } finally { pool.shutdownNow() }
        }
    }

    @Test fun httpReadsAcrossLeapMidnight() {
        val day = java.time.LocalDate.of(2024, 3, 1)
        val midnight = day.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val visit = UsageVisit("fixture", "Leap day", midnight - 500)
        MockWebServer().use { server ->
            server.start()
            val factory = OkHttpDataSource.Factory(OkHttpClient())
            // Real HTTP reads. Advance only the observation date, never the emulator clock.
            listOf(230, 417).forEachIndexed { index, size ->
                server.enqueue(MockResponse().setBody(Buffer().write(ByteArray(size))))
                val observed = midnight - 1 + index
                val source = factory.createDataSource()
                source.addTransferListener(object : TransferListener by PlaybackUsageListener(visit, { true }) {
                    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
                        if (isNetwork) visit.receive(bytesTransferred, observed)
                    }
                })
                assertEquals(size, read(source, DataSpec(Uri.parse(server.url("/media").toString()))))
            }
        }
        val batch = visit.snapshot(1)
        assertEquals(230L, batch.days[java.time.LocalDate.of(2024, 2, 29)])
        assertEquals(417L, batch.days[day])
        assertEquals(647L, batch.item.bytes)
    }

    @Test fun sameProfileNumberAcrossAccountsAndRecreation() {
        val first = LiveScope(1, "user-a", "binding-1", 1)
        val other = LiveScope(1, "user-b", "binding-1", 2)
        val guest = LiveSession().scope(1)
        val unbound = LiveSession(account = "user-a").scope(1)
        val recreated = first.copy(binding = "binding-2", generation = 3)
        val keys = listOf(first,other,guest,unbound,recreated).map { it.usageKey() }
        assertEquals(5, keys.toSet().size)
        PlaybackUsageDb(app,UUID.randomUUID().toString()).use { db ->
            val visits = keys.mapIndexed { index, key ->
                UsageVisit(key, "Same title", now).apply {
                    db.start(snapshot(0))
                    receive(100 + index,now)
                    playing(true,false,1)
                    db.save(snapshot(2))
                }
            }
            keys.forEachIndexed { i, key -> assertEquals(100L + i, db.report(key).items.single().bytes) }
            val old = visits.first()
            db.clear(old.scope,false)
            old.receive(20,now)
            db.save(old.snapshot(4))
            assertNull(db.report(first.usageKey()).since)
            assertEquals(104L,db.report(recreated.usageKey()).items.single().bytes)
            db.clearProfiles(1)
            assertTrue(keys.all { db.report(it).items.isEmpty() })
        }
    }

    @Test fun processRestartAndLateBatch() {
        val name = UUID.randomUUID().toString()
        val visit = UsageVisit("A","Title",now)
        val previous = PlaybackUsageDb(app,name)
        previous.start(visit.snapshot(0))
        visit.receive(95,now)
        visit.playing(true,false,2)
        val batch = visit.snapshot(3)
        previous.save(batch)
        previous.close()
        PlaybackUsageDb(app,name).use { db ->
            db.save(batch)
            val report = db.report("A")
            assertEquals(95L,report.days.single().bytes)
            assertTrue(report.days.single().partial)
            assertTrue(report.items.single().partial)
            db.clear("A",false)
            visit.receive(12,now)
            db.save(visit.snapshot(4))
            assertTrue(db.report("A").days.isEmpty())
        }
    }

    @Test fun cases9to16and20AtomicHistory() {
        val file = UUID.randomUUID().toString()
        PlaybackUsageDb(app,file).use { db ->
            fun begin(owner: String, i: Int, bytes: Int, playing: Boolean = true): UsageVisit {
                val visit = UsageVisit(owner,"Title $i",now+i,"$owner-$i")
                db.start(visit.snapshot(0))
                visit.receive(bytes,now)
                if (playing) visit.playing(true,false,1)
                return visit
            }
            fun total(owner: String) = db.report(owner).days.sumOf { it.bytes+it.failed }
            repeat(11) { db.save(begin("A",it,1000000000).snapshot(5,true),true) }
            assertEquals((10 downTo 1).map { "A-$it" },db.report("A").items.map { it.id })
            db.save(begin("B",10,200).snapshot(2,true),true)
            assertEquals(200L,total("B"))
            assertEquals(11000000000L,total("A"))
            val live = begin("C",1,100,false)
            live.attempt("first",true)
            db.save(live.snapshot(1))
            live.attempt("second",true)
            live.receive(200,now)
            live.attempt("third",true)
            live.receive(300,now)
            live.playing(true,true,2)
            val batch = live.snapshot(3)
            db.save(batch)
            db.save(begin("C",2,7,false).snapshot(1,true),true)
            assertEquals(600L,db.report("C").items.single().bytes)
            assertEquals(607L,total("C"))
            db.save(batch)
            assertEquals(607L,total("C"))
            val sql = db.writableDatabase
            sql.beginTransaction()
            try { sql.execSQL("UPDATE ledger SET media=media+500 WHERE owner='C'") }
            finally { sql.endTransaction() }
            assertEquals(607L,total("C"))
            db.save(begin("C",3,30).snapshot(2,true),true)
            live.receive(10,now)
            db.save(live.snapshot(5,true),true)
            assertEquals(listOf("C-3","C-1"),db.report("C").items.map { it.id })
            assertEquals(647L,total("C"))
            assertEquals(640L,db.report("C").days.sumOf { it.bytes })
            assertEquals(7L,db.report("C").days.sumOf { it.failed })
            db.clear("A",true)
            assertTrue(db.report("A").items.isEmpty())
            assertEquals(11000000000L,total("A"))
            db.close()
            db.save(batch)
            assertEquals(647L,total("C"))
            db.clear("C",false)
            db.save(batch)
            assertEquals(0L,total("C"))
        }
    }
}
