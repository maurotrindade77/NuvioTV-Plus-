package com.nuvio.tv.core.network

import android.os.SystemClock
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import okhttp3.HttpUrl
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

internal fun sourceRetryAfterMs(value: String?, nowMs: Long = System.currentTimeMillis()): Long? {
    val text = value?.trim()?.takeIf(String::isNotEmpty) ?: return null
    text.toLongOrNull()?.let { return it.takeIf { seconds -> seconds >= 0 }?.coerceAtMost(Long.MAX_VALUE / 1000)?.times(1000) }
    return runCatching { ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        .getOrNull()?.let { (it - nowMs).coerceAtLeast(0L) }
}

/** Server-imposed waits apply to the actual origin and keep media and source lookups independent. */
internal class PlaybackOriginCooldowns(
    private val elapsedMs: () -> Long = SystemClock::elapsedRealtime,
    private val epochMs: () -> Long = System::currentTimeMillis,
) {
    private data class Origin(val scheme: String, val host: String, val port: Int)
    private data class Wait(val until: Long, val status: Int)
    private val waits = ConcurrentHashMap<Origin, Wait>()

    fun record(response: Response, missing429Ms: Long = 0L): Response {
        if (response.code != 429 && response.code != 503) return response
        val duration = sourceRetryAfterMs(response.header("Retry-After"), epochMs())
            ?: if (response.code == 429) missing429Ms else return response
        if (duration == 0L) return response
        val now = elapsedMs()
        waits.entries.removeIf { it.value.until <= now }
        val until = now + duration.coerceAtMost(Long.MAX_VALUE - now)
        waits.compute(response.request.url.origin()) { _, old ->
            if (old != null && old.until >= until) old else Wait(until, response.code)
        }
        return response
    }

    fun throttledResponse(request: Request): Response? {
        if (waits.isEmpty()) return null
        val origin = request.url.origin()
        val wait = waits[origin] ?: return null
        val remaining = wait.until - elapsedMs()
        if (remaining <= 0L) {
            waits.remove(origin, wait)
            return null
        }
        val seconds = remaining / 1_000L + if (remaining % 1_000L == 0L) 0L else 1L
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(wait.status)
            .message("Retry later")
            .header("Retry-After", seconds.toString())
            .body("".toResponseBody())
            .build()
    }

    private fun HttpUrl.origin() = Origin(scheme, host, port)
}
