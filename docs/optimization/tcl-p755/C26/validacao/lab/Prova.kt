package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.util.concurrent.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Test

// Exercise the same FullDebug DataSource and HLS playlist parser as production.
// HTTP is real loopback. The tracker and player snapshots are injected by this fixture.
class Prova {
    private val server = MockWebServer()
    private val fixture = PlaybackRedirectTest()
    private val output = File("prova.csv")
    private fun ts(n: Int) = File("media/%05d.ts".format(n)).readBytes()
    private fun group(n: Int) = (n until n+5).map(::ts).reduce { a,b -> a+b }
    private fun url(step: Int, n: Int) = server.url("/stream/$step/$n.ts").toString()
    private fun manifest(start: Int, step: Int): HlsManifest {
        val base = server.url("/$step.m3u8").toString()
        val text = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:${3*step}\n#EXT-X-MEDIA-SEQUENCE:${start/step}\n")
            repeat(if (step==1) 20 else 10) {
                append("#EXTINF:${if (step==1) "3.003" else "15.015"},\n/stream/$step/${start+it*step}.ts\n")
            }
        }
        val list = HlsPlaylistParser().parse(Uri.parse(base),text.byteInputStream()) as HlsMediaPlaylist
        val master = HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(base)
        return HlsManifest::class.java.declaredConstructors.single().apply { isAccessible=true }
            .newInstance(master,list) as HlsManifest
    }

    private fun pull(fix: HlsSegmentRepair, step: Int, id: Int): ByteArray {
        val base = server.url("/$step.m3u8").toString()
        val ds = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=base,hlsRepair=fix).createDataSource()
        val spec = DataSpec.Builder().setUri(Uri.parse(url(step,id))).build()
        val buf = ByteArray(7991)
        val out = ByteArrayOutputStream()
        try {
            ds.open(spec)
            while (true) {
                val n = ds.read(buf,0,buf.size)
                if (n<0) break
                out.write(buf,0,n)
            }
        } finally { ds.close() }
        return out.toByteArray()
    }
    private fun send(bytes: ByteArray) =
        server.enqueue(MockResponse().setHeader("Content-Type","video/mp2t").setBody(Buffer().write(bytes)))
    private fun miss(vod: Boolean = false, delay: Long = 0) = server.enqueue(MockResponse().setResponseCode(404).setHeadersDelay(delay,TimeUnit.MILLISECONDS)
        .setHeader("Cache-Control","no-store").apply { if(vod) setHeader("Retry-After","1") })

    @Volatile private var snapshot: RepairWindow? = null
    private fun now() = System.nanoTime()/1000000
    private fun recover(kind: String) {
        val vod = kind=="vod"
        val t0 = now()
        val m = manifest(25,5)
        val begin = server.requestCount
        val waiting = CountDownLatch(1)
        val log = CopyOnWriteArrayList<String>()
        val key = checkNotNull(m.repairSegment(url(5,70)))
        val initial = if (kind=="lento") 26018L else 14627L
        snapshot = RepairWindow(key,initial,initial,1f,500,25000,
            if(vod) null else LivePublication(15,210210000,15000000))
        val repair = HlsSegmentRepair(HlsRepairBudget(),{ snapshot }, { state, _ ->
            log.add(state)
            if (state=="waiting") waiting.countDown()
        }, ::now)
        miss()
        miss(vod, if (kind == "lento") 9855 else 0)
        if (kind=="ausente") miss() else send(group(70))
        val pool = Executors.newSingleThreadExecutor()
        try {
            val result = pool.submit<ByteArray> {
                try { pull(repair,5,70) } catch (failure: InvalidResponseCodeException) {
                    check(failure.responseCode==404)
                    byteArrayOf()
                }
            }
            if (kind!="lento") check(waiting.await(6,TimeUnit.SECONDS))
            if (!vod) {
                Thread.sleep((t0+5811-now()).coerceAtLeast(0))
                val refresh = manifest(30,5)
                check(refresh.repairSegment(url(5,70)) == key)
                val remain = if(kind=="lento") 15300L else 8804L
                snapshot = snapshot!!.copy(aheadMs=remain,totalMs=remain,live=LivePublication(16,210210000,15000000))
                repair.playlistChanged(refresh)
            }
            val bytes=result.get(8,TimeUnit.SECONDS)
            check(server.requestCount-begin==3)
            check(bytes.contentEquals(if(kind=="ausente") byteArrayOf() else group(70)))
            if (bytes.isNotEmpty()) File("$kind.ts").writeBytes(bytes)
            output.appendText("$kind,3,${bytes.size},${now()-t0},${log.joinToString(" ")},,,\n")
        } finally { pool.shutdownNow() }
    }

    @Test fun playback() {
        fixture.installUriFixture()
        server.start(InetAddress.getByName("127.0.0.1"),0)
        try {
            output.writeText("caso,pedidos,bytes,tempo_ms,resultado,posicao_A_ms,alvo_B_ms,obtido_B_ms\n")
            val a = HlsSegmentRepair(HlsRepairBudget(),{null})
            val old = manifest(52,1)
            val next = manifest(20,5)
            a.overlap.applied(manifest(51,1))
            a.overlap.timeShifted()
            for (i in 55..69) {
                send(ts(i))
                check(pull(a,1,i).contentEquals(ts(i)))
            }
            a.overlap.applied(old)
            for ((kind,at) in listOf("atraso" to 15298L,"audio" to 15298L,"borda" to 51010L)) {
                val t = now()
                val proof = checkNotNull(a.overlap.capture(old,at))
                val b = HlsSegmentRepair(HlsRepairBudget(),{null})
                b.overlap.applied(next)
                b.overlap.expect(proof)
                val first = if(kind=="borda")65 else 55
                val bytes = group(first)
                if(kind=="audio") {
                    // Flip one payload byte on the AAC PID, leaving the image and size intact.
                    val offset = (0 until bytes.size step 188).first {
                        (bytes[it+1].toInt() and 31)==1 && bytes[it+2].toInt()==1 &&
                            (bytes[it+3].toInt() and 48)==16
                    }
                    bytes[offset+140]=(bytes[offset+140].toInt() xor 1).toByte()
                }
                send(bytes)
                check(pull(b,5,first).contentEquals(bytes))
                val got = proof.destination(next.mediaPlaylist,old.mediaPlaylist,at)
                val expected = at + (52-20)*3003L
                check(got == if (kind=="atraso") expected else null)
                if (kind=="atraso") File("destino.ts").writeBytes(bytes)
                output.appendText("$kind,1,${bytes.size},${now()-t},${if(got!=null)"coincide" else "veto"},$at,$expected,${got?:""}\n")
            }
            // Recreate a loader that reaches the first destination object before the UI
            // publishes the initial timeline. Missing evidence must not damage the body.
            for (arrives in listOf(true, false)) {
                val proof = checkNotNull(a.overlap.capture(old,15298))
                val b = HlsSegmentRepair(HlsRepairBudget(), {null})
                b.overlap.expect(proof)
                val bytes = group(55)
                val before = server.requestCount
                send(bytes)
                val pool = Executors.newSingleThreadExecutor()
                try {
                    val t = now()
                    val load = pool.submit<ByteArray> { pull(b,5,55) }
                    while (server.requestCount == before && now()-t < 2000L) Thread.sleep(1)
                    check(server.requestCount == before+1)
                    if (arrives) {
                        Thread.sleep(25)
                        b.overlap.applied(next)
                    }
                    check(load.get(2, TimeUnit.SECONDS).contentEquals(bytes))
                    if (!arrives) b.overlap.applied(next)
                    val got = proof.destination(next.mediaPlaylist,old.mediaPlaylist,15298)
                    check(got == if (arrives) 111394L else null)
                    val kind = if (arrives) "lista_depois_do_get" else "lista_depois_da_leitura"
                    output.appendText("$kind,1,${bytes.size},${now()-t},${if(got!=null)"coincide" else "veto"},15298,111394,${got?:""}\n")
                } finally { pool.shutdownNow() }
            }
            val delayed = HlsSegmentRepair(HlsRepairBudget(),{null})
            delayed.overlap.applied(manifest(51,1))
            delayed.overlap.timeShifted()
            for (i in 56..69) {
                send(ts(i))
                check(pull(delayed,1,i).contentEquals(ts(i)))
            }
            for (alter in listOf(false,true)) {
                val t = now()
                val proof = checkNotNull(delayed.overlap.capture(old,18138))
                val b = HlsSegmentRepair(HlsRepairBudget(),{null})
                b.overlap.applied(next)
                b.overlap.expect(proof)
                val bytes=group(55)
                if (alter) bytes[bytes.lastIndex-19]=(bytes[bytes.lastIndex-19].toInt() xor 1).toByte()
                send(bytes)
                check(pull(b,5,55).contentEquals(bytes))
                val got = proof.destination(next.mediaPlaylist,old.mediaPlaylist,18138)
                check(got == if (alter) null else 114234L)
                output.appendText("sufixo_${if(alter)"alterado" else "integro"},1,${bytes.size},${now()-t},${if(got!=null)"coincide" else "veto"},18138,114234,${got?:""}\n")
            }
            for (kind in listOf("tardio","vod","ausente","lento")) recover(kind)
        } finally {
            server.shutdown()
            fixture.removeUriFixture()
        }
    }
}
