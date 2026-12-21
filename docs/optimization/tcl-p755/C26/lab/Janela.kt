package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import com.sun.net.httpserver.HttpServer
import java.io.*
import java.net.InetSocketAddress
import java.util.concurrent.*
import java.util.concurrent.atomic.*
import okhttp3.*
import org.junit.Test

private fun clock()=System.nanoTime()/1000000L
class Janela {
 @Test fun elapsed(){
    val fixture=PlaybackRedirectTest()
    fixture.installUriFixture()
    val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
    val pool=Executors.newCachedThreadPool()
    server.executor=pool
    val root="http://127.0.0.1:${server.address.port}"
    val client=OkHttpClient.Builder().retryOnConnectionFailure(false).proxy(java.net.Proxy.NO_PROXY)
        .followRedirects(false).followSslRedirects(false).callTimeout(1500,TimeUnit.MILLISECONDS).build()
    val csv=File("dados/playlist.csv").printWriter()
    csv.println("caso,intervalo_ms,t_lista_ms,reserva_ao_sinal_ms,pedidos,estado,bytes,igual,tempo_ms")
    val dispatch=AtomicReference<(com.sun.net.httpserver.HttpExchange)->Unit>()
    server.createContext("/"){e -> e.use{dispatch.get()(it)}}
    server.start()
    val normal=File("normal.ts").readBytes()
    val wrong=File("alterado.ts").readBytes()
    val primary="$root/canal.m3u8"
    val master=HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(primary)
    val spec=DataSpec.Builder().setUri(Uri.parse("$root/70.ts")).build()
    fun show(first:Int,f:String):String=buildString{
        append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:15\n#EXT-X-MEDIA-SEQUENCE:${first/5}\n")
        for(n in first..first+45 step 5){
            if(n==70 && f=="gap")append("#EXT-X-GAP\n")
            if(n==70 && f=="corte")append("#EXT-X-DISCONTINUITY\n")
            append("#EXTINF:15.015,\n"+(if(n==70 && f=="outra_url")"b.ts" else "$n.ts")+"\n")
        }
    }
    fun manifest():HlsManifest{
        val raw=client.newCall(Request.Builder().url(primary).build()).execute().use { r -> check(r.code==200); r.body.bytes() }
        val p=HlsPlaylistParser().parse(Uri.parse(primary),raw.inputStream()) as HlsMediaPlaylist
        return HlsManifest::class.java.declaredConstructors.single().apply {isAccessible=true}.newInstance(master,p) as HlsManifest
    }
    try{
      for (f in listOf("atrasado","persistente","sem_mudanca","expirou","outra_url","gap","corte","pausa","sem_reserva","200_errado","publicado_depois")){
        val target=if(f in listOf("atrasado","persistente"))5811L else 1500L
        val reserve=if(f=="sem_reserva")3200L else 14725L
        val first=AtomicLong()
        val issued=CountDownLatch(1)
        val pulls=AtomicInteger()
        val lists=AtomicInteger()
        val opened=AtomicBoolean()
        dispatch.set { e ->
          val list=e.requestURI.path=="/canal.m3u8"
          check(list || e.requestURI.path=="/70.ts")
          val data=if(list){
            val start=when{
                lists.incrementAndGet()==1 -> 25
                f=="sem_mudanca" -> 25
                f=="expirou" -> 75
                else -> 30
            }
            if(start==30 && f!="persistente")opened.set(true)
            show(start,f.takeIf{start!=25}?:"").toByteArray()
          }else{
            val count=pulls.incrementAndGet()
            if(count==1){ first.set(clock()); issued.countDown() }
            if(count==2)Thread.sleep(355)
            when{
              !opened.get() || f=="publicado_depois" && clock()-first.get()<target+2500 -> null
              f=="200_errado" -> wrong
              else -> normal
            }
          }
          e.responseHeaders.add("Cache-Control","no-store")
          if(data==null)e.sendResponseHeaders(404,-1)
          else {
            e.responseHeaders.add("Content-Type",if(list)"application/vnd.apple.mpegurl" else "video/mp2t")
            e.sendResponseHeaders(200,data.size.toLong())
            e.responseBody.use{it.write(data)}
          }
        }
        val old=manifest()
        val key=checkNotNull(old.repairSegment(spec.uri.toString()))
        val signals=CopyOnWriteArrayList<String>()
        val repair=HlsSegmentRepair(HlsRepairBudget(),{ RepairWindow(key,reserve,reserve,1f,500,22000) },
            { a,_->signals.add(a) },::clock)
        val gen=repair.epoch
        // Model a refresh already scheduled by the playlist tracker. No poll loop.
        val publication=pool.submit<HlsManifest>{
            check(issued.await(5,TimeUnit.SECONDS))
            Thread.sleep(target)
            manifest()
        }
        val base=PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=primary,hlsRepair=repair)
        val ds=HlsParameterSetInitDataSource.Factory(base).createDataSource()
        try { ds.open(spec); error("Unexpected initial success") }
        catch (x:InvalidResponseCodeException){ check(x.responseCode==404) }
        finally { ds.close() }
        check("scheduled" in signals && pulls.get()==2)
        if(f=="pausa")repair.invalidate()
        val fresh=publication.get(9,TimeUnit.SECONDS)
        val at=clock()-first.get()
        val left=reserve-at
        var data:ByteArray?=null
        val decision=when{
          repair.epoch!=gen -> "cancelado"
          fresh.mediaPlaylist.mediaSequence<=old.mediaPlaylist.mediaSequence -> "sem_avanco"
          fresh.repairSegment(spec.uri.toString())!=key -> "sem_identidade"
          left<=3000 -> "prazo_insuficiente"
          else -> {
            val call=client.newCall(Request.Builder().url(spec.uri.toString()).build())
            call.execute().use { reply ->
                if(reply.code==200 && reply.body.contentLength() in 1..2097152L)
                    data=reply.body.bytes()
                "http_"+reply.code
            }
          }
        }
        val same=data?.contentEquals(normal)
        csv.println(listOf(f,target,at,left,pulls.get(),decision,data?.size?:0,same,clock()-first.get()).joinToString(","))
        csv.flush()
        check(lists.get()==2)
        check(pulls.get()==if(f in setOf("atrasado","persistente","200_errado","publicado_depois"))3 else 2)
        check(when(f){"atrasado"->same==true;"200_errado"->same==false;else->same==null})
        if(same==true)File("recebidos/tardio.ts").writeBytes(checkNotNull(data))
      }
    }finally{
      csv.close()
      server.stop(0)
      pool.shutdownNow()
      client.dispatcher.executorService.shutdown()
      client.connectionPool.evictAll()
      fixture.removeUriFixture()
    }
 }
}
