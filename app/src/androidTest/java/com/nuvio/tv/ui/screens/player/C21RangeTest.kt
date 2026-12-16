@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import android.util.Log
import androidx.media3.datasource.DataSpec
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Test
import java.io.IOException

/** Two reads through the installed media factory. Never send a rejected chunk to the extractor. */
class C21RangeTest {
    @Test fun seekAtEightyPercent() {
        val trial = checkNotNull(InstrumentationRegistry.getArguments().getString("trial"))
        val sample = ByteArray(10000) { (it%251).toByte() }
        for (case in listOf("redirect","wrong","entire","denied","outside","replacement","valid")) {
            MockWebServer().use { server ->
                server.start()
                val entry = server.url("/entry.mp4").toString()
                val factory = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=entry,
                    httpAccess=MediaHttpAccess(MediaHttpPermit()))
                fun read(position: Long): ByteArray {
                    val source = factory.createDataSource()
                    try {
                        source.open(DataSpec.Builder().setUri(entry).setPosition(position).setLength(400).build())
                        val output = ByteArray(400)
                        var offset = 0
                        while (offset<400) {
                            val count = source.read(output,offset,400-offset)
                            if (count <= 0) throw IOException("short response")
                            offset += count
                        }
                        return output
                    } finally { source.close() }
                }
                fun block(first: Int, changed: Boolean = false) = MockResponse().setResponseCode(206)
                    .setHeader("Content-Type","video/mp4").setHeader("ETag",if (changed) "\"B\"" else "\"A\"")
                    .setHeader("Content-Range","bytes $first-${first+399}/10000")
                    .setBody(Buffer().write(if (changed) ByteArray(10000) else sample,first,400))
                server.enqueue(block(0))
                check(read(0).contentEquals(sample.copyOfRange(0,400)))
                if (case == "redirect") server.enqueue(MockResponse().setResponseCode(302).setHeader("Location","/final.mp4"))
                server.enqueue(when (case) {
                    "wrong" -> block(0)
                    "entire" -> MockResponse().setHeader("Content-Type","video/mp4").setBody(Buffer().write(sample))
                    "denied" -> MockResponse().setResponseCode(406)
                    "outside" -> MockResponse().setResponseCode(416).setHeader("Content-Range","bytes */10000")
                    "replacement" -> block(8000,true)
                    else -> block(8000)
                })
                val result = try { read(8000) } catch (_: IOException) { null }
                val correct = result?.contentEquals(sample.copyOfRange(8000,8400)) == true
                Log.i("C18Lab","rangeCase=$case refused=${result==null} correct=$correct requests=${server.requestCount}")
                if (case in listOf("redirect","entire","valid")) check(correct)
                else if (case in listOf("denied","outside") || trial.endsWith("-C"))
                    check(result == null)
            }
        }
    }

    @Test fun crossingWhileLargeChunkStillArrives() {
        // At 512 KiB/s, a seek three MiB into a six MiB chunk will miss the
        // initial three-second read window. Measure the wait for the first bytes.
        for (direct in listOf(false,true)) MockWebServer().use { server ->
            server.start()
            val media = ByteArray(6*1024*1024) { (it%251).toByte() }
            val entry = server.url("/large.mp4").toString()
            val factory = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(
                PlayerPlaybackNetworking.createHttpClient(sourceUrl=entry,
                    httpAccess=MediaHttpAccess(MediaHttpPermit())))
            val source = ParallelRangeDataSource(factory,parallelConnections=2,
                chunkSize=media.size.toLong(),allowContinuationReopen=false)
            fun reply(count: Int) = MockResponse().setResponseCode(206)
                .setHeader("Content-Range","bytes 0-${count-1}/${media.size}")
                .setHeader("Content-Type","video/mp4")
                .setHeader("Accept-Ranges","bytes")
                .setBody(Buffer().write(media,0,count))
            server.enqueue(reply(256*1024))
            server.enqueue(reply(media.size).throttleBody(64*1024,125,java.util.concurrent.TimeUnit.MILLISECONDS))
            val seek = media.size/2
            fun at(n: Int) = DataSpec.Builder().setUri(entry).setPosition(n.toLong()).build()
            try {
                source.open(at(0))
                source.close()
                source.open(at(seek))
                val output = ByteArray(4096)
                val started = android.os.SystemClock.elapsedRealtime()
                val count = if (!direct) source.read(output,0,output.size) else {
                    val data = java.nio.ByteBuffer.allocateDirect(output.size)
                    val n = source.read(data,output.size)
                    data.flip()
                    data.get(output,0,n)
                    n
                }
                val wait = android.os.SystemClock.elapsedRealtime()-started
                check(count>0 && media.copyOfRange(seek,seek+count).contentEquals(output.copyOf(count)))
                Log.i("C18Lab","parallelSeekMs=$wait direct=$direct count=$count requests=${server.requestCount}")
                check(server.requestCount==2)
            } finally {
                source.close()
                ParallelRangeDataSource.releaseRetainedSession()
            }
        }
    }
}
