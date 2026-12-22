@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.datasource.DataSpec
import java.io.File
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import org.junit.Test

class AV {
    @Test fun openingAtSecondTs() {
        val fixture = PlaybackRedirectTest()
        fixture.installUriFixture()
        try {
            val first = File("first.ts").readBytes()
            val intact = File("second.ts").readBytes()
            val missing = File("stripped.ts").readBytes()
            val clean = checkNotNull(HlsParameterSetInit.scanSegmentHead(first))
            val damaged = checkNotNull(HlsParameterSetInit.scanSegmentHead(missing))
            check(clean.hasParameterSets && !damaged.hasParameterSets && damaged.reachedFirstSlice)
            check(clean.videoPid == damaged.videoPid)
            for (seek in listOf(false,true)) for (repair in listOf(false,true)) MockWebServer().use { server ->
                val manifest = "#EXTM3U\n#EXT-X-TARGETDURATION:3\n#EXTINF:3.003,\na.ts\n#EXTINF:3.003,\nb.ts\n#EXT-X-ENDLIST\n"
                val url = server.url("/m.m3u8").toString()
                val http = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=url)
                val f = HlsParameterSetInitDataSource.Factory(http)
                fun load(name: String): ByteArray {
                    val source = f.createDataSource()
                    try {
                        val len = source.open(DataSpec.Builder().setUri(Uri.parse(server.url("/$name").toString())).build())
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(1453)
                        while (true) {
                            val size = source.read(buffer,0,buffer.size)
                            if (size < 0) break
                            out.write(buffer,0,size)
                        }
                        check(len == out.size().toLong())
                        return out.toByteArray()
                    } finally { source.close() }
                }
                fun reply(content: ByteArray) = MockResponse().setHeader("Content-Type","video/mp2t").setBody(Buffer().write(content))
                server.enqueue(MockResponse().setBody(manifest))
                check(load("m.m3u8").contentEquals(manifest.toByteArray()))
                if (!seek) {
                    server.enqueue(reply(first))
                    check(load("a.ts").contentEquals(first))
                }
                server.enqueue(reply(if (repair) missing else intact))
                if (repair && seek) server.enqueue(reply(first.copyOfRange(0,65536))
                    .setHeader("Content-Range","bytes 0-65535/"+first.size).setResponseCode(206))
                val result = load("b.ts")
                if (repair) check(result.contentEquals(checkNotNull(HlsParameterSetInit.buildInitSegment(clean)) + missing))
                else check(result.contentEquals(intact))
                check(server.requestCount == if (seek && !repair) 2 else 3)
                File("out-$seek-$repair.ts").writeBytes(result)
                println("seek=$seek repair=$repair requests="+server.requestCount+" size="+result.size)
            }
        } finally { fixture.removeUriFixture() }
    }
}
