@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.hls.Probe
import java.io.File
import java.net.InetAddress
import java.security.MessageDigest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Test

// Actual HlsSampleStreamWrapper.onLoadError; resource availability and track
// eligibility are inputs of the fixture. A track exclusion is not a recovery.
class RotasC28 {
    private fun read(n:Int)=File(System.getenv("MEDIA"),"%05d.ts".format(java.util.Locale.ROOT,n)).readBytes()
    private fun group(n:Int)=(n..n+4).map(::read).reduce { x,y->x+y }
    private fun sha(raw:ByteArray)=MessageDigest.getInstance("SHA-256").digest(raw)
    private fun faultyAudio(raw:ByteArray):ByteArray {
        val out=raw.copyOf()
        val k=(0 until out.size step 188).first {
            out[it]==0x47.toByte() && ((out[it+1].toInt() and 31)*256+(out[it+2].toInt() and 255))==257 &&
                out[it+3].toInt() and 48==16
        }
        out[k+126]=(out[k+126].toInt() xor 1).toByte()
        return out
    }
    @Test fun measure() {
        val fixture=PlaybackRedirectTest()
        fixture.installUriFixture()
        try {
            val probe=Probe(PlayerLoadErrorHandlingPolicy())
            val out=File("rotas.csv")
            out.writeText("caso,alternativas_iniciais,acao_404,acao_final,pedidos,bytes_recebidos,igual_referencia\n")
            val reference=group(70)
            for (kind in listOf("unica","copia","ausente","outro_bloco","muda_audio","truncada")) {
                MockWebServer().use { server ->
                    server.start(InetAddress.getByName("127.0.0.1"),0)
                    fun miss()=MockResponse().setResponseCode(404).setHeader("Cache-Control","no-store")
                    val offered=if(kind=="unica") 0 else 1
                    server.enqueue(miss())
                    if(offered==1) {
                        val copy=when(kind) {
                            "outro_bloco" -> group(75)
                            "muda_audio" -> faultyAudio(reference)
                            "truncada" -> reference.copyOf(reference.size-188)
                            else -> reference
                        }
                        server.enqueue(if(kind=="ausente") miss() else MockResponse().setBody(Buffer().write(copy)))
                    }
                    val playlist=server.url("/master.m3u8").toString()
                    val factory=PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=playlist,
                        hlsRepair=HlsSegmentRepair(HlsRepairBudget(),{null},clock={System.nanoTime()/1000000}))
                    val received=java.io.ByteArrayOutputStream()
                    fun request(route:Int,available:Int):String {
                        val path=server.url("/$route/70.ts").toString()
                        val spec=DataSpec.Builder().setUri(Uri.parse(path)).build()
                        val ds=factory.createDataSource()
                        try {
                            ds.open(spec)
                            val b=ByteArray(16384)
                            while(true) {
                                val n=ds.read(b,0,b.size)
                                if (n<0) break
                                received.write(b,0,n)
                            }
                            return "dados"
                        } catch(e:InvalidResponseCodeException) {
                            check(e.responseCode==404)
                            return probe.action(spec,e,route.toLong(),1,alternatives=available)
                        } finally { ds.close() }
                    }
                    val first=request(1,offered)
                    check(first==if(offered>0)"excluir" else "fatal_carga")
                    // The lab, not the actual Android selector, follows the offered alternative.
                    val last=if(first=="excluir") request(2,0) else first
                    val match=sha(received.toByteArray()).contentEquals(sha(reference))
                    check(server.requestCount==1+offered)
                    check((kind=="copia")==match)
                    out.appendText("$kind,$offered,$first,$last,${server.requestCount},${received.size()},$match\n")
                }
            }
        } finally {fixture.removeUriFixture()}
    }
}
