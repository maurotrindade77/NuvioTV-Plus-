package com.nuvio.tv.core.offline

import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import com.nuvio.tv.core.network.MediaRedirectFailure
import com.nuvio.tv.core.network.bindMediaOrigin
import com.nuvio.tv.core.network.followPlaybackRedirects
import com.nuvio.tv.core.network.isHttpAuthorizationBlock
import com.nuvio.tv.core.network.publicMediaHeaders
import com.nuvio.tv.core.network.sameOrigin
import com.nuvio.tv.core.network.withAppDns
import com.nuvio.tv.domain.model.Stream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal class VideoTransfer(
    private val allowHttp: () -> Boolean = { false },
    private val validate: (File) -> Boolean = ::hasOfflineMedia
) {
    val control = DownloadControl()
    private val cancelled = AtomicBoolean()
    @Volatile private var active: Call? = null

    fun pause() {
        if (control.pause()) active?.cancel()
    }

    fun cancel() {
        cancelled.set(true)
        control.cancelWait()
        active?.cancel()
    }

    suspend fun download(store: LocalVideos, title: String, stream: Stream, current: () -> Boolean,
                         progress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val context = currentCoroutineContext()
        fun checkOwner() {
            context.ensureActive()
            if (!current() || cancelled.get()) throw CancellationException()
        }
        checkOwner()
        if (!stream.behaviorHints?.clearKeys.isNullOrBlank()) throw SaveFailure(SaveIssue.PROTECTED)
        val url = stream.downloadAddress() ?: throw SaveFailure(SaveIssue.FORMAT)
        val permit = MediaHttpPermit(allowHttp)
        val headers = if (stream.debridResolved || stream.getStreamUrl() != stream.url) emptyMap()
            else stream.behaviorHints?.proxyHeaders?.request.orEmpty().filterKeys {
                val name = it.trim().lowercase()
                name != "accept-encoding" && !name.startsWith("if-") && (url.isHttps || name in publicMediaHeaders)
            }

        // One scoped client per transfer. Never forward credentials to a CDN or from a
        // resolver to the resolved URL. The permission also covers redirects and segments.
        val base = OkHttpClient.Builder().withAppDns().retryOnConnectionFailure(false)
            .readTimeout(25,TimeUnit.SECONDS).connectTimeout(12,TimeUnit.SECONDS)
            .addInterceptor { chain ->
                checkOwner()
                if (!chain.request().url.isHttps && !permit.authorizeHttp()) throw SaveFailure(SaveIssue.CONSENT)
                chain.proceed(chain.request())
            }.build()
        fun scoped(kind: String, origin: HttpUrl = url): OkHttpClient {
            val access = MediaHttpAccess(permit = permit, resource = kind)
            val supplied = if (origin == url) headers else headers.filterKeys { it.trim().lowercase() in publicMediaHeaders }
            return base.newBuilder().followPlaybackRedirects(access)
                .bindMediaOrigin(origin, supplied, httpAccess = access).build()
        }
        var client = scoped("FILE")
        fun execute(request: Request): Response {
            checkOwner()
            val call = client.newCall(request)
            active = call
            checkOwner()
            return call.execute()
        }
        try {
            val request = mediaRequest(url).build()
            execute(request).use { response ->
                if (response.code !in setOf(200,206) ||
                    response.headers.values("Content-Encoding").any { !it.equals("identity",true) })
                    throw SaveFailure(SaveIssue.HTTP)
                val kind = response.manifestType()
                if (kind != null) {
                    if (response.code != 200 || response.header("Content-Range") != null)
                        throw SaveFailure(SaveIssue.LENGTH)
                    client = scoped(kind)
                    store.saveAdaptive(title, ::checkOwner) { folder, room ->
                        OfflinePackage(folder, ::execute, ::checkOwner, room, progress).save(response, kind)
                    }
                } else {
                    if (stream.declaredType?.lowercase() in setOf("live","tv","channel","iptv","radio") &&
                        response.body.contentLength() < 0) throw SaveFailure(SaveIssue.LIVE)
                    // A continuation is sent directly to the verified final URL. Bind its
                    // If-Range there without granting that CDN the source's credentials.
                    // Any subsequent cross-origin redirect still strips the validator.
                    val finalUrl = response.request.url
                    if (!url.sameOrigin(finalUrl)) client = scoped("FILE", finalUrl)
                    DownloadInput(response, control, ::checkOwner, ::execute).use { input ->
                        store.save(title, input.total, input, ::checkOwner, progress, validate)
                    }
                }
            }
        } catch (error: MediaRedirectFailure) {
            if (error.reason.isHttpAuthorizationBlock) throw SaveFailure(SaveIssue.CONSENT)
            throw error
        } finally {
            active = null
            permit.revoke()
            base.connectionPool.evictAll()
        }
    }
}

internal fun mediaRequest(url: HttpUrl) = Request.Builder().url(url).header("Accept-Encoding","identity")

// Inspect the response, not the URL suffix. Some providers have opaque URLs or label MP4 as text.
private fun Response.manifestType(): String? {
    val prefix = peekBody(512).string().trimStart('\uFEFF',' ','\r','\n','\t')
    if (prefix.startsWith("#EXTM3U")) return "HLS"
    if (prefix.startsWith("<")) {
        if (prefix.contains("<MPD") || body.contentType()?.subtype == "dash+xml") return "DASH"
        throw SaveFailure(SaveIssue.FORMAT)
    }
    if (prefix.startsWith("{") || prefix.startsWith("[") || body.contentType()?.type == "image")
        throw SaveFailure(SaveIssue.FORMAT)
    return null
}
