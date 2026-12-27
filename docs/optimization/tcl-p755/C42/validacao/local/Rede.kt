package com.nuvio.tv.ui.screens.player

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.security.KeyStore
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/** Only a loopback TLS server, with a disposable localhost certificate. No Android permissions. */
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import okhttp3.Request

fun main(args:Array<String>) {
    val clips=(0..119).map { File(args[0],"Midia/"+it.toString().padStart(5,'0')+".ts").readBytes() }
    fun list(first:Int)=buildString {
        append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:$first\n")
        for(n in first until first+20) append("#EXTINF:3.003,\n$n.ts\n")
    }.toByteArray()
    val key = KeyStore.getInstance("PKCS12")
    val pw = "localhost".toCharArray()
    File(args[1]).inputStream().use { key.load(it,pw) }
    val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(key,pw) }
    val tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(key) }
    val ctx = SSLContext.getInstance("TLS").apply { init(km.keyManagers,tm.trustManagers,null) }
    val server = HttpsServer.create(InetSocketAddress("127.0.0.1",0),0)
    server.httpsConfigurator = HttpsConfigurator(ctx)
    val pool = Executors.newFixedThreadPool(3)
    server.executor = pool
    server.start()
    val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
        .sslSocketFactory(ctx.socketFactory,tm.trustManagers.single() as X509TrustManager).build()
    fun clock() = System.nanoTime()/1000000L
    println("mode,round,case,get_delay,review_ms,review_calls,review_bytes,loader_ms,loader_calls,loader_bytes,total_ms,status,target,expected")
    try {
        for (mode in listOf("cold","direct","master","publication","multi","other-origin","query","loop","late","insufficient","mutable","corrupt")) {
            for (row in File(args[2]).readLines().drop(1).filter { it.startsWith("C40,") }) {
                val cols=row.split(',')
                val lot=cols[1]
                val route=cols[2]
                val k=cols[3].toInt()
                val first=cols[4].toInt()
                val off=cols[5].toLong()
                val expected=cols[6].toLong()
                val shift=mode=="publication"
                val delay=if(shift) cols[10].toLong() else 0L
                val initial=if(shift) cols[17].toInt() else first
                val group=clips.subList(k,k+5).reduce(ByteArray::plus)
                val part=HlsLiveOverlap.Part(RepairSegment("old",11,0,15015000),group.size.toLong(),
                    MessageDigest.getInstance("SHA-256").digest(group),TsVideoClock.first(group))
                val from=HlsSceneAudit.Origin(part,off*1000,null)
                val path="/$mode-$lot-$route/"
                val url="https://127.0.0.1:${server.address.port}${path}a.m3u8".toHttpUrl()
                val wrapper=mode in listOf("master","multi","other-origin","query","loop","publication")
                val playlistUrl=if(wrapper) checkNotNull(url.resolve("only.m3u8")) else url
                val targetPath=when(mode) {
                    "other-origin" -> "https://other.invalid/only.m3u8"
                    "query" -> "only.m3u8?test=1"
                    "loop" -> "a.m3u8"
                    else -> "only.m3u8"
                }
                val header="#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1500000\n$targetPath\n"
                val master=(header+if(mode=="multi") "#EXT-X-STREAM-INF:BANDWIDTH=800000\nlow.m3u8\n" else "").toByteArray()
                val hits=AtomicInteger()
                val opened=java.util.concurrent.atomic.AtomicBoolean(false)
                server.createContext(path) { x ->
                    x.use {
                        val prefix=x.requestHeaders.getFirst("Range")=="bytes=0-1503"
                        val n=x.requestURI.path.removePrefix(path).substringBefore('.').toIntOrNull()
                        hits.incrementAndGet()
                        val raw=if(wrapper && x.requestURI.path.endsWith("/a.m3u8")) master
                          else if(n==null) list(if(opened.get()) first else initial)
                          else if(opened.get() && mode=="corrupt" && n==k+3) clips[n].clone().also{it[20017]++} else clips[n]
                        val data=if(prefix) raw.copyOf(1504) else raw
                        if(prefix) x.responseHeaders.set("Content-Range","bytes 0-1503/${raw.size}")
                        x.responseHeaders.set("Cache-Control",if(n==null || mode=="mutable") "public" else "public, immutable")
                        try {
                            x.sendResponseHeaders(if(prefix) 206 else 200,data.size.toLong())
                            x.responseBody.write(data)
                        } catch(_:IOException) { }
                    }
                }
                if(mode=="cold") client.connectionPool.evictAll()
                val probe=HlsSceneProbe(url,client,::clock)
                val review=probe.run(from)
                val elapsed=clock()-probe.started
                val ev=review.evidence
                var calls=0
                var bytes=0
                fun load(resource:String):ByteArray {
                    calls++
                    val req=Request.Builder().url(resource).header("Accept-Encoding","identity").build()
                    return client.newCall(req).execute().use{ response->
                        check(response.code==200)
                        response.body.bytes().also { bytes+=it.size }
                    }
                }
                var target:Long?=null
                var state=review.status.name
                var loadTime=0L
                val denied=mode in listOf("multi","other-origin","query","loop")
                if(denied) check(ev==null && probe.requests==1 && hits.get()==1)
                if(mode=="late") Thread.sleep(1620L)
                if(mode=="insufficient") Thread.sleep(805L)
                if(ev!=null && !probe.immutable) state="KEEP_MUTABLE"
                if(ev!=null && probe.immutable && !HlsSceneProbe.canCommit(probe.started+1600,clock()))
                    state="KEEP_TIME"
                if(ev!=null && probe.immutable && HlsSceneProbe.canCommit(probe.started+1600,clock())) {
                    opened.set(true)
                    val click=clock()
                    val playlist=HlsPlaylistParser().parse(android.net.Uri.parse(playlistUrl.toString()),load(playlistUrl.toString()).inputStream()) as HlsMediaPlaylist
                    val group = ev.revalidate(playlist,from)
                    if (group == null) state="STALE" else {
                        Thread.sleep((delay-(clock()-click)).coerceAtLeast(0L))
                        val run=HlsReverseOverlap(part,from.offsetUs,null,::clock)
                        run.manualStart=HlsProofStart()
                        run.suggest(ev,probe.started+1600)
                        val t0=clock()
                        val firstUs=run.firstReadUs(playlist)
                        if (firstUs!=null) {
                            check(firstUs==playlist.segments[group.first].relativeStartTimeUs)
                            check(group.first+first==k)
                            for(i in group) {
                                if(clock()>=probe.started+1600) break
                                val id=HlsLiveOverlap.identity(playlist,i)
                                val b=load(id.resource)
                                val body=run.begin(playlist,id,b.size.toLong(),{true},{}) ?: break
                                body.update(b,0,b.size)
                                body.complete()
                            }
                            val accepted=run.resolveUs(playlist,51051000L)
                            if (run.admission=="CONFIRMED") {
                                target=checkNotNull(accepted)/1000
                                check(run.rebased==(initial!=first))
                            } else check(accepted==51051000L)
                            check(run.resolveUs(playlist,51051000L)==null)
                        }
                        loadTime=clock()-t0
                        state=run.admission
                    }
                }
                if(denied || mode in listOf("late","insufficient","mutable")) check(calls==0 && !opened.get())
                check(target==null || target==expected && mode!="corrupt")
                check(probe.requests<=12 && probe.bytes<=2097152 && calls<=6)
                println("$mode,$lot,$route,$delay,$elapsed,${probe.requests},${probe.bytes},$loadTime,$calls,$bytes,${clock()-probe.started},$state,${target?:""},$expected")
            }
        }
    } finally {
        server.stop(0)
        pool.shutdownNow()
        client.connectionPool.evictAll()
    }
}
