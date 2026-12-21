@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import java.io.File
import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.Test

/** Local HTTP server + production reader. NOT an Android player, CDN or physical benchmark. */
class Publicacao {
    private val fixture=PlaybackRedirectTest()
    private val csv=File("http.csv")
    private fun now()=System.nanoTime()/1000000
    private val bytes=(70..74).map {
        File(System.getenv("MEDIA"),"%05d.ts".format(java.util.Locale.ROOT,it)).readBytes()
    }.reduce { x,y -> x+y }
    private val expected=MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun scenario(name:String,delayMs:Long) {
        val pool=Executors.newSingleThreadScheduledExecutor()
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"),0)
            val list=server.url("/live.m3u8").toString()
            val url=server.url("/70.ts").toString()
            // A third request earned by an ordinary playlist refresh must not
            // trigger another wait. An in-flight advance still qualifies on C27.
            val natural=name.startsWith("natural_")
            val firstAdvance=AtomicInteger()
            val order=AtomicInteger()
            val update=AtomicLong()
            val third=AtomicLong()
            val fourth=AtomicLong()
            val start=AtomicLong()
            val duration=when(name) {
                "pouca_reserva" -> 5900L
                "tarde" -> 7100L
                else -> 14300L
            }
            val published=buildString {
                append("#EXTM3U\n#EXT-X-TARGETDURATION:15\n#EXT-X-MEDIA-SEQUENCE:11\n")
                for (i in 11..(if(natural)16 else 15)) {
                    val path=if (i==14 && name=="url_trocada") "outro" else "${i*5}"
                    append("#EXTINF:15.015,\n/$path.ts\n")
                }
            }
            val parsed=HlsPlaylistParser().parse(Uri.parse(list),published.byteInputStream()) as HlsMediaPlaylist
            val master=HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(list)
            val manifest=HlsManifest::class.java.declaredConstructors.single().apply { isAccessible=true }
                .newInstance(master,parsed) as HlsManifest
            val actions=mutableListOf<String>()
            val repair=HlsSegmentRepair(HlsRepairBudget(), {
                val fresh=update.get()>0
                val reserve=if(fresh && name=="queda") 1900L else duration-(now()-start.get())
                val seg=RepairSegment(list,14,if(fresh && name=="descontinuidade") 1 else 0,15015000,url)
                val pub=if(name=="vod") null else LivePublication(15L+firstAdvance.get()+(if(fresh && name!="igual") 1 else 0),
                    if(fresh && name=="mudou_instante") 225225000 else 210210000,15000000)
                RepairWindow(seg,reserve,reserve,if(fresh && name=="velocidade") 2f else 1f,
                    if(fresh && name=="carga_lenta") 7200L else 500L,20000L,pub)
            },{ event,_ -> actions+=event },::now)
            fun publish() {
                update.set(now())
                if(name=="cancelado") repair.invalidate() else repair.playlistChanged(manifest)
            }
            server.dispatcher=object:Dispatcher() {
                override fun dispatch(request:RecordedRequest):MockResponse {
                    check(request.path=="/70.ts" && request.method=="GET" && request.getHeader("Range")==null)
                    val n=order.incrementAndGet()
                    val reply=MockResponse().setHeader("Cache-Control","no-store")
                    if(n==1) start.set(now())
                    if(n==2) {
                        if (natural) firstAdvance.set(1) else reply.setHeader("Retry-After","1")
                    }
                    if(n==3) {
                        third.set(now())
                        if(name=="anterior" || name=="natural_durante") publish()
                        else if(delayMs>0) pool.schedule({publish()},delayMs,TimeUnit.MILLISECONDS)
                        if(name=="aviso" || name=="natural_aviso") reply.setHeader("Retry-After","1")
                        if(name=="aviso_longo") reply.setHeader("Retry-After","30")
                        if(name=="cache") reply.setHeader("Age","1")
                    }
                    if(n==4) {
                        fourth.set(now())
                        if(name=="limite") return reply.setResponseCode(429).setHeader("Retry-After","30")
                        if(name=="indisponivel") return reply.setResponseCode(404)
                        val payload=if(name=="midia_incorreta") bytes.copyOf().apply {
                            this[lastIndex-512]=(this[lastIndex-512].toInt() xor 1).toByte()
                        } else bytes
                        return reply.setBody(Buffer().write(payload))
                    }
                    return reply.setResponseCode(404)
                }
            }
            val ds=PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=list,hlsRepair=repair).createDataSource()
            val spec=DataSpec.Builder().setUri(Uri.parse(url)).build()
            var status=200
            var backoff=""
            val hash=MessageDigest.getInstance("SHA-256")
            var size=0L
            try {
                ds.open(spec)
                val b=ByteArray(16384)
                while(true) {
                    val n=ds.read(b,0,b.size)
                    if(n<0) break
                    hash.update(b,0,n)
                    size+=n
                }
            } catch(e:InvalidResponseCodeException) {
                status=e.responseCode
                backoff=e.headerFields.entries.singleOrNull { it.key.equals("Retry-After",true) }?.value?.singleOrNull().orEmpty()
            } finally {
                ds.close()
                pool.shutdownNow()
                pool.awaitTermination(1,TimeUnit.SECONDS)
            }
            val left=duration-(now()-start.get())
            val ok=expected.contentEquals(hash.digest())
            val dt=if(fourth.get()==0L) "" else (fourth.get()-third.get()).toString()
            check(order.get()==server.requestCount && order.get() in 3..4)
            csv.appendText("$name,$delayMs,$duration,${order.get()},$dt,$status,$backoff,$size,$ok,$left,${actions.joinToString(" ")}\n")
        }
    }
    @Test fun runAll() {
        fixture.installUriFixture()
        try {
            csv.writeText("caso,sinal_programado_ms,inicial_ms,pedidos,intervalo_3_4_ms,http,retry_after_s,bytes,integro,reserva_final_ms,acoes\n")
            for ((name,delay) in listOf("anterior" to 0L,"posterior" to 250L,"posterior_lento" to 2250L,
                "indisponivel" to 250L,"sem_sinal" to -1L,"igual" to 250L,"cancelado" to 250L,
                "url_trocada" to 250L,"descontinuidade" to 250L,"mudou_instante" to 250L,
                "queda" to 250L,"pouca_reserva" to 250L,"tarde" to 1600L,"velocidade" to 250L,
                "carga_lenta" to 250L,"vod" to -1L,"cache" to 250L,"aviso" to -1L,
                "aviso_longo" to 250L,"limite" to 250L,"midia_incorreta" to 250L,
                "natural_sem_sinal" to -1L, "natural_depois" to 250L,
                "natural_durante" to 0L, "natural_aviso" to -1L)) scenario(name,delay)
        } finally {fixture.removeUriFixture()}
    }
}
