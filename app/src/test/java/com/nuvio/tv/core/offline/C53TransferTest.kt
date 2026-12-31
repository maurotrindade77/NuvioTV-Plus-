package com.nuvio.tv.core.offline

import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.*
import org.junit.Test

class C53TransferTest {
    private val url = "https://media.invalid/video"
    private val all = ByteArray(128) { it.toByte() }
    private val tag = "\"movie-v1\""

    private fun response(first: Boolean, etag: String = tag, start: Int = 32, status: Int = if (first) 200 else 206,
                         address: String = url, end: Int = 127, total: Int = 128): Response {
        val part = if (first) all.copyOf(32) else all.copyOfRange(32,128)
        val body = object : okhttp3.ResponseBody() {
            private val buffer = okio.Buffer().write(part)
            override fun contentLength() = if (first) 128L else 96L
            override fun contentType() = null
            override fun source() = buffer
        }
        return Response.Builder().request(Request.Builder().url(address).build())
            .protocol(Protocol.HTTP_1_1).message("fixture").code(status)
            .header("ETag",etag).header("Accept-Ranges","bytes")
            .apply { if (!first) header("Content-Range","bytes $start-$end/$total") }
            .body(body).build()
    }

    private fun exercise(paused: Boolean = false, cancel: Boolean = false, reply: () -> Response) {
        val control = DownloadControl()
        val calls = AtomicInteger()
        val cancelled = AtomicBoolean()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val read = executor.submit<ByteArray> {
                DownloadInput(response(true),control, { if (cancelled.get()) throw CancellationException() }) { request ->
                    assertEquals("bytes=32-",request.header("Range"))
                    assertEquals(tag,request.header("If-Range"))
                    assertEquals("identity",request.header("Accept-Encoding"))
                    assertEquals(url,request.url.toString())
                    calls.incrementAndGet()
                    reply()
                }.use { input ->
                    val prefix = ByteArray(32)
                    assertEquals(32,input.read(prefix))
                    if (paused) {
                        control.enablePause()
                        assertTrue(control.pause())
                    }
                    prefix + input.readBytes()
                }
            }
            val wanted = if (paused) TransferPhase.PAUSED else TransferPhase.INTERRUPTED
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (control.state.value != wanted && !read.isDone && System.nanoTime() < deadline) Thread.sleep(2)
            assertEquals(wanted,control.state.value)
            assertEquals(0,calls.get())
            if (cancel) {
                cancelled.set(true)
                control.cancelWait()
            } else {
                control.resume()
                control.resume()
            }
            try {
                assertArrayEquals(all,read.get(5,TimeUnit.SECONDS))
                assertEquals(1,calls.get())
            } catch (e: java.util.concurrent.ExecutionException) {
                if (cancel && e.cause is CancellationException) {
                    assertEquals(0,calls.get())
                    return
                }
                throw e.cause!!
            }
            assertFalse(cancel)
        } finally {
            executor.shutdownNow()
        }
    }

    private fun rejects(reply: () -> Response) {
        try { exercise(reply=reply); fail("Invalid continuation") }
        catch (e: SaveFailure) { assertEquals(SaveIssue.CHANGED,e.issue) }
    }

    @Test fun pauseAndContinueWithExplicitChoice() = exercise(paused=true) { response(false) }
    @Test fun interruptedWaitsForRemoteAndResumesOnce() = exercise { response(false) }
    @Test fun cancellingDoesNotReopenConnection() = exercise(cancel=true) { error("cancel") }
    @Test fun refusesChangedFile() = rejects { response(false,etag="\"other\"") }
    @Test fun refusesEntireResponse() = rejects { response(false,status=200) }
    @Test fun refusesDifferentTarget() = rejects { response(false,address="https://other.invalid/file") }
    @Test fun rejectsOverlappingPartOrGap() {
        rejects { response(false,start=31) }
        rejects { response(false,start=33) }
    }
    @Test fun rejectsDifferentTotalOrEnd() {
        rejects { response(false,total=129) }
        rejects { response(false,end=126) }
    }
    @Test fun weakOrMissingValidatorsNeverOfferResume() {
        for (id in listOf("W/$tag","bare","\"\"","*")) {
            val control = DownloadControl()
            val input = DownloadInput(response(true,etag=id),control,{}) { error("no resume") }
            assertArrayEquals(all.copyOf(32),input.use { it.readBytes() })
            assertEquals(TransferPhase.RUNNING,control.state.value)
        }
    }
    @Test fun estimateExcludesStartupAndResetsAfterPause() {
        val meter = DownloadRate()
        assertEquals(0L,meter.update(0,100L))
        assertEquals(0L,meter.update(500,200L))
        assertEquals(1000L,meter.update(1100,1200L))
        meter.reset()
        assertEquals(0L,meter.update(50000,3000L))
        assertEquals(250L,meter.update(52000,3500L))
    }
}
