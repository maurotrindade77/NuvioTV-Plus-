package com.nuvio.tv.ui.screens.player
import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.hls.Probe
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.common.C
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import org.junit.Test
import java.io.*
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.*
import java.util.concurrent.atomic.*
import okhttp3.*

internal fun read(factory: DataSource.Factory, spec:DataSpec):ByteArray {
    val stream=factory.createDataSource()
    try {
        stream.open(spec)
        val out=ByteArrayOutputStream()
        val buf=ByteArray(16384)
        while(true){
            val n=stream.read(buf,0,buf.size)
            if (n<0) return out.toByteArray()
            out.write(buf,0,n)
        }
    } finally { stream.close() }
}
private fun now()=System.nanoTime()/1_000_000
private class Case(val kind:String,val n:Int,val fault:String,val mode:String,val delay:Long=750) {
    val normal=File("media/%05d.ts".format(n)).readBytes()
    val gets=AtomicInteger()
    @Volatile var seen=0L
    val paths=CopyOnWriteArrayList<String>()
    val codes=CopyOnWriteArrayList<Int>()
    val body=CountDownLatch(1)
    val resume=CountDownLatch(1)
    @Volatile var retryAt=0L
    val name="%05d.ts".format(n)
    val live=kind=="live"
    fun serve(ex:com.sun.net.httpserver.HttpExchange){
        ex.use {
            val attempt=gets.incrementAndGet()
            if (attempt==2) retryAt=now()
            paths.add("${ex.requestMethod} ${ex.requestURI} ${ex.requestHeaders.getFirst("Range")}")
            if(attempt==1) seen=now()
            val code=when {
                fault.startsWith("libera") -> if(now()-seen < fault.drop(6).toInt())404 else 200
                fault=="saudavel" -> 200
                fault.startsWith("http") -> fault.drop(4).toInt()
                fault=="persistente" || attempt==1 -> 404
                else -> 200
            }
            codes.add(code)
            ex.responseHeaders.add("Cache-Control",if(fault=="cache")"max-age=120" else "no-store")
            if(fault=="idade") ex.responseHeaders.add("Age","1")
            if(fault=="aguarde" || code==429 || code==503) ex.responseHeaders.add("Retry-After","30")
            if(code!=200) { ex.sendResponseHeaders(code,-1);return }
            val bytes=when(fault){
                "repetido" -> File("media/old-$name").readBytes()
                "pulou" -> File("media/novo-$name").readBytes()
                else -> normal
            }
            ex.responseHeaders.add("Content-Type","video/mp2t")
            ex.sendResponseHeaders(code,bytes.size.toLong())
            try {
                ex.responseBody.use { out ->
                    out.write(bytes,0,188)
                    out.flush()
                    body.countDown()
                    if(fault=="corpo_lento") Thread.sleep(4400)
                    if(fault=="demora") Thread.sleep(1450)
                    if(fault=="durante") check(resume.await(5,TimeUnit.SECONDS))
                    if(fault!="truncado") out.write(bytes,188,bytes.size-188)
                }
            }catch(e:IOException){if(fault !in listOf("durante","corpo_lento","truncado")) throw e}
        }
    }
}
private fun manifest(c:Case,origin:String,change:String=""):HlsMediaPlaylist {
    val start=when(change){"expirou"->c.n+1;"deslizou"->c.n-2;else -> if(c.live)c.n-4 else 0}
    val text=buildString {
        append("#EXTM3U\n#EXT-X-VERSION:6\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:$start\n")
        if(!c.live) append("#EXT-X-PLAYLIST-TYPE:VOD\n")
        if(c.fault=="init") append("#EXT-X-MAP:URI=\"$origin/init.mp4\"\n")
        for(i in start..(if(c.live)c.n+3 else 43)){
            if(i==c.n && c.fault=="gap") append("#EXT-X-GAP\n")
            if(i==c.n && change=="periodo") append("#EXT-X-DISCONTINUITY\n")
            val url=if(i==c.n && change=="nova_url") "$origin/token.ts" else "$origin/%05d.ts".format(i)
            append("#EXTINF:3.003,\n$url\n")
        }
        if(!c.live) append("#EXT-X-ENDLIST\n")
    }
    return HlsPlaylistParser().parse(Uri.parse("$origin/${c.kind}.m3u8"),text.byteInputStream()) as HlsMediaPlaylist
}
class C25Test {
 @Test fun sweep() {
    val fixture=PlaybackRedirectTest()
    fixture.installUriFixture()
    val pool=Executors.newCachedThreadPool()
    val a=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
    val current=AtomicReference<Case>()
    a.executor=pool
    a.createContext("/"){current.get().serve(it)}
    a.start()
    val out=File("results")
    val fp=File(out,"http.csv").printWriter()
    fp.println("id,midia,n,caso,politica,http,gets,ate_get2_ms,ms,resultado,igual,arquivo,bytes,relato")
    try {
        val origin="http://127.0.0.1:${a.address.port}"
        val url="$origin/index.m3u8"
        val master=androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(url)
        val probe=Probe(PlayerLoadErrorHandlingPolicy())
        var id=0L
        fun run(c:Case){
            ++id
            current.set(c)
            val segment="$origin/${c.name}"
            fun view(change:String="")=androidx.media3.exoplayer.hls.HlsManifest::class.java.declaredConstructors.single()
               .apply{isAccessible=true}.newInstance(master,manifest(c,origin,change)) as androidx.media3.exoplayer.hls.HlsManifest
            val live=AtomicReference(view())
            val scheduled=CountDownLatch(1)
            val trace=CopyOnWriteArrayList<String>()
            val fix=HlsSegmentRepair(HlsRepairBudget(),{ key ->
                live.get().repairSegment(key)?.let { k -> RepairWindow(k,if(c.fault=="curto")136 else 14636,14636,1f,500,22000) }
            },{ reason,t ->
                trace.add("$reason=$t")
                if(reason=="scheduled") scheduled.countDown()
            },::now)
            val base=PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=url,hlsRepair=if(c.mode=="C25")fix else null)
            val ds=HlsParameterSetInitDataSource.Factory(base).createDataSource()
            val spec=DataSpec.Builder().setUri(Uri.parse(segment)).build()
            val cancel=when(c.fault){
                "durante" -> pool.submit {check(c.body.await(5,TimeUnit.SECONDS));Thread.sleep(60);fix.invalidate();c.resume.countDown()}
                "pausa","pausa_volta","busca","perfil","saida","revogacao","troca" -> pool.submit {
                    check(scheduled.await(5,TimeUnit.SECONDS))
                    Thread.sleep(c.delay)
                    fix.invalidate()
                    if(c.fault=="pausa_volta")fix.invalidate()
                }
                "expirou","nova_url","periodo","deslizou" -> pool.submit {
                    check(scheduled.await(5,TimeUnit.SECONDS))
                    live.set(view(c.fault))
                    fix.playlistChanged(live.get())
                }
                else -> null
            }
            val buffer=ByteArrayOutputStream()
            var bytes:ByteArray?=null
            val result=try {
                ds.open(spec)
                val tmp=ByteArray(16384)
                while(true){
                    val n=ds.read(tmp,0,tmp.size)
                    if(n<0)break
                    buffer.write(tmp,0,n)
                }
                bytes=buffer.toByteArray()
                "completo"
            }catch(f:IOException){
                check(f is InvalidResponseCodeException && f.responseCode==404){ f }
                probe.action(spec,f,id,1)
            }finally{ds.close();cancel?.get(6,TimeUnit.SECONDS)}
            val same=bytes?.contentEquals(c.normal)
            val name=bytes?.let{File(out,"$id.ts").apply{writeBytes(it)}.name}
            fp.println(listOf(id,c.kind,c.n,c.fault,c.mode,c.codes.joinToString("/"),c.gets.get(),
                if(c.retryAt>0)c.retryAt-c.seen else null,now()-c.seen,result,same,name,buffer.size(),trace.joinToString("/")).joinToString(","){it?.toString()?:""})
            fp.flush()
            check(c.paths.toSet().size==1 && c.gets.get() in 1..2)
            check(if(bytes==null) result=="fatal_carga" else result=="completo")
            when {
                c.fault=="saudavel"->check(same==true && c.gets.get()==1)
                c.mode=="C24" ->check(bytes==null && c.gets.get()==1)
                c.fault in listOf("transitorio","deslizou","demora") ->check(same==true && c.gets.get()==2)
                c.fault in listOf("pulou","repetido")->check(same==false && c.gets.get()==2)
                c.fault in listOf("durante","corpo_lento","persistente","truncado")->check(bytes==null && c.gets.get()==2)
                else ->check(bytes==null && c.gets.get()==1)
            }
        }
        for(k in listOf("live","filme","serie")) for(n in listOf(23,39)){
            for(f in listOf("saudavel","transitorio","persistente"))
                for(m in (if(n==23)listOf("C24","C25") else listOf("C25","C24"))) run(Case(k,n,f,m))
            for(f in listOf("pulou","repetido"))run(Case(k,n,f,"C25"))
        }
        for(k in listOf("live","filme","serie")){
            for(f in listOf("pausa","pausa_volta","busca","perfil","saida","revogacao","troca"))
                run(Case(k,23,f,"C25",when(k){"live"->40L;"filme"->250L;else->600L}))
            for(f in listOf("durante","curto","cache","idade","aguarde","gap","init"))
                run(Case(k,23,f,"C25"))
        }
        for(f in listOf("expirou","nova_url","periodo","deslizou","truncado","demora","corpo_lento"))
            run(Case("live",23,f,"C25"))
        println("cases=$id")
    } finally {fp.close();a.stop(0);pool.shutdownNow();fixture.removeUriFixture()}
 }
}
