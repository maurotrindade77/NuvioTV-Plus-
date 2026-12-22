package com.nuvio.tv.core.network

import com.nuvio.tv.core.util.findCause
import java.io.IOException
import java.net.ProtocolException
import java.security.cert.CertificateException
import javax.net.ssl.SSLPeerUnverifiedException
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal enum class MediaRedirectStop {
    MISSING_LOCATION, INVALID_LOCATION, DOWNGRADE, INSECURE_RESOURCE, LOOP, LIMIT, UNSAFE_METHOD, TLS
}

internal val MediaRedirectStop.isHttpAuthorizationBlock: Boolean
    get() = this == MediaRedirectStop.DOWNGRADE || this == MediaRedirectStop.INSECURE_RESOURCE

/** Safe to surface to the TV or its existing diagnostics. Never retains a URL or header value. */
internal class MediaRedirectFailure(
    val reason: MediaRedirectStop,
    val status: Int?,
    val hasLocation: Boolean,
    val fromScheme: String,
    val toScheme: String?,
    val changedOrigin: Boolean?,
    val followedHops: Int,
    val httpAccess: MediaHttpAccessSnapshot? = null,
) : ProtocolException("Media request stopped: ${reason.name} (status=$status, hops=$followedHops)" +
    (httpAccess?.let { " ${it.safeDetails()}" } ?: ""))

private val mediaCooldowns = PlaybackOriginCooldowns()

internal fun OkHttpClient.Builder.followPlaybackRedirects(
    httpAccess: MediaHttpAccess = MediaHttpAccess.STRICT,
    cooldowns: PlaybackOriginCooldowns = mediaCooldowns,
): OkHttpClient.Builder = followRedirects(false).addInterceptor(PlaybackRedirectPolicy(cooldowns) { httpAccess })

internal object SourceCacheRevalidation {
    const val VALUE = "max-age=0"
}

/** Source lookups bind authorization to a single Retrofit call through an OkHttp request tag. */
internal fun OkHttpClient.Builder.followSourceLookupRedirects(): OkHttpClient.Builder =
    followRedirects(false).addInterceptor(PlaybackRedirectPolicy(null, revalidateSource = true) { request ->
        request.tag(MediaHttpAccess::class.java) ?: MediaHttpAccess.STRICT
    }).protectAddonRequests()

private class PlaybackRedirectPolicy(
    private val cooldowns: PlaybackOriginCooldowns?,
    private val revalidateSource: Boolean = false,
    private val accessForRequest: (Request) -> MediaHttpAccess,
) : Interceptor {
    private companion object { const val MAX_HOPS = 8 }

    override fun intercept(chain: Interceptor.Chain): Response {
        val httpAccess = accessForRequest(chain.request())
        val revalidation = revalidateSource && chain.request().header("Cache-Control") == SourceCacheRevalidation.VALUE
        val httpPermit = httpAccess.permit
        fun proceed(request: Request): Response =
            if (cooldowns == null) chain.proceed(request)
            else cooldowns.throttledResponse(request) ?: cooldowns.record(chain.proceed(request))

        var response = proceed(chain.request())
        if (!response.isRedirect) return response

        val visited = hashSetOf(response.request.redirectKey())
        var followedHops = 0
        while (response.isRedirect) {
            val reply = response
            val location = reply.header("Location")
            val source = reply.request.url
            val destination = location?.takeIf(String::isNotBlank)?.let(source::resolve)
            fun stop(reason: MediaRedirectStop) = MediaRedirectFailure(
                reason, reply.code, location != null, source.scheme, destination?.scheme,
                destination?.let { !source.sameOrigin(it) }, followedHops,
                httpAccess.describe().takeIf { reason.isHttpAuthorizationBlock },
            )
            val next = reply.use {
                if (location == null) throw stop(MediaRedirectStop.MISSING_LOCATION)
                if (destination == null || destination.encodedUsername.isNotEmpty() || destination.encodedPassword.isNotEmpty()) {
                    throw stop(MediaRedirectStop.INVALID_LOCATION)
                }
                if (source.isHttps && !destination.isHttps && httpPermit?.active != true) {
                    throw stop(MediaRedirectStop.DOWNGRADE)
                }
                val redirected = redirectedRequest(reply.request, reply.code, destination)
                    ?: throw stop(MediaRedirectStop.UNSAFE_METHOD)
                val grant = !revalidateSource && followedHops == 0 && source.isHttps && destination.isHttps &&
                    reply.handshake != null && (reply.request.method == "GET" || reply.request.method == "HEAD")
                val request = redirected.newBuilder().tag(FirstTlsRedirect::class.java,
                    if (grant) FirstTlsRedirect else null).build()
                if (!visited.add(request.redirectKey())) throw stop(MediaRedirectStop.LOOP)
                if (followedHops == MAX_HOPS) throw stop(MediaRedirectStop.LIMIT)
                if (source.isHttps && !destination.isHttps && httpPermit?.authorizeHttp() != true) {
                    throw stop(MediaRedirectStop.DOWNGRADE)
                }
                if (!revalidation) request else request.newBuilder()
                    .removeHeader("If-None-Match").removeHeader("If-Modified-Since")
                    .tag(SourceCacheRevalidation::class.java, SourceCacheRevalidation)
                    .header("Cache-Control", SourceCacheRevalidation.VALUE).build()
            }
            if (chain.call().isCanceled()) throw IOException("Canceled")
            response = try {
                proceed(next)
            } catch (failure: IOException) {
                if (!chain.call().isCanceled() &&
                    (failure is SSLPeerUnverifiedException || failure.findCause<CertificateException>() != null)
                ) throw stop(MediaRedirectStop.TLS)
                throw failure
            }
            followedHops++
        }
        return response
    }

    private fun Request.redirectKey() = method to url.newBuilder().fragment(null).build()

    private fun redirectedRequest(previous: Request, status: Int, destination: HttpUrl): Request? {
        val builder = previous.newBuilder().url(destination)
        val changesOrigin = !previous.url.sameOrigin(destination)
        val readOnly = previous.method == "GET" || previous.method == "HEAD"
        if (!readOnly && status != 307 && status != 308 && previous.method != "PROPFIND") {
            builder.method("GET", null).removeHeader("Content-Length")
                .removeHeader("Content-Type").removeHeader("Transfer-Encoding")
        } else if (!readOnly && (changesOrigin || previous.body?.isOneShot() == true || previous.body?.isDuplex() == true)) {
            return null
        }
        if (changesOrigin) {
            for (name in previous.headers.names()) {
                if (name.lowercase() !in crossOriginMediaHeaders) builder.removeHeader(name)
            }
        }
        return builder.build()
    }
}
