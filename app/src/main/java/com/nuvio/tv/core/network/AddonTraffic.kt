package com.nuvio.tv.core.network

import java.io.InterruptedIOException
import java.net.ProtocolException
import java.util.ArrayDeque
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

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

    fun checkBeforeConnect(chain: Interceptor.Chain): Response = try {
        cooldowns.throttledResponse(chain.request()) ?: chain.proceed(chain.request())
    } catch (pause: Paused) {
        pause.reply
    }

    // Count actual exchanges only, including redirects, revalidations and transparent retries.
    // Release at headers. No network I/O or sleeping while holding the shared lock.
    fun limitExchange(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val origin = request.url.origin()
        val window = acquire(chain, origin)
        try {
            val response = chain.proceed(request)
            val raw = response.header("Retry-After")
            val retry = sourceRetryAfterMs(raw)
            // Do not follow a delayed redirect immediately, including OkHttp's automatic redirects.
            val result = if (response.isRedirect && retry != null && retry > 0L) {
                response.newBuilder().code(503).message("Redirect deferred")
                    .removeHeader("Location").header("Cache-Control", "no-store").build()
            } else response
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
                    cooldowns.throttledResponse(chain.request())?.let { throw Paused(it) }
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
