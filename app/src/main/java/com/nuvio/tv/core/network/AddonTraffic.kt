package com.nuvio.tv.core.network

import java.io.InterruptedIOException
import java.net.ProtocolException
import java.util.ArrayDeque
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.ByteString.Companion.encodeUtf8
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

/** One logical call. The OkHttp tag is never an HTTP header or an identifier. */
class ManifestDispatch {
    @Volatile internal var exchanges = 0
    @Volatile internal var paused = false
    @Volatile internal var cache = false
    @Volatile internal var conditional = false
    internal var finish: ((Int?) -> Unit)? = null
}

/** Shared by the two add-on Retrofit clients only. Never installed on a player or DNS client. */
private val addonTraffic = AddonTraffic()

internal fun OkHttpClient.Builder.protectAddonRequests(
    traffic: AddonTraffic = addonTraffic,
): OkHttpClient.Builder = addInterceptor(traffic::checkBeforeConnect)
    .addNetworkInterceptor(traffic::limitExchange)

internal class AddonTraffic(
    private val cooldowns: PlaybackOriginCooldowns = PlaybackOriginCooldowns(),
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private data class Origin(val scheme: String, val host: String, val port: Int)
    private fun HttpUrl.origin() = Origin(scheme, host, port)
    private class Ticket(val source: Boolean, val queuedAt: Long)

    private class Window {
        val queue = mutableListOf<Ticket>()
        val starts = ArrayDeque<Long>()
        var active = 0
    }

    // Network interceptors must proceed once or throw. ProtocolException prevents automatic retries.
    private class Paused(val reply: Response) : ProtocolException("Add-on retry deferred")
    private val windows = mutableMapOf<Origin, Window>()

    // 502 is endpoint-specific. Keep 429/503 at their original origin scope.
    // Store only bounded, ephemeral digests, never the signed URL or response.
    private val gatewayWaits = LinkedHashMap<okio.ByteString, Long>()
    private fun Request.endpoint() = url.newBuilder().fragment(null).build().toString().encodeUtf8().sha256()

    private fun paused(request: Request): Response? {
        cooldowns.throttledResponse(request)?.let { return it }
        if (request.method != "GET") return null
        val ms = synchronized(gatewayWaits) {
            if (gatewayWaits.isEmpty()) return null
            val until = gatewayWaits[request.endpoint()] ?: return null
            (until - nowMs()).takeIf { it > 0 } ?: return null
        }
        return Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
            .code(502).message("Retry later").header("Cache-Control","no-store")
            .header("Retry-After", ((ms - 1) / 1000 + 1).toString()).body("".toResponseBody()).build()
    }

    fun checkBeforeConnect(chain: Interceptor.Chain): Response = try {
        val request = chain.request()
        val tag = request.tag(ManifestDispatch::class.java)
        val local = paused(request)
        if (local != null) {
            tag?.paused = true
            local
        } else chain.proceed(request).also { response ->
            tag?.cache = response.cacheResponse != null && response.networkResponse == null
        }
    } catch (pause: Paused) {
        chain.request().tag(ManifestDispatch::class.java)?.paused = true
        pause.reply
    }

    // Count actual exchanges only, including redirects, revalidations and transparent retries.
    // Release at headers. No network I/O or sleeping while holding the shared lock.
    fun limitExchange(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val origin = request.url.origin()
        val window = acquire(chain, origin)
        try {
            request.tag(ManifestDispatch::class.java)?.let { tag ->
                tag.exchanges++
                if (request.header("If-None-Match") != null || request.header("If-Modified-Since") != null)
                    tag.conditional = true
            }
            val response = chain.proceed(request)
            val raw = response.header("Retry-After")
            val retry = sourceRetryAfterMs(raw)
            // Do not follow a delayed redirect immediately, including OkHttp's automatic redirects.
            val result = if (response.isRedirect && retry != null && retry > 0L) {
                response.newBuilder().code(503).message("Redirect deferred")
                    .removeHeader("Location").header("Cache-Control", "no-store").build()
            } else response
            if (response.code == 502 && request.method == "GET" && retry != null && retry > 0L) {
                synchronized(gatewayWaits) {
                    val now = nowMs()
                    gatewayWaits.entries.removeAll { it.value <= now }
                    val key = request.endpoint()
                    if (key !in gatewayWaits && gatewayWaits.size >= 128) gatewayWaits.remove(gatewayWaits.keys.first())
                    val deadline = now + retry.coerceAtMost(Long.MAX_VALUE - now)
                    gatewayWaits[key] = maxOf(gatewayWaits[key] ?: deadline, deadline)
                }
            }
            cooldowns.record(result, missing429Ms = 1000L)
            // OkHttp parses digit-only Retry-After as Int for 503. Keep the full deadline above.
            return if (result.code == 503 && raw != null && raw.all { it.isDigit() } && raw.toIntOrNull() == null) {
                result.newBuilder().header("Retry-After", Int.MAX_VALUE.toString()).build()
            } else result
        } finally {
            synchronized(windows) { window.active-- }
        }
    }

    private fun acquire(chain: Interceptor.Chain, origin: Origin): Window {
        val ticket = Ticket(chain.request().tag(MediaHttpAccess::class.java) != null, nowMs())
        val window = synchronized(windows) {
            val now = nowMs()
            windows.values.removeAll { it.active == 0 && it.queue.isEmpty() &&
                (it.starts.isEmpty() || now - it.starts.last >= 1000L) }
            windows.getOrPut(origin) { Window() }.also { it.queue += ticket }
        }
        try {
            while (true) {
                if (chain.call().isCanceled()) throw InterruptedIOException("Canceled")
                synchronized(windows) {
                    paused(chain.request())?.let { throw Paused(it) }
                    val now = nowMs()
                    while (window.starts.isNotEmpty() && now - window.starts.first >= 1000L) {
                        window.starts.removeFirst()
                    }
                    // Give stream selection precedence, but never starve older catalog requests.
                    val head = window.queue.first()
                    val next = if (now - head.queuedAt >= 1000L) head
                        else window.queue.firstOrNull { it.source } ?: head
                    if (ticket === next && window.active < 3 && window.starts.size < 4) {
                        window.queue.remove(ticket)
                        window.starts.addLast(now)
                        window.active++
                        return window
                    }
                }
                Thread.sleep(25L)
            }
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Interrupted")
        } finally {
            synchronized(windows) { window.queue.remove(ticket) }
        }
    }
}
