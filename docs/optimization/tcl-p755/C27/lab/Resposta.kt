@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import java.io.File
import java.net.InetAddress
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Test

class Resposta {
    private val fixture = PlaybackRedirectTest()
    private val csv = File("respostas.csv")

    // Pure HTTP, no player or TV. A mock live clock does not move. An explicit short
    // wait is used only to enter the last-chance path without faking a playlist refresh.
    private fun test(label: String, replies: List<Pair<Int,String?>>, reserve: Long = 16000, vod: Boolean = false) {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"),0)
            val url=server.url("/70.ts").toString()
            val key=RepairSegment(server.url("/a.m3u8").toString(),14,0,15015000,url)
            val win=RepairWindow(key,reserve,reserve,1f,400,16000,if(vod) null else LivePublication(15,210210000,15000000))
            val states=mutableListOf<String>()
            val fix=HlsSegmentRepair(HlsRepairBudget(), {win}, { state,_ -> states+=state }) { System.nanoTime()/1000000 }
            for ((status, delay) in replies) server.enqueue(MockResponse().setResponseCode(status)
                .setHeader("Cache-Control","no-store").apply {
                    if (delay!=null) setHeader("Retry-After",delay)
                    if (status==200) setBody("ok")
                })
            server.enqueue(MockResponse().setResponseCode(500))
            val ds=PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=key.playlist,hlsRepair=fix).createDataSource()
            val spec=DataSpec.Builder().setUri(Uri.parse(url)).build()
            var code=200
            var result: String?=null
            val start=System.nanoTime()
            try {
                ds.open(spec)
                val buf=ByteArray(8)
                var amount=0
                while(true) {
                    val n=ds.read(buf,amount,buf.size-amount)
                    if (n<0) break
                    amount+=n
                    check(amount<=2)
                }
                check(buf.decodeToString(0,amount)=="ok")
            } catch (e: InvalidResponseCodeException) {
                check(e.dataSpec===spec)
                code=e.responseCode
                result=e.headerFields.entries.singleOrNull{it.key.equals("Retry-After",true)}?.value?.singleOrNull()
            } finally { ds.close() }
            val spent=(System.nanoTime()-start)/1000000
            check(server.requestCount == replies.size)
            check(code==replies.last().first)
            csv.appendText("$label,${if(vod)"vod" else "ao_vivo"},$reserve,${server.requestCount},$spent,$code,${replies.last().second?:""},${result?:""},${states.joinToString(" ")}\n")
        }
    }

    @Test fun checkFailures() {
        fixture.installUriFixture()
        try {
            csv.writeText("caso,tipo,reserva_ms,pedidos,tempo_ms,codigo,prazo_servidor_s,prazo_exposto_s,acoes\n")
            val miss=404 to null
            val one=404 to "1"
            val long=404 to "30"
            test("primeiro",listOf(long))
            test("segundo",listOf(miss,long))
            test("segundo_vod",listOf(miss,long),vod=true)
            test("pouca_reserva",listOf(miss,404 to "8"),reserve=6000)
            test("prazo_superado",listOf(miss,one,miss))
            test("terceiro",listOf(miss,one,long))
            test("terceiro_vod",listOf(miss,one,long),vod=true)
            test("terceiro_429",listOf(miss,one,429 to "30"))
            test("terceiro_503",listOf(miss,one,503 to "30"))
            test("sucesso",listOf(miss,one,200 to null))
        } finally { fixture.removeUriFixture() }
    }
}
