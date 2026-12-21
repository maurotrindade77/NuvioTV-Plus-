package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.Probe
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import com.sun.net.httpserver.HttpServer
import java.io.*
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.*
import java.util.concurrent.atomic.*
import okhttp3.*
import org.junit.Test

// Local experiment, never installed in the application. The alternate and trusted
// identity are injected by a synthetic publisher, not inferred from an error.
private fun now() = System.nanoTime()/1000000
private fun hash(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)
private fun clip(n:Int) = File("media/%05d.ts".format(n)).readBytes()
private fun group(n:Int) = ByteArrayOutputStream().also { o -> repeat(5) { o.write(clip(n+it)) } }.toByteArray()

class Rotas {
 @Test fun local() {
    val fixture=PlaybackRedirectTest()
    fixture.installUriFixture()
    val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
    val pool=Executors.newCachedThreadPool()
    server.executor=pool
    val root="http://127.0.0.1:${server.address.port}"
    val client=OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false)
        .followSslRedirects(false).proxy(java.net.Proxy.NO_PROXY).build()
    val folders=File("dados").apply { mkdirs() }
    val csv=File(folders,"rotas.csv").printWriter()
    csv.println("id,midia,caso,metodo,servidor,original,alternativa,bytes_alt,bytes_aceitos,igual,acao,tempo_ms,reserva_inicial_ms,janela_extra_ms,cancelado")
    val out=File("recebidos").apply{mkdirs()}
    val probe=Probe(PlayerLoadErrorHandlingPolicy())
    val loop=AtomicReference<(com.sun.net.httpserver.HttpExchange)->Unit>()
    server.createContext("/"){ e -> e.use { loop.get().invoke(it) } }
    server.start()
    var id=0
    try {
      fun run(kind:String, f:String, mode:String){
        ++id
        val live=kind=="vivo"
        val n=if (live)70 else if (kind=="filme")20 else 35
        val b=group(n)
        // Independent reference of the controlled packager. Production has no such
        // per-segment guarantee merely by virtue of using a regular HLS playlist.
        val known=if (f=="sem_prova") null else hash(b)
        val replacement=when(f) {
          "cena_errada" -> group(n-5)
          "outro_som" -> File("som.ts").readBytes()
          "oversize" -> ByteArray(2*1024*1024+1)
          else -> b
        }
        val paths=CopyOnWriteArrayList<String>()
        val count=AtomicInteger()
        val alt=AtomicInteger()
        val started=CountDownLatch(1)
        val first=AtomicLong()
        val aborted=AtomicBoolean()
        val spec=DataSpec.Builder().setUri(Uri.parse("$root/main.ts")).build()
        val manifest=buildString{
          append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:15\n#EXT-X-MEDIA-SEQUENCE:20\n")
          for(i in 0..6) append("#EXTINF:15.015,\n"+(if(i==3)"main.ts" else "$i.ts")+"\n")
          if (!live)append("#EXT-X-ENDLIST\n")
        }
        val primary="$root/list.m3u8"
        val playlist=HlsPlaylistParser().parse(Uri.parse(primary),manifest.byteInputStream()) as HlsMediaPlaylist
        val master=HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(primary)
        val m=HlsManifest::class.java.declaredConstructors.single().apply{isAccessible=true}.newInstance(master,playlist) as HlsManifest
        val reserve=when(f){"curta" -> 3000L; "prazo" -> 3750L; else -> if (live)14725L else 49650L}
        val calls=AtomicReference<Call?>()
        val history=CopyOnWriteArrayList<String>()
        val fix=HlsSegmentRepair(HlsRepairBudget(),{ u ->
            m.repairSegment(u)?.let{RepairWindow(it,reserve,reserve,1f,500L,22000L)}
        },{ action,_ -> history.add(action) },::now)
        val epoch=fix.epoch
        loop.set { e ->
          check(e.requestMethod=="GET" && e.requestHeaders.getFirst("Range")==null)
          val mirror=e.requestURI.path=="/alt.ts"
          val ii=if (mirror)alt.incrementAndGet() else count.incrementAndGet()
          if(!mirror && ii==1) first.set(now())
          val status=when{
            !mirror -> if(f=="saudavel" || (f=="transitorio" && ii>1))200 else 404
            f=="ausente" -> 404
            f=="recusa" -> 403
            f=="limite" -> 429
            f=="redirect" -> 302
            f=="parcial" -> 206
            else -> 200
          }
          paths.add((if(mirror)"B" else "A")+status)
          e.responseHeaders.add("Cache-Control","no-store")
          if (status==302)e.responseHeaders.add("Location","$root/extra.ts")
          if (status==429 || f=="backoff")e.responseHeaders.add("Retry-After","30")
          if(status!=200){ e.sendResponseHeaders(status,-1) }
          else {
            val data=if(mirror) replacement else b
            e.responseHeaders.add("Content-Type","video/mp2t")
            try {
              e.sendResponseHeaders(200,data.size.toLong())
              e.responseBody.use{ stream ->
                stream.write(data,0,188);stream.flush()
                if(mirror) {
                  started.countDown()
                  if(f=="durante" || f=="prazo")Thread.sleep(2100)
                }
                if(!mirror || f!="truncado")stream.write(data,188,data.size-188)
              }
            }catch(_:IOException){check(f in listOf("truncado","durante","oversize","prazo"))}
          }
        }
        val cancel=if(f=="durante")pool.submit{
          check(started.await(8,TimeUnit.SECONDS))
          Thread.sleep(50)
          aborted.set(true)
          fix.invalidate()
          calls.get()?.cancel()
        }else null
        val base=PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=primary,hlsRepair=fix)
        val ds=HlsParameterSetInitDataSource.Factory(base).createDataSource()
        val chunk=ByteArrayOutputStream()
        var result:ByteArray?=null
        var failure:InvalidResponseCodeException?=null
        try{
          ds.open(spec)
          val bytes=ByteArray(32768)
          while(true){
            val k=ds.read(bytes,0,bytes.size)
            if(k<0)break
            chunk.write(bytes,0,k)
          }
          result=chunk.toByteArray()
        }catch(x:InvalidResponseCodeException){failure=x}finally{ds.close()}
        var extra=0L
        var bytesAlt=0
        if(f=="pausa" || f=="expirou"){aborted.set(true);fix.invalidate()}
        val cap=2*1024*1024
        val elapsed=now()-first.get()
        if(mode=="lab" && count.get()==2 && failure?.responseCode==404 && chunk.size()==0 &&
           "scheduled" in history && known!=null && fix.epoch==epoch && f !in listOf("sem_rota","outra_origem","variante_diferente","sem_permissao") &&
           reserve-elapsed-1500 > 1000){
          extra=minOf(1600L,reserve-elapsed-1500)
          // Stop at the first alternate reply. Validate the entire body before exposing bytes.
          val call=client.newCall(Request.Builder().url("$root/alt.ts").build())
          calls.set(call)
          call.timeout().timeout(extra,TimeUnit.MILLISECONDS)
          try{
            call.execute().use { x ->
              val body=x.body
              if(x.code==200 && body.contentLength() in 1..cap.toLong() && x.header("Content-Type")=="video/mp2t"){
                val input=body.byteStream()
                val tmp=ByteArrayOutputStream()
                val buf=ByteArray(16384)
                while(!aborted.get() && fix.epoch==epoch){
                  val len=input.read(buf)
                  if(len<0) break
                  bytesAlt+=len
                  if(bytesAlt>cap) break
                  tmp.write(buf,0,len)
                }
                val data=tmp.toByteArray()
                if(bytesAlt.toLong()==body.contentLength() && hash(data).contentEquals(known) &&
                   fix.epoch==epoch && !aborted.get() && now()-first.get()+1500<reserve)result=data
              }
            }
          }catch(_:IOException){check(f in listOf("durante","truncado","prazo"))}
        }
        cancel?.get(9,TimeUnit.SECONDS)
        val ok=result?.contentEquals(b)==true
        val action=if(ok)"integro" else probe.action(spec,checkNotNull(failure),id.toLong(),1)
        val time=now()-first.get()
        csv.println(listOf(id,kind,f,mode,paths.joinToString("/"),count.get(),alt.get(),bytesAlt,
          result?.size?:0,ok,action,time,reserve,extra,aborted).joinToString(","))
        csv.flush()
        check(count.get() in 1..2 && alt.get() in 0..1)
        check(ok==(f in listOf("saudavel","transitorio") || (mode=="lab" && f=="copia")))
        check(result==null || ok)
        if(!ok)check(action=="fatal_carga")
        if(f in listOf("pausa","expirou","sem_rota","sem_prova","outra_origem","sem_permissao","variante_diferente","curta","backoff"))check(alt.get()==0)
        if(f=="copia" && mode=="lab") File(out,"$kind.ts").writeBytes(checkNotNull(result))
      }
      for(k in listOf("vivo","filme","serie")){
        for(f in listOf("saudavel","transitorio","copia","ausente","cena_errada","sem_rota")){
          for(mode in if(k=="filme")listOf("lab","C25") else listOf("C25","lab"))run(k,f,mode)
        }
        for(f in listOf("sem_prova","pausa","durante","curta","backoff"))run(k,f,"lab")
      }
      for(f in listOf("outra_origem","sem_permissao","variante_diferente","expirou","redirect","limite","recusa","parcial","truncado","oversize","prazo","outro_som"))run("vivo",f,"lab")
      println("cenarios=$id")
    } finally {
      csv.close()
      server.stop(0)
      pool.shutdownNow()
      client.dispatcher.executorService.shutdown()
      client.connectionPool.evictAll()
      fixture.removeUriFixture()
    }
 }
}
