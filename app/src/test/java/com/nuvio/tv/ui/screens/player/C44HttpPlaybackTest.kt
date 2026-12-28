package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.network.MediaConnectionPhase
import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import com.nuvio.tv.core.network.sourceRetryAfterMs
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

class C44HttpPlaybackTest {
    private var now = 0L
    private val history = PlaybackAttemptHistory { now }
    private val record = history.open(1, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
    private val ask = "bytes=160-191"
    private val answer = "bytes 160-191/4096"
    private fun seek() = checkNotNull(record.requestSeek(SeekOrigin.STEP, 152_288, 142_138, SeekSync.PREVIOUS, false))
    private fun summary() = checkNotNull(record.snapshot(now).summary)

    @Test fun failedRangeRearmsHeadersWithoutInferringAnUnknownCommand() {
        val command = seek()
        record.range(206, ask, answer)
        record.range(502, ask, null)
        record.range(302, ask, null)
        record.range(206, ask, answer)
        record.range(206, ask, answer)
        record.checkedRange(null, 206, ask, answer, null)
        val headers = record.snapshot(now).events.filter { it.metrics?.contains("headers") == true }
        assertEquals(listOf(206L, 502L, 206L), headers.map { it.value })
        assertTrue(headers.all { it.metrics!!.startsWith("cmd=? ") })
        assertNull(summary().seeks.single().recoveredRange)
        record.range(206, ask, answer, command)
        assertTrue(record.snapshot(now).events.last().metrics!!.startsWith("cmd=1 headers"))
    }

    @Test fun firstCheckedResponseAfterFailureSurvivesEvictionWithoutInventingProgress() {
        val command = seek()
        now = 436
        record.network(MediaConnectionPhase.HEADERS, 502)
        record.range(502, ask, null, command)
        now += 100
        record.network(MediaConnectionPhase.HEADERS, 206)
        record.range(206, ask, answer, command)
        assertNull(summary().seeks.single().recoveredRange)
        record.checkedRange(command, 206, ask, answer, null)
        now++
        record.checkedRange(command, 206, "bytes=192-", "bytes 192-223/4096", null)
        repeat(120) { record.event(AttemptEvent.LOADING) }
        val saved = summary()
        val seek = saved.seeks.single()
        val recovered = checkNotNull(seek.recoveredRange)
        assertEquals(536L, recovered.atMs)
        assertEquals(206L, recovered.value)
        assertEquals("cmd=1 checked=partial Range=160-191 Content-Range=160-191", recovered.metrics)
        assertEquals(2, saved.responses)
        assertNull(saved.firstByte)
        assertNull(seek.outcome)
        assertEquals(40, record.snapshot(now).events.size)
        record.firstBodyByte()
        assertEquals(537L, summary().firstByte)
        assertNull(summary().seeks.single().outcome)
    }

    @Test fun supersededCommandAndAnotherPreparationCannotConsumeTheNewInterval() {
        val stale = seek()
        record.range(502, ask, null, stale)
        val current = seek()
        val other = history.open(2, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
        repeat(2) { other.requestSeek(SeekOrigin.PREVIEW, 30, 20, SeekSync.CLOSEST, true) }
        val before = record.snapshot(now)
        for (token in listOf(stale, checkNotNull(other.captureCommand()))) {
            record.range(206, ask, answer, token)
            record.checkedRange(token, 206, ask, answer, null)
            record.checkedRange(token, 206, ask, answer, IntervalIssue.SIZE)
            record.seekResult(180_255, SeekOutcome.ADVANCED, token)
        }
        assertEquals(before, record.snapshot(now))
        record.range(502, ask, null, current)
        record.checkedRange(current, 206, ask, answer, null)
        record.seekResult(142_000, SeekOutcome.PAUSED_READY, current)
        assertNull(summary().seeks.first().outcome)
        assertEquals(142_000L, summary().seeks.last().position)
        assertNotNull(summary().seeks.last().recoveredRange)
    }

    @Test fun rejectedResponsesAndOverflowCannotBecomeValidatedEvidence() {
        val command = seek()
        record.range(502, "bytes=1-9223372036854775808", "private", command)
        record.range(502, "bytes=1-2 token=private", null, command)
        assertEquals(2, record.snapshot(now).events.size)
        for (issue in IntervalIssue.entries) {
            record.range(206, ask, "private", command)
            record.checkedRange(command, 206, ask, "private", issue)
            assertNull(summary().seeks.single().recoveredRange)
        }
        record.checkedRange(command, 200, ask, null, null)
        val result = checkNotNull(summary().seeks.single().recoveredRange)
        assertEquals(200L, result.value)
        assertTrue(result.metrics!!.contains("checked=full"))
        assertFalse(record.snapshot(now).toString().contains("private"))
    }

    @Test fun closeClearExpiryAndProfileSwitchDoNotResurrectLateEvidence() {
        val command = seek()
        record.range(502, ask, null, command)
        record.close()
        val before = record.snapshot(now)
        record.checkedRange(command, 206, ask, answer, null)
        record.seekResult(180_255, SeekOutcome.READY, command)
        assertEquals(before, record.snapshot(now))
        assertNull(record.captureCommand())
        val second = history.open(2, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
        val other = second.captureCommand()
        history.clear(2)
        second.range(502, ask, null, other)
        second.checkedRange(other, 206, ask, answer, null)
        assertTrue(history.read(2).isEmpty())
        now = PlaybackAttemptHistory.TTL_MS - 1
        assertEquals(before, history.read(1).single())
        now++
        assertTrue(history.read(1).isEmpty())
    }

    @Test fun realInterceptorRejectsWrongBytesThenValidatesRedirectWithoutExtraRequests() {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val url = server.url("/video.mp4?token=private")
            val command = seek()
            val access = MediaHttpAccess(MediaHttpPermit(), connectionTrace = { record })
            val client = OkHttpClient.Builder().eventListenerFactory(PlaybackConnectionEvents.scopedTo(access))
                .addInterceptor(ProgressiveRangeCheck(url) { command }).build()
            val request = Request.Builder().url(url).header("Range", ask).build()
            fun partial(interval: String) = MockResponse().setResponseCode(206).setBody("x".repeat(32))
                .setHeader("Content-Type", "video/mp4").setHeader("Content-Range", interval)
            server.enqueue(MockResponse().setResponseCode(502))
            server.enqueue(partial("bytes 0-31/4096"))
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/redirect.mp4"))
            server.enqueue(partial(answer))
            client.newCall(request).execute().use { assertEquals(502, it.code) }
            val failure = runCatching { client.newCall(request).execute().use { it.body.bytes() } }.exceptionOrNull()
            assertEquals(IntervalIssue.RANGE, (failure as MediaIntervalFailure).reason)
            assertNull(summary().seeks.single().recoveredRange)
            client.newCall(request).execute().use { assertEquals(32, it.body.bytes().size) }
            assertEquals(206L, summary().seeks.single().recoveredRange?.value)
            assertEquals(listOf(502, 206, 302, 206), summary().recentStatuses)
            assertEquals(4, summary().responses)
            assertEquals(4, server.requestCount)
            val canceled = client.newCall(request)
            canceled.cancel()
            val before = record.snapshot(now)
            assertTrue(runCatching { canceled.execute().close() }.isFailure)
            assertEquals(before, record.snapshot(now))
            assertFalse(before.toString().contains("private"))
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun serverWaitAndSameSourceCadenceDoNotCreateExtraLookups() {
        for (code in listOf(429, 502, 503)) {
            val failure = PlaybackRecoveryFailure("fixture", RejectedMediaResource.MANIFEST, code,
                renew = false, renewBeforeReopening = false, canReopen = true)
            val incident = PlaybackRecoveryIncident(PlaybackHttpPolicy(PlaybackHttpMode.ALLOW),
                RenewalResume(null, false), "https://fixture.invalid/index.m3u8", failure)
            assertEquals(2_000L, incident.delayMs(15_000))
            assertEquals(1, incident.nextAttempt())
            assertEquals(5_000L, incident.delayMs(32_000))
            assertEquals(2, incident.nextAttempt())
            assertEquals(15_000L, incident.delayMs(52_000))
            incident.deferForServer(52_000, sourceRetryAfterMs("30"))
            assertEquals(30_000L, incident.delayMs(52_000))
            assertFalse(incident.reserveLookup(81_999))
            assertTrue(incident.reserveLookup(82_000))
            assertFalse(incident.reserveLookup(141_999))
        }
    }
}
