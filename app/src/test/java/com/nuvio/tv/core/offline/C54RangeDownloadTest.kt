package com.nuvio.tv.core.offline

import java.io.DataInputStream
import java.util.concurrent.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class C54RangeDownloadTest {
    private val block = 64 * 1024
    private val media = ByteArray(2 * block + 19) { (it % 251).toByte() }
    private val tag = "\"vod-1\""
    private val url = "https://media.invalid/vod"

    @Test fun cappedServerNeedsOnlyOneGetPerSliceAndNoProbe() {
        MockWebServer().use { server ->
            val starts = listOf(0, block, block * 2)
            for (start in starts) {
                val end = minOf(media.size, start + block)
                val total = if (start == 0) media.size.toString() else "*"
                val bytes = Buffer().write(media, start, end - start)
                server.enqueue(MockResponse().setResponseCode(206)
                    .setHeader("ETag", tag)
                    .setHeader("Content-Range", "bytes $start-${end - 1}/$total")
                    .apply { if (start == 0) setBody(bytes) else setChunkedBody(bytes, 4093) })
            }
            val client = OkHttpClient.Builder().retryOnConnectionFailure(false).build()
            val first = Request.Builder().url(server.url("/vod")).build()
            val control = DownloadControl()
            client.newCall(first).execute().use { response ->
                DownloadInput(response, control, {}) { client.newCall(it).execute() }.use { input ->
                    assertEquals(media.size.toLong(), input.total)
                    assertArrayEquals(media, input.readBytes())
                }
            }
            assertEquals(0, control.resumptions)
            assertEquals(starts.size, server.requestCount)
            for (start in starts) {
                val request = server.takeRequest()
                assertEquals("GET", request.method)
                assertEquals("/vod", request.path)
                assertEquals(if (start == 0) null else "bytes=$start-", request.getHeader("Range"))
                assertEquals(if (start == 0) null else tag, request.getHeader("If-Range"))
                if (start > 0) assertEquals("identity", request.getHeader("Accept-Encoding"))
            }
        }
    }

    private fun reply(start: Int = 0, end: Int = media.size, bytes: Int = end - start,
                      change: Response.Builder.() -> Unit = {}): Response {
        val body = object : ResponseBody() {
            private val data = Buffer().write(media.copyOfRange(start, end).copyOf(bytes))
            override fun contentType() = null
            override fun contentLength() = -1L
            override fun source() = data
        }
        return Response.Builder().request(Request.Builder().url(url).build())
            .protocol(Protocol.HTTP_1_1).message("fixture").code(206)
            .header("Content-Range", "bytes $start-${end - 1}/${media.size}")
            .header("ETag", tag).body(body).apply(change).build()
    }

    private fun transfer(first: Response, total: Long = media.size.toLong(),
                         open: (Request) -> Response = { error("Unexpected request") }) = first.use {
        DownloadInput(it, DownloadControl(), {}, open).use { input ->
            assertEquals(total, input.total)
            input.readBytes()
        }
    }

    @Test fun completeSingleRangeNeedsNoValidatorOrFileExtension() {
        assertArrayEquals(media, transfer(reply { removeHeader("ETag") }))
    }

    @Test fun fullChunkedResponseWithUnknownLengthNeedsNoProbe() {
        val full = reply { code(200).removeHeader("Content-Range").header("Content-Type", "audio/mp4") }
        assertArrayEquals(media, transfer(full, -1))
    }

    private fun rejected(block: () -> Unit) {
        assertEquals(SaveIssue.CHANGED, assertThrows(SaveFailure::class.java) { block() }.issue)
    }

    @Test fun rejectAmbiguousBoundsBeforeAskingForMore() {
        for (range in listOf("bytes 1-65535/${media.size}", "bytes 0-65535/*",
            "bytes 0-65535/65535", "bytes 0-65535/9223372036854775808", "items 0-65535/200000")) {
            rejected { transfer(reply(end = block) { header("Content-Range", range) }) }
        }
        rejected { transfer(reply(end = block) { removeHeader("Content-Range") }) }
        rejected { transfer(reply(end = block) { addHeader("Content-Range", "bytes 0-65535/200000") }) }
        rejected { transfer(reply(end = block) { header("Content-Length", "65535") }) }
        rejected { transfer(reply(end = block) { addHeader("Content-Length", "65536").addHeader("Content-Length", "65536") }) }
        rejected { transfer(reply(end = block) { header("Content-Length", "65536").header("Transfer-Encoding", "chunked") }) }
        rejected { transfer(reply { code(200) }) }
    }

    @Test fun smallOrUnconfirmedSlicesNeverAmplifyRequests() {
        rejected { transfer(reply(end = block - 1)) }
        rejected { transfer(reply(end = block) { removeHeader("ETag") }) }
        rejected { transfer(reply(end = block) { header("ETag", "W/$tag") }) }
        rejected { transfer(reply(end = block) { addHeader("ETag", tag) }) }
    }

    @Test fun requireExactBodyEvenWithoutContentLength() {
        for (delta in listOf(-1, 1)) {
            rejected { transfer(reply(end = block, bytes = block + delta)) }
            rejected {
                transfer(reply(end = block)) { reply(start = block, bytes = media.size - block + delta) }
            }
        }
    }

    @Test fun continuationsMustBeContiguousAndBelongToSameResource() {
        fun reject(change: Response.Builder.() -> Unit) = rejected {
            transfer(reply(end = block)) { reply(start = block, change = change) }
        }
        reject { code(200).removeHeader("Content-Range") }
        reject { request(Request.Builder().url("https://elsewhere.invalid/vod").build()) }
        reject { header("ETag", "\"vod-2\"") }
        reject { removeHeader("ETag") }
        reject { header("Content-Range", "bytes $block-${media.lastIndex}/${media.size + 1}") }
        reject { header("Content-Encoding", "gzip").addHeader("Content-Encoding", "identity") }
        reject { header("Content-Type", "multipart/byteranges") }
        reject { header("Content-Type", "application/vnd.apple.mpegurl") }
        for (start in listOf(block - 1, block + 1)) {
            rejected { transfer(reply(end = block)) { reply(start = start) } }
        }
    }

    @Test fun profileChangePreventsTheNextAutomaticRequest() {
        var current = true
        DownloadInput(reply(end = block), DownloadControl(), {
            if (!current) throw CancellationException()
        }) { error("Profile changed") }.use { input ->
            DataInputStream(input).readFully(ByteArray(block))
            current = false
            assertThrows(CancellationException::class.java) { input.read() }
        }
    }
}
