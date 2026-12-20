package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.Request
import org.junit.Test
import org.junit.Assert.*

class C23ParityTest {
    @Test fun sameRequests() {
        val seen = CopyOnWriteArrayList<String>()
        fun server() = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val a = server()
        val b = server()
        val origin = "http://127.0.0.1:${a.address.port}"
        val other = "http://127.0.0.1:${b.address.port}"
        for (srv in listOf(a,b)) {
            srv.createContext("/") { ex ->
                val path = ex.requestURI.path
                val ref = ex.requestHeaders.getFirst("Referer")=="https://fixture.invalid/"
                val pub = ex.requestHeaders.getFirst("Accept-Language")=="pt-BR"
                val ua = ex.requestHeaders.getFirst("User-Agent")
                val range = ex.requestHeaders.getFirst("Range")
                val code = when(path) {
                    "/same" -> { ex.responseHeaders.add("Location", "$origin/barrier.ts"); 302 }
                    "/cross" -> { ex.responseHeaders.add("Location", "$other/barrier.ts"); 302 }
                    "/open" -> { ex.responseHeaders.add("Location", "$other/pass.ts"); 307 }
                    "/missing.ts","/missing.m3u8" -> 404
                    "/barrier.ts","/barrier.m3u8" -> if(ref) 200 else 404
                    "/ua.ts" -> if (ua?.startsWith("Mozilla/")==true) 428 else 200
                    "/vod.mp4" -> if(range=="bytes=342-") {ex.responseHeaders.add("Content-Range","bytes 342-343/344");206} else 416
                    else -> 200
                }
                seen.add("$path=$code:ref=$ref:public=$pub")
                ex.sendResponseHeaders(code, 2)
                ex.responseBody.use { it.write("ok".toByteArray()) }
                ex.close()
            }
            srv.start()
        }
        try {
            val headers = mapOf("Referer" to "https://fixture.invalid/", "Accept-Language" to "pt-BR")
            val src = "$origin/index.m3u8"
            val client = PlayerPlaybackNetworking.createHttpClient(headers, sourceUrl=src)
            val otherRef = 404
            val checks = listOf(
                "$origin/barrier.m3u8" to 200, "$origin/barrier.ts" to 200,
                "$origin/same" to 200, "$origin/cross" to otherRef,
                "$other/barrier.m3u8" to otherRef, "$other/barrier.ts" to otherRef,
                "$origin/open" to 200, "$other/pass.ts" to 200,
                "$origin/missing.m3u8" to 404, "$origin/missing.ts" to 404,
                "$other/vod.mp4" to 206, "$origin/ua.ts" to 428
            )
            for ((idx,item) in checks.withIndex()) {
                val (url,expected)=item
                seen.clear()
                val req = Request.Builder().url(url).header("User-Agent","Mozilla/5.0")
                if (url.endsWith("mp4")) req.header("Range","bytes=342-")
                client.newCall(req.build()).execute().use { res ->
                    println("PARITY,${idx+1},${res.code},${seen.joinToString(" ")}")
                    assertEquals(url,expected,res.code)
                    assertTrue(seen.all { it.endsWith("public=true") })
                }
            }
            assertTrue(isPermanentHttpStatus(404))
            assertTrue(shouldPreferAlternativeHlsTrack(404,C.DATA_TYPE_MEDIA,true))
            assertFalse(shouldPreferAlternativeHlsTrack(404,C.DATA_TYPE_MEDIA,false))
            assertFalse(shouldPreferAlternativeHlsTrack(404,C.DATA_TYPE_MANIFEST,true))
        } finally { a.stop(0);b.stop(0) }
    }
}
