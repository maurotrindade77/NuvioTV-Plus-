@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player
import android.net.Uri
import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.*
import java.io.File
import java.net.InetAddress
import okhttp3.mockwebserver.*
import org.junit.*

class Audit {
    val fixture=PlaybackRedirectTest()
    val versions=listOf("stable","base","dev","C31")
    @Before fun setup()=fixture.installUriFixture()
    @After fun done()=fixture.removeUriFixture()
    private fun factory(v:String, entry:String,raw:Map<String,String>, media:String="HLS",repair:HlsSegmentRepair?=null):DataSource.Factory {
        val http=when(v) {
            "before"->study.before.PlayerPlaybackNetworking.createHttpDataSourceFactory(raw)
            "after"->study.after.PlayerPlaybackNetworking.createHttpDataSourceFactory(raw,sourceUrl=entry)
            "c28"->study.c28.PlayerPlaybackNetworking.createHttpDataSourceFactory(raw,sourceUrl=entry,httpAccess=MediaHttpAccess(MediaHttpPermit(),resource=media))
            "stable"->study.stable.PlayerPlaybackNetworking.createHttpDataSourceFactory(study.stable.sanitizeHeaders(raw))
            "base"->study.base.PlayerPlaybackNetworking.createHttpDataSourceFactory(study.base.sanitizeHeaders(raw))
            "dev"->study.dev.PlayerPlaybackNetworking.createHttpDataSourceFactory(study.dev.sanitizeHeaders(raw))
            else->PlayerPlaybackNetworking.createHttpDataSourceFactory(PlayerMediaSourceFactory.sanitizeHeaders(raw),
                sourceUrl=entry,httpAccess=MediaHttpAccess(MediaHttpPermit(),resource=media),hlsRepair=repair)
        }
        if(media=="progressive" && v=="dev") return study.dev.RedirectPinningDataSource.Factory(http,entry,raw)
        if(media!="HLS") return http
        return when(v){
            "before"->study.before.HlsParameterSetInitDataSource.Factory(http)
            "after"->study.after.HlsParameterSetInitDataSource.Factory(http)
            "c28"->study.c28.HlsParameterSetInitDataSource.Factory(http)
            "stable"->http
            "base"->study.base.HlsParameterSetInitDataSource.Factory(http)
            "dev"->study.dev.HlsParameterSetInitDataSource.Factory(http)
            else->HlsParameterSetInitDataSource.Factory(http)
        }
    }
    private fun read(f:DataSource.Factory,url:String,pos:Long=0,len:Long=-1):Pair<String,String>{
        val ds=f.createDataSource()
        val spec=DataSpec.Builder().setUri(Uri.parse(url)).setPosition(pos).setLength(len).build()
        try{
            ds.open(spec)
            val buffer=ByteArray(1024)
            val stream=java.io.ByteArrayOutputStream()
            while(true){
                val n=ds.read(buffer,0,buffer.size)
                if(n<0)break
                stream.write(buffer,0,n)
                check(stream.size()<=100000)
            }
            return "ok" to stream.toString("UTF-8")
        }catch(e:Exception){
            return (generateSequence<Throwable>(e){it.cause}.filterIsInstance<InvalidResponseCodeException>().firstOrNull()?.responseCode?.toString()
                ?:generateSequence<Throwable>(e){it.cause}.last().javaClass.simpleName) to ""
        }finally{ds.close()}
    }
    private fun server()=MockWebServer().apply{start(InetAddress.getByName("127.0.0.1"),0)}
    @Test fun transport(){
        File("transport.csv").printWriter().use{out->
        out.println("case,reader,media,status,requests,body_ok,referer,origin,custom,cookie,authorization,ua_fallback")
        val ref="https://example.org/"
        for(test in listOf("simple","raiz","raiz307","www","subdominio","caminho","origin","ambos","origin307","privado","local_privado","dash","ua403","ua428","ua404","ua403_custom","unicode","extra_unicode","sem_ref","real404","once","persistent","low","cache","after"))for(v in versions){
            server().use{a->server().use{b->
                val end=if(test in listOf("simple","local_privado","unicode","extra_unicode","once","persistent","low","cache","after")||test.startsWith("ua"))a else b
                val media=if(test=="dash")"DASH" else "HLS"
                val target=end.url("/chunk.ts").toString()
                val url=if(test.endsWith("307")) a.url("/route.ts").toString() else target
                val entry=a.url(if(media=="HLS")"/live.m3u8" else "/manifest.mpd").toString()
                val header=when(test){
                    "subdominio"->"https://player.example.org/"
                    "www"->"https://www.example.org/"
                    "caminho"->ref+"canal"
                    "unicode"->ref+"ação"
                    else->ref
                }
                val raw=when(test){
                    "privado","local_privado"->mapOf("Cookie" to "test=fixture","Authorization" to "Fixture","X-Test" to "synthetic")
                    "origin","origin307"->mapOf("Origin" to ref.dropLast(1))
                    "ambos"->mapOf("Origin" to ref.dropLast(1),"Referer" to ref)
                    "ua403_custom"->mapOf("User-Agent" to "OwnPlayer/1.0")
                    "extra_unicode"->mapOf("X-Test" to "ação")
                    "raiz","raiz307","www","subdominio","caminho","unicode","dash"->mapOf("Referer" to header)
                    else->emptyMap()
                }
                var observed=listOf<Boolean>()
                var seq=0
                val disp=object:Dispatcher(){
                    override fun dispatch(request:RecordedRequest):MockResponse{
                        if(request.path=="/route.ts")return MockResponse().setResponseCode(307).setHeader("Location",target)
                        seq++
                        observed=listOf("Referer","Origin","X-Test","Cookie","Authorization").map{request.getHeader(it)!=null}+
                            (request.getHeader("User-Agent")=="NuvioPlayer/1.0")
                        val code=when{
                            test.startsWith("ua") && !observed.last()->test.substring(2,5).toInt()
                            test in setOf("raiz","raiz307","www","subdominio","caminho","dash") && request.getHeader("Referer")!=header->404
                            test=="unicode" && request.getHeader("Referer")!=ref+"a%C3%A7%C3%A3o"->404
                            test=="sem_ref" && !observed[0]->404
                            test.startsWith("origin") && !observed[1]->404
                            test=="ambos" && (!observed[0]||!observed[1])->404
                            test in listOf("persistent","real404","low","cache","after") || test=="once" && seq==1->404
                            else->200
                        }
                        return MockResponse().setResponseCode(code).setHeader("Cache-Control",if(test=="cache")"max-age=60" else "no-store").apply{
                            if(test=="after") setHeader("Retry-After","3")
                            if(code==200)setBody("fixture")
                        }
                    }
                }
                a.dispatcher=disp;b.dispatcher=disp
                val reserve=if(test=="low")500L else 14636L
                val repair=if(test in listOf("once","persistent","low","cache","after")) HlsSegmentRepair(HlsRepairBudget(),{RepairWindow(RepairSegment(entry,55,0,3003000,url),reserve,reserve,1f,500,20000)},{_,_->}){System.nanoTime()/1000000} else null
                val (status,body)=try{read(factory(v,entry,raw,media,repair),url)}catch(e:Exception){e.javaClass.simpleName to ""}
                repair?.invalidate()
                if(status=="ok")check(body=="fixture")
                out.println(listOf(test,v,media,status,a.requestCount+b.requestCount,body=="fixture").joinToString(",")+","+
                    (if(observed.isEmpty())"NA,NA,NA,NA,NA,NA" else observed.joinToString(",")))
                out.flush()
            }}
        }}
    }
    @Test fun progressive(){
        val payload="ABCDEFGHIJKLMNOPQRSTUVWXYZ012345"
        File("ranges.csv").printWriter().use{out->
        out.println("case,reader,hop_gets,cdn_gets,statuses,correct_body,sequence")
        for (test in listOf("stable","expiring","rate","gone","mismatched","etag","full","same"))for(v in versions){
            server().use{a->server().use{b->
                val entry=a.url("/film.mp4").toString()
                val path=mutableListOf<String>()
                val disp=object:Dispatcher(){
                    override fun dispatch(request:RecordedRequest):MockResponse{
                        val name=request.path!!.removePrefix("/").substringBefore(".")
                        path.add(name)
                        if(name=="film"&&test!="same"){
                            val dest=if(test=="expiring"&&a.requestCount>1)"/new.mp4" else "/old.mp4"
                            return MockResponse().setResponseCode(307).setHeader("Location",b.url(dest))
                        }
                        if(name=="old"&&b.requestCount>1&&test in listOf("expiring","rate","gone")){
                            val code=if(test=="rate")429 else 410
                            return MockResponse().setResponseCode(code).setHeader("Retry-After","45")
                        }
                        val asked=request.getHeader("Range")!!.substringAfter("=").substringBefore("-").toInt()
                        if(test=="full")return MockResponse().setBody(payload).setHeader("Content-Type","video/mp4")
                        val first=if(test=="mismatched" && asked==8)0 else asked
                        return MockResponse().setResponseCode(206).setBody(payload.substring(first,first+8))
                            .setHeader("Content-Range","bytes "+first+"-"+(first+7)+"/32")
                            .setHeader("Content-Type","video/mp4").setHeader("ETag",if(test=="etag"&&asked>0)"\"b\"" else "\"a\"")
                    }
                }
                a.dispatcher=disp;b.dispatcher=disp
                val f=factory(v,entry,emptyMap(),"progressive")
                val results=mutableListOf<String>()
                var valid=true
                for(pos in listOf(0L,8L,16L)){
                    val (status,body)=read(f,entry,pos,8)
                    results+=status
                    if(status!="ok"){valid=false;break}
                    valid=valid&&body==payload.substring(pos.toInt(),pos.toInt()+8)
                }
                out.println(listOf(test,v,a.requestCount,b.requestCount,results.joinToString("|"),valid,path.joinToString("|")).joinToString(","))
            }}
        }}
    }
    @Test fun policies(){
        val ds=DataSpec.Builder().setUri(Uri.parse("http://127.0.0.1/chunk.ts")).build()
        File("policy.csv").printWriter().use {out->
        out.println("status,header,reader,delay1,alternative,autoRetry")
        for (status in listOf(403,404,410,426,428,429,503))for(wait in listOf(false,true)){
            val headers=if(wait) mapOf("Retry-After" to listOf("45")) else emptyMap()
            val e=InvalidResponseCodeException(status,"test",null,headers,ds,byteArrayOf())
            val error=PlaybackException("fixture",e,PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
            val load=LoadErrorInfo(LoadEventInfo(1L,ds,0L),MediaLoadData(C.DATA_TYPE_MEDIA),e,1)
            val policies=listOf(study.stable.policy(),study.base.policy(),study.dev.policy(),PlayerLoadErrorHandlingPolicy())
            val canRetry=listOf(study.stable.isRetryablePlaybackError(error),study.base.isRetryablePlaybackError(error),study.dev.isRetryablePlaybackError(error),isRetryablePlaybackError(error))
            for((index,p) in policies.withIndex()){
                val delay=p.getRetryDelayMsFor(load)
                val other=p.getFallbackSelectionFor(FallbackOptions(1,0,2,0),load)?.type==androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.FALLBACK_TYPE_TRACK
                out.println(listOf(status,wait,versions[index],if(delay==C.TIME_UNSET)"unset" else delay,other,canRetry[index]).joinToString(","))
            }
        }}
    }
    @Test fun tls(){
        val port=System.getenv("LAB_PORT")?.toInt()?:return
        File("tls.csv").printWriter().use {out->
        out.println("case,reader,status,body_ok")
        for (test in listOf("rejeita428","protocolo426"))for(v in versions){
            val host="https://127.0.0.1:"+port
            val (status,body)=read(factory(v,host+"/live.m3u8",emptyMap()),host+"/"+test+"/"+v+".ts")
            out.println(listOf(test,v,status,body=="fixture").joinToString(","))
        }}
    }
    @Test fun switchCdn(){
        val names=versions+listOf("before","after","c28")
        val media=File(System.getenv("MEDIA"))
        val chunks=(0..2).map{File(media,"0000"+it+".ts").readBytes()}
        File("hls.csv").printWriter().use{out->
            out.println("case,reader,playlist,segments_intact,status,origin_gets,cdn_gets,origin_at_cdn,referer_at_cdn,probe_gets")
            for(test in listOf("livre","raiz","origin","subdominio","caminho","redireciona","ausente","mesmo"))for(v in names){
                server().use{a->server().use{b->
                    val entry=a.url("/live.m3u8").toString()
                    val redirect=test=="redireciona"
                    val address=b.url("/2.ts").toString()
                    val urls=listOf(a.url("/0.ts").toString(),a.url("/1.ts").toString(),if(test=="mesmo")a.url("/2.ts").toString() else if(redirect)a.url("/redirect.ts").toString() else address)
                    val m3u="#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:100\n"+urls.joinToString(""){"#EXTINF:3.003,\n"+it+"\n"}
                    val origin="https://example.org"
                    val ref=when(test){"subdominio"->"https://tv.example.org/";"caminho"->origin+"/live";else->origin+"/"}
                    val hdr=mapOf("Origin" to origin,"Referer" to ref)
                    var site=false;var page=false;var probes=0
                    fun dispatcher(cdn:Boolean)=object:Dispatcher(){
                        override fun dispatch(request:RecordedRequest):MockResponse{
                            if(request.getHeader("Range")!=null)probes++
                            val response=MockResponse().setHeader("Cache-Control","no-store")
                            if(request.path=="/live.m3u8")return response.setHeader("Content-Type","application/vnd.apple.mpegurl").setBody(m3u)
                            if(request.path=="/redirect.ts")return response.setResponseCode(307).setHeader("Location",address)
                            val index=request.path!!.substringAfter('/').substringBefore('.').toInt()
                            val ro=request.getHeader("Origin")==origin
                            val rr=request.getHeader("Referer")==ref
                            if(cdn){site=ro;page=rr}
                            val allowed=index!=2||when(test){
                              "livre"->true
                              "origin","redireciona","mesmo"->ro
                              "ausente"->false
                              else->rr
                            }
                            return if(!allowed)response.setResponseCode(404) else response.setHeader("Content-Type","video/mp2t").setBody(okio.Buffer().write(chunks[index]))
                        }
                    }
                    a.dispatcher=dispatcher(false);b.dispatcher=dispatcher(true)
                    val f=factory(v,entry,hdr)
                    val manifest=androidx.media3.exoplayer.upstream.ParsingLoadable.load(f.createDataSource(),
                        androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser(),Uri.parse(entry),C.DATA_TYPE_MANIFEST) as androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
                    check(manifest.segments.map{it.url}==urls)
                    var count=0
                    var status=200
                    for((index,segment)in manifest.segments.withIndex()){
                        val ds=f.createDataSource()
                        try{
                            ds.open(DataSpec.Builder().setUri(Uri.parse(segment.url)).build())
                            val sink=java.io.ByteArrayOutputStream()
                            val buffer=ByteArray(16384)
                            while(true){
                                val n=ds.read(buffer,0,buffer.size)
                                if(n<0)break
                                sink.write(buffer,0,n)
                            }
                            check(sink.toByteArray().contentEquals(chunks[index]))
                            count++
                        }catch(e:InvalidResponseCodeException){status=e.responseCode;break}finally{ds.close()}
                    }
                    check(count>=2)
                    out.println(listOf(test,v,200,count,status,a.requestCount,b.requestCount,site,page,probes).joinToString(","))
                }}
            }
        }
    }
    @Test fun positions(){
        File("windows.csv").printWriter().use{out->
            out.println("old_position,reference,official_stable,official_base,official_beta_dev,C31,decision,margin_ms")
            fun list(first:Int,n:Int,step:Int):androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist {
                val text="#EXTM3U\n#EXT-X-TARGETDURATION:"+(step*3)+"\n#EXT-X-MEDIA-SEQUENCE:"+(first/step)+"\n"+(0 until n).joinToString(""){"#EXTINF:"+(if(step==1)"3.003" else "15.015")+",\n/"+step+"/"+(first+it*step)+".ts\n"}
                return androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser().parse(Uri.parse("https://fixture.invalid/a.m3u8"),text.byteInputStream()) as androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
            }
            fun natural(m:androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist):Long {
                val type=androidx.media3.exoplayer.hls.HlsMediaSource::class.java
                val source=org.objenesis.ObjenesisStd().newInstance(type)
                val offset=type.declaredMethods.single{it.name=="getTargetLiveOffsetUs"}.apply{isAccessible=true}.invoke(null,m,0L) as Long
                val config=androidx.media3.common.MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(offset/1000).build()
                type.getDeclaredField("liveConfiguration").apply{isAccessible=true}.set(source,config)
                return (type.declaredMethods.single{it.name=="getLiveWindowDefaultStartPositionUs"}.apply{isAccessible=true}.invoke(source,m,0L) as Long)/1000
            }
            val a=list(52,20,1)
            val ctor=HlsSourceHandoff::class.java.declaredConstructors.single{it.parameterCount==5}.apply{isAccessible=true}
            for((b,delta) in listOf(list(20,10,5) to 96096,list(44,30,1) to 24024,list(52,20,1) to 0)){
                for(x in listOf(18000L,48050L,48051L,51135L)){
                    val h=ctor.newInstance(x,a,HlsSourceHandoff.followsLive(x,natural(a),a.targetDurationUs,false),false,null) as HlsSourceHandoff
                    val d=h.decide(x,b,natural(b))
                    out.println(listOf(x,x+delta,study.stable.seek(x),study.base.seek(x),study.dev.seek(x),d.target?:natural(b),d.basis,b.durationUs/1000-x-delta).joinToString(","))
                }
            }
        }
    }

    @Test fun destinations(){
        val port=System.getenv("LAB_PORT")!!.toInt()
        val base="https://127.0.0.1:"+port
        File("routes.csv").printWriter().use { out->
            out.println("case,reader,status,body_ok")
            for(test in listOf("plain","origin","referer","sitepath","private","private_same","keep","lang","secure_origin","secure_missing","secure_sub","secure_private"))for(v in versions){
                val headers=when(test){
                    "origin","secure_origin"->mapOf("Origin" to "https://example.org")
                    "secure_sub"->mapOf("Referer" to "https://tv.example.org/")
                    "referer","keep"->mapOf("Referer" to "https://example.org/")
                    "sitepath"->mapOf("Referer" to "https://example.org/path")
                    "private","private_same","secure_private"->mapOf("Cookie" to "test=fixture","Authorization" to "Fixture","X-Test" to "fiction")
                    "lang"->mapOf("Accept-Language" to "pt-BR")
                    else->emptyMap()
                }
                val (status,body)=read(factory(v,base+"/live.m3u8",headers),base+"/routes/"+test+"/"+v)
                out.println(listOf(test,v,status,body=="fixture").joinToString(","))
            }
        }
    }



    @Test fun redirectedVideo(){
        val base="https://127.0.0.1:"+System.getenv("LAB_PORT")
        val media=File(System.getenv("MEDIA"))
        File("live-tls.csv").printWriter().use{out->
            out.println("case,reader,status,intact")
            for(test in listOf("redirect","missing","unavailable","page","privatepage")) for(v in versions) {
                val path="$base/segments/$test/$v/"
                val entry=path+"main.m3u8"
                val site="https://example.org"
                val hdr=mapOf("Referer" to (if(test=="privatepage") "$site/private" else "https://tv.example.org/"),
                    "Authorization" to "fixture","Cookie" to "fixture","X-Test" to "fixture") +
                    if(test=="missing") emptyMap() else mapOf("Origin" to site)
                val f=factory(v,entry,hdr)
                val list=androidx.media3.exoplayer.upstream.ParsingLoadable.load(f.createDataSource(),
                    androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser(),Uri.parse(entry),C.DATA_TYPE_MANIFEST) as androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
                check(list.segments.size==3)
                var count=0
                var status=200
                for ((i,seg) in list.segments.withIndex()){
                    val s=f.createDataSource()
                    try{
                        s.open(DataSpec.Builder().setUri(Uri.parse(seg.url)).build())
                        val buffer=ByteArray(8192)
                        val sink=java.io.ByteArrayOutputStream()
                        while(true){
                            val n=s.read(buffer,0,buffer.size)
                            if(n<0)break
                            sink.write(buffer,0,n)
                        }
                        check(sink.toByteArray().contentEquals(File(media,"0000"+i+".ts").readBytes()))
                        count++
                    } catch(e:InvalidResponseCodeException){status=e.responseCode;break}finally{s.close()}
                }
                check(count>=2)
                out.println("$test,$v,$status,$count")
            }
        }
    }

    @Test fun vodProbe(){
        val media=File(System.getenv("MEDIA"))
        val chunks=(0..2).map{File(media,"0000"+it+".ts").readBytes()}
        File("vod.csv").printWriter().use{out->
          out.println("case,reader,status,intact,gets,probes,sequence")
          for(test in listOf("normal","single","live","limited"))for(v in versions) server().use{a->
            val entry=a.url("/vod.m3u8").toString()
            val urls=(0..2).map{a.url("/"+it+".ts").toString()}
            val m3u="#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:0\n"+urls.joinToString(""){"#EXTINF:3.003,\n"+it+"\n"}+(if(test=="live")"" else "#EXT-X-ENDLIST\n")
            val seq=java.util.concurrent.CopyOnWriteArrayList<String>()
            a.dispatcher=object:Dispatcher(){
              override fun dispatch(request:RecordedRequest):MockResponse {
                val response=MockResponse().setHeader("Cache-Control","no-store")
                if(request.path=="/vod.m3u8"){seq.add("M");return response.setHeader("Content-Type","application/vnd.apple.mpegurl").setBody(m3u)}
                val i=request.path!!.substringAfter('/').substringBefore('.').toInt()
                val probe=request.getHeader("Range")!=null
                val repeat=seq.any { it.endsWith(i.toString()) }
                seq.add((if(probe)"R" else "S")+i)
                if(repeat&&test!="normal")return if(test=="limited")response.setResponseCode(429).setHeader("Retry-After","45") else response.setResponseCode(404)
                val bytes=chunks[i]
                if(probe){
                    check(request.getHeader("Range")=="bytes=0-65535")
                    return response.setHeader("Content-Type","video/mp2t").setResponseCode(206)
                        .setHeader("Content-Range","bytes 0-65535/"+bytes.size).setBody(okio.Buffer().write(bytes,0,65536))
                }
                return response.setHeader("Content-Type","video/mp2t").setBody(okio.Buffer().write(bytes))
              }
            }
            val f=factory(v,entry,emptyMap())
            val parsed=androidx.media3.exoplayer.upstream.ParsingLoadable.load(f.createDataSource(),androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser(),Uri.parse(entry),C.DATA_TYPE_MANIFEST) as androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
            check(parsed.segments.map{it.url}==urls)
            var count=0
            var status=200
            for((index,segment)in parsed.segments.withIndex()){
                val ds=f.createDataSource()
                try{
                    ds.open(DataSpec.Builder().setUri(Uri.parse(segment.url)).build())
                    val sink=java.io.ByteArrayOutputStream()
                    val buffer=ByteArray(16384)
                    while(true){
                        val n=ds.read(buffer,0,buffer.size)
                        if(n<0)break
                        sink.write(buffer,0,n)
                    }
                    check(sink.toByteArray().contentEquals(chunks[index]))
                    count++
                }catch(e:InvalidResponseCodeException){status=e.responseCode;break}finally{ds.close()}
            }
            out.println(listOf(test,v,status,count,a.requestCount,seq.count{it.startsWith("R")},seq.joinToString("|")).joinToString(","))
          }
        }
    }

}
