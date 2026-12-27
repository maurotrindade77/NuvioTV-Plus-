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
fun main(args: Array<String>) {
    val clips = (52..71).associateWith { File(args[0], "Midia/"+it.toString().padStart(5,'0')+".ts").readBytes() }
    val bytes = (55..59).map { clips.getValue(it) }.reduce(ByteArray::plus)
    val part = HlsLiveOverlap.Part(RepairSegment("old",11,0,15015000),bytes.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(bytes),TsVideoClock.first(bytes))
    val from = HlsSceneAudit.Origin(part,6411000,null)
    val list = buildString {
        append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:52\n")
        for (n in 52..71) append("#EXTINF:3.003,\n$n.ts\n")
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
    println("case,status,eligible,calls,server,elapsed_ms,bytes")
    try {
        val modes = listOf("off","cold","warm","warm2","warm3","duplicate","mutable","redirect","unauthorized",
            "retry","private","range200","cancel","slow","warm4")
        for (mode in modes) {
            val count = AtomicInteger()
            val errors = AtomicInteger()
            val path = "/$mode/"
            val url = "https://127.0.0.1:${server.address.port}${path}index.m3u8".toHttpUrl()
            val probe = HlsSceneProbe(url,client,::clock)
            server.createContext(path) { x ->
                x.use {
                    count.incrementAndGet()
                    val req = x.requestHeaders
                    if (req.containsKey("Cookie") || req.containsKey("Authorization") ||
                        x.requestMethod != "GET" || req.getFirst("Accept-Encoding") != "identity") errors.incrementAndGet()
                    val file = x.requestURI.path.removePrefix(path)
                    val prefix = req.getFirst("Range")=="bytes=0-1503"
                    val seq = file.substringBefore('.').toIntOrNull()
                    val raw = if (seq==null) list else clips.getValue(if (mode=="duplicate" && seq in 60..64) seq-5 else seq)
                    val code = when {
                        mode=="redirect" -> 302
                        mode=="unauthorized" -> 401
                        mode=="retry" -> 503
                        prefix && mode!="range200" -> 206
                        else -> 200
                    }
                    val data = if (code==206) raw.copyOf(1504) else raw
                    val h = x.responseHeaders
                    if (code==206) h.set("Content-Range","bytes 0-1503/${raw.size}")
                    if (code==302) h.set("Location",url.toString())
                    if (code==503) h.set("Retry-After","0")
                    h.set("Cache-Control",when(mode) {
                        "mutable" -> "public"
                        "private" -> "no-store"
                        else -> "public, immutable"
                    })
                    try {
                        if (mode=="cancel" && prefix) probe.cancel()
                        if (mode=="slow") Thread.sleep(600)
                        x.sendResponseHeaders(code,data.size.toLong())
                        x.responseBody.write(data)
                    } catch (_: IOException) { /* peer may abort the request */ }
                }
            }
            if (mode=="off") {
                println("off,SKIPPED,false,0,0,0,0")
                continue
            }
            val result = probe.run(from)
            val time = clock()-probe.started
            val eligible = result.evidence != null && probe.immutable
            println("$mode,${result.status},$eligible,${probe.requests},${count.get()},$time,${probe.bytes}")
            check(errors.get()==0 && count.get()<=probe.requests && probe.requests<=12 && probe.bytes<=2097152)
            if (mode=="cold" || mode.startsWith("warm")) check(eligible || !probe.active()) else check(!eligible)
            if (eligible) {
                val p = checkNotNull(probe.publication)
                val ev = checkNotNull(result.evidence)
                check(ev.current(p,from) && ev.group==3..7 && ev.safe(p,from.offsetUs))
                check(probe.bytes==1260916+list.size)
            }
            if (mode in setOf("redirect","unauthorized","private","retry")) check(count.get()==1 && probe.bytes==0)
            if (mode=="range200" || mode=="cancel") check(probe.bytes==list.size && count.get()==2)
            if (mode=="duplicate") check(result.status==HlsSceneAudit.Status.AMBIGUOUS)
        }
    } finally {
        server.stop(0)
        pool.shutdownNow()
        client.connectionPool.evictAll()
    }
}
