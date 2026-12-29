package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import com.nuvio.tv.core.network.bindMediaOrigin
import com.nuvio.tv.ui.screens.player.HlsSceneAudit.Status
import okhttp3.Call
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** One dialog, one authorized HTTPS origin, no redirect, credentials, persistent cache or retry.
 * Body counters measure application bytes, not socket/TLS buffers or transport overhead. */
internal class HlsSceneProbe(private val root: HttpUrl, base: OkHttpClient,
                             private val now: () -> Long = { android.os.SystemClock.elapsedRealtime() }) {
    val started = now()
    @Volatile private var cancelled = false
    @Volatile private var running: Call? = null
    var bytes = 0
        private set
    var requests = 0
        private set
    var immutable = true
        private set
    var publication: HlsMediaPlaylist? = null
        private set

    var sizeRejected = false
        private set
    var master = false
        private set

    private val client = base.newBuilder().bindMediaOrigin(root,emptyMap())
        .cache(null).cookieJar(CookieJar.NO_COOKIES).followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            // OkHttp may follow up a 503 with Retry-After: 0 even without transport retries.
            if (request.tag(AtomicBoolean::class.java)?.compareAndSet(false,true) != true ||
                !allowed(root,request.url) || !active()) throw IOException()
            chain.proceed(request)
        }.build()

    fun cancel() {
        cancelled = true
        running?.cancel()
    }

    fun active() = !cancelled && now()-started in 0 until MAX_MS

    private fun fetch(url: HttpUrl, range: Boolean, manifest: Boolean = false): ByteArray? {
        if (!allowed(root,url) || requests >= MAX_CALLS || !active() ||
            bytes >= MAX_BYTES || range && MAX_BYTES-bytes < TsVideoClock.PREFIX) return null
        val request = Request.Builder().url(url).tag(AtomicBoolean::class.java,AtomicBoolean())
            .header("Accept-Encoding","identity").header("Cache-Control","no-cache, no-store")
        if (range) request.header("Range","bytes=0-${TsVideoClock.PREFIX-1}")
        val call = client.newCall(request.build())
        running = call
        try {
            val remaining = MAX_MS - (now()-started)
            if (remaining <= 0 || cancelled) return null
            call.timeout().timeout(remaining,TimeUnit.MILLISECONDS)
            requests++
            call.execute().use { response ->
                val length = acceptedLength(response,range,minOf(MAX_BYTES-bytes,if (manifest) 65536 else MAX_BYTES))
                if (response.body?.contentLength()?.let { it > MAX_BYTES-bytes } == true) sizeRejected = true
                if (response.request.url != url || !active() || length == null) {
                    // Closing an HTTP/1 body alone may drain it for connection reuse.
                    call.cancel()
                    return null
                }
                if (!manifest && !response.cacheControl.immutable) immutable = false
                val input = response.body?.byteStream() ?: return null
                val data = ByteArray(length)
                var n = 0
                while (n < length && active()) {
                    val count = input.read(data,n,minOf(length-n,8192))
                    if (count <= 0) return null
                    n += count
                    bytes += count
                }
                if (n != length || !active()) {
                    call.cancel()
                    return null
                }
                return data
            }
        } finally {
            running = null
        }
    }

    fun run(from: HlsSceneAudit.Origin): HlsSceneAudit.Result {
        fun refused() = HlsSceneAudit.Result(when {
            cancelled -> Status.CANCELLED
            !active() -> Status.EXPIRED
            requests >= MAX_CALLS || bytes >= MAX_BYTES -> Status.BUDGET
            else -> Status.REFUSED
        })
        return try {
            val parser = HlsPlaylistParser()
            val raw = fetch(root,false,true) ?: return refused()
            val first = parser.parse(Uri.parse(root.toString()),raw.inputStream())
            val p = when (first) {
                is HlsMediaPlaylist -> first
                is HlsMultivariantPlaylist -> {
                    // One hop only. Never pick an arbitrary ABR rendition or inherit
                    // credentials. The child consumes the same byte/call/time budget.
                    master = true
                    val child = singleChild(root, first) ?: return HlsSceneAudit.Result(Status.VARIANT)
                    val body = fetch(child,false,true) ?: return refused()
                    parser.parse(Uri.parse(child.toString()),body.inputStream()) as? HlsMediaPlaylist
                        ?: return HlsSceneAudit.Result(Status.VARIANT)
                }
                else -> return refused()
            }
            publication = p
            val result = HlsSceneAudit.check(from,p,clockAnchor(p.segments.size),::active) { id, prefix ->
                val url = id.resource.toHttpUrlOrNull() ?: return@check null
                fetch(url,prefix)
            }
            if (active()) result else refused()
        } catch (_: IOException) {
            refused()
        } catch (_: RuntimeException) {
            // An invalid remote playlist must not terminate the active player.
            refused()
        }
    }

    companion object {
        // A published final TS prefix can exclude overlapping groups that appear
        // after a slide. No fallback request if the segment is not accessible.
        fun clockAnchor(count: Int) = if (count >= 3) count - 1 else -1
        const val MAX_MS = 1600L
        const val MAX_BYTES = 2 * 1024 * 1024
        const val MAX_CALLS = 12 // shared cap, including master, child, anchor, group and exclusions
        // Leave the original short startup interval available to the normal
        // loader. Never turn this reserve into an extension of the audit.
        fun canCommit(until: Long, now: Long) =
            now >= 0 && until > now && until - now in 800L..MAX_MS

        fun singleChild(root: HttpUrl, master: HlsMultivariantPlaylist): HttpUrl? {
            if (master.audios.isNotEmpty() || master.videos.isNotEmpty() ||
                master.subtitles.isNotEmpty() || master.sessionKeyDrmInitData.isNotEmpty() ||
                master.variableDefinitions.isNotEmpty()) return null
            val child = master.variants.singleOrNull()?.url?.toString()?.toHttpUrlOrNull() ?: return null
            return child.takeIf { it != root && allowed(root,it) && it.encodedPath.endsWith(".m3u8",true) }
        }

        fun allowed(origin: HttpUrl, url: HttpUrl) = origin.isHttps && url.isHttps &&
            url.host == origin.host && url.port == origin.port &&
            listOf(origin,url).all { it.username.isEmpty() && it.password.isEmpty() &&
                it.query == null && it.fragment == null }

        fun acceptedLength(r: Response, prefix: Boolean, budget: Int): Int? {
            val n = r.body?.contentLength() ?: return null
            if (n !in 1L..budget.toLong() || r.headers("Content-Length").singleOrNull()?.toLongOrNull() != n ||
                r.cacheControl.noStore || r.cacheControl.isPrivate || r.header("Set-Cookie") != null ||
                r.header("Transfer-Encoding") != null || !r.header("Content-Encoding","identity").equals("identity",true))
                return null
            val range = r.headers("Content-Range")
            if (!prefix) return n.toInt().takeIf { r.code == 200 && range.isEmpty() }
            val total = range.singleOrNull()?.removePrefix("bytes 0-${TsVideoClock.PREFIX-1}/")?.toLongOrNull()
                ?: return null
            return n.toInt().takeIf { r.code == 206 && n == TsVideoClock.PREFIX.toLong() &&
                range.single() == "bytes 0-${n-1}/$total" && total in n..MAX_BYTES && total%188L == 0L }
        }
    }
}
