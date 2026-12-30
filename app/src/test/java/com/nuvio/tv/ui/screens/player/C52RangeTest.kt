package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.nuvio.tv.core.util.findCause
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList

class C52RangeTest {
    private val server = MockWebServer()
    private val media = ByteArray(470_071) { (it % 251).toByte() }
    private val requested = CopyOnWriteArrayList<String>()
    private lateinit var entry: String
    private lateinit var uri: Uri

    private fun mockUri(value: String): Uri = mockk(relaxed = true) {
        every { this@mockk.toString() } returns value
        every { host } returns "127.0.0.1"
        every { path } returns "/test.mp4"
        every { getQueryParameter(any()) } returns null
    }

    @Before fun setUp() {
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } answers { mockUri(firstArg()) }
        server.start()
        entry = server.url("/test.mp4").toString()
        uri = mockUri(entry)
    }

    @After fun tearDown() {
        ParallelRangeDataSource.releaseRetainedSession()
        server.shutdown()
        unmockkStatic(Uri::class)
    }

    private fun source(change: Boolean = false, ignoreRanges: Boolean = false): ParallelRangeDataSource {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val range = request.getHeader("Range")
                requested += range ?: "none"
                if (range == null || ignoreRanges) return MockResponse()
                    .setHeader("Accept-Ranges", "bytes").setBody(Buffer().write(media))
                val (first, last) = range.removePrefix("bytes=").split("-")
                val start = first.toInt()
                val end = minOf(media.lastIndex, last.toIntOrNull() ?: media.lastIndex)
                return MockResponse().setResponseCode(206)
                    .setHeader("ETag", if (change && start > 0) "\"v2\"" else "\"v1\"")
                    .setHeader("Content-Range","bytes $start-$end/${media.size}")
                    .setBody(Buffer().write(media,start,end - start + 1))
            }
        }
        val client = OkHttpClient.Builder().addInterceptor(ProgressiveRangeCheck(entry.toHttpUrl())).build()
        return ParallelRangeDataSource(OkHttpDataSource.Factory(client), parallelConnections = 2, chunkSize = 524288)
    }

    private fun spec(start: Long = 0, length: Long = -1L) =
        DataSpec.Builder().setUri(uri).setPosition(start).setLength(length).build()

    private fun read(ds: ParallelRangeDataSource, count: Int, direct: Boolean): ByteArray {
        val bytes = ByteArray(count)
        var offset = 0
        val target = ByteBuffer.allocateDirect(17001)
        while (offset < count) {
            val wanted = minOf(target.capacity(), count - offset)
            val got = if (direct) {
                target.clear()
                ds.read(target, wanted).also { if (it > 0) { target.flip(); target.get(bytes, offset, it) } }
            } else ds.read(bytes, offset, wanted)
            assertTrue("no progress at $offset", got > 0)
            offset += got
        }
        assertEquals(C.RESULT_END_OF_INPUT, ds.read(bytes,0,1))
        return bytes
    }

    private fun verifyPrefix(direct: Boolean) {
        val ds = source()
        try {
            assertEquals(media.size.toLong(), ds.open(spec()))
            assertArrayEquals(media,read(ds,media.size,direct))
            assertEquals(listOf("bytes=0-262143", "bytes=262144-470070"), requested.toList())
        } finally { ds.close() }
    }

    @Test fun nativeReadUsesDisjointRanges() { verifyPrefix(true) }
    @Test fun arrayReadUsesDisjointRanges() { verifyPrefix(false) }

    @Test fun shortSniffDoesNotTruncateFutureOpensOrPrefetchAnExtraChunk() {
        val ds = source()
        try {
            assertEquals(128L, ds.open(spec(length = 128)))
            assertArrayEquals(media.copyOf(128),read(ds,128,false))
            ds.close()
            assertEquals(media.size - 128L, ds.open(spec(start = 128)))
            assertArrayEquals(media.copyOfRange(128,media.size),read(ds,media.size - 128,true))
            assertEquals(listOf("bytes=0-127", "bytes=128-470070"), requested.toList())
        } finally { ds.close() }
    }

    @Test fun serverAdvertisingButIgnoringRangesUsesOnlyOneSequentialFallback() {
        val ds = source(ignoreRanges = true)
        try {
            assertEquals(media.size.toLong(),ds.open(spec()))
            assertArrayEquals(media,read(ds,media.size,true))
            assertEquals(listOf("bytes=0-262143","none"),requested.toList())
        } finally { ds.close() }
    }

    @Test fun changedRepresentationStopsBeforeSecondPartAndSkipsBlindRetry() {
        val ds = source(change = true)
        try {
            ds.open(spec())
            val e = assertThrows(IOException::class.java) { read(ds,media.size,true) }
            assertEquals(IntervalIssue.ETAG, e.findCause<MediaIntervalFailure>()?.reason)
            assertEquals(2, server.requestCount)
        } finally { ds.close() }
    }

    @Test fun resolvedUrlIsCheckedWithoutApplyingValidatorsToOtherFiles() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location","/cdn"))
        fun reply(tag: String) = MockResponse().setResponseCode(206).setHeader("Content-Type","video/mp4")
            .setHeader("ETag","\"$tag\"").setHeader("Content-Range","bytes 0-2/100").setBody("abc")
        server.enqueue(reply("v1"))
        server.enqueue(reply("v2"))
        server.enqueue(reply("v2"))
        val client = OkHttpClient.Builder().addInterceptor(ProgressiveRangeCheck(entry.toHttpUrl())).build()
        fun fetch(path: String) = client.newCall(
            Request.Builder().url(server.url(path)).header("Range","bytes=0-2").build()
        ).execute().use { it.body.string() }
        assertEquals("abc",fetch("/test.mp4"))
        assertEquals("abc",fetch("/another.mp4"))
        assertEquals(IntervalIssue.ETAG,assertThrows(MediaIntervalFailure::class.java) { fetch("/cdn") }.reason)
        assertEquals(4,server.requestCount)
    }

    @Test fun wildcardTotalStillRespectsKnownBoundsInEitherOrder() {
        val a = ProgressiveRangeCheck(entry.toHttpUrl())
        assertTrue(a.accepts("bytes=70-",206,"bytes 70-90/*",21,null))
        assertFalse(a.accepts("bytes=1-",206,"bytes 1-2/90",2,null))
        assertTrue(a.accepts("bytes=1-",206,"bytes 1-2/91",2,null))
        assertFalse(a.accepts("bytes=90-",206,"bytes 90-91/*",2,null))
        assertTrue(a.accepts("bytes=90-",206,"bytes 90-90/*",1,null))
    }

    @Test fun directReadsRespectRemainingCapacityAndZeroLengthWithoutStartingPrefetch() {
        val ds = source()
        try {
            assertEquals(96L, ds.open(spec(length = 96)))
            val output = ByteBuffer.allocateDirect(32)
            assertEquals(0, ds.read(output,0))
            assertEquals(32, ds.read(output,96))
            assertEquals(0, ds.read(output,64))
            assertArrayEquals(media.copyOfRange(32,96),read(ds,64,false))
            assertEquals(listOf("bytes=0-95"), requested.toList())
        } finally { ds.close() }
    }

    @Test fun retryAfterCannotOverflowIntoAnImmediateRetry() {
        assertTrue(checkNotNull(ParallelRangeRetryAfter.parseHeaderMs(Long.MAX_VALUE.toString())) > 15000L)
    }
}
