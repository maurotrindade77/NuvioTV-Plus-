package com.nuvio.tv.core.network

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient

internal fun HttpUrl.sameOrigin(other: HttpUrl): Boolean =
    scheme == other.scheme && host == other.host && port == other.port

// These negotiation headers may go to a CDN. Credentials and provider-specific headers are
// origin-scoped by default, even when the provider uses an unfamiliar header name.
internal val publicMediaHeaders = setOf("accept", "accept-language", "user-agent")
internal val crossOriginMediaHeaders = publicMediaHeaders + setOf("range", "accept-encoding", "icy-metadata")

private val requestControlHeaders = setOf(
    "range", "host", "connection", "content-length", "transfer-encoding", "proxy-authorization"
)

/** Covers redirects of autonomous app requests such as probes and add-on requests. */
private val redirectOriginGuard = Interceptor { chain ->
    val request = chain.request()
    val initial = chain.call().request()
    if (initial.url.sameOrigin(request.url)) {
        chain.proceed(request)
    } else {
        val scoped = request.newBuilder()
        for (name in initial.headers.names()) {
            if (name.lowercase() in crossOriginMediaHeaders) continue
            if (name.equals("Cache-Control", ignoreCase = true) &&
                request.tag(SourceCacheRevalidation::class.java) === SourceCacheRevalidation &&
                request.header(name) == SourceCacheRevalidation.VALUE) continue
            scoped.removeHeader(name)
        }
        chain.proceed(scoped.build())
    }
}

internal fun OkHttpClient.Builder.validatedMediaRedirects(): OkHttpClient.Builder =
    followSslRedirects(false).addNetworkInterceptor(redirectOriginGuard)

/** Bind manifest, segment, audio and range calls from one factory to its source origin. */
internal fun OkHttpClient.Builder.bindMediaOrigin(
    origin: HttpUrl?,
    headers: Map<String, String>,
    cookies: CookieJar = CookieJar.NO_COOKIES,
    httpAccess: MediaHttpAccess = MediaHttpAccess.STRICT,
): OkHttpClient.Builder = apply {
    val httpPermit = httpAccess.permit
    val supplied = headers.filterKeys { it.lowercase() !in requestControlHeaders }
    if (origin != null) {
        addInterceptor { chain ->
            val request = chain.request()
            val target = request.url
            if (origin.isHttps && !target.isHttps) {
                val stop = when {
                    httpPermit?.active != true -> MediaRedirectStop.INSECURE_RESOURCE
                    request.method != "GET" && request.method != "HEAD" -> MediaRedirectStop.UNSAFE_METHOD
                    httpPermit.authorizeHttp() -> null
                    else -> MediaRedirectStop.INSECURE_RESOURCE
                }
                if (stop != null) throw MediaRedirectFailure(stop, null, false, origin.scheme, target.scheme, true, 0,
                    httpAccess.describe().takeIf { stop.isHttpAuthorizationBlock })
            }
            if (origin.sameOrigin(target)) {
                chain.proceed(request)
            } else {
                val scoped = request.newBuilder()
                request.headers.names().filterNot { it.lowercase() in crossOriginMediaHeaders }
                    .forEach(scoped::removeHeader)
                chain.proceed(scoped.build())
            }
        }
        if (cookies !== CookieJar.NO_COOKIES) {
            cookieJar(object : CookieJar {
                override fun loadForRequest(url: HttpUrl): List<Cookie> =
                    if (origin.sameOrigin(url)) cookies.loadForRequest(url) else emptyList()

                override fun saveFromResponse(url: HttpUrl, cookiesFromOrigin: List<Cookie>) {
                    if (origin.sameOrigin(url)) cookies.saveFromResponse(url, cookiesFromOrigin)
                }
            })
        }
    }
    if (supplied.isNotEmpty()) {
        addNetworkInterceptor { chain ->
            val request = chain.request()
            val source = origin ?: chain.call().request().url
            val scoped = request.newBuilder()
            for ((key, value) in supplied) {
                if (source.sameOrigin(request.url) || key.lowercase() in publicMediaHeaders) {
                    scoped.header(key, value)
                } else {
                    scoped.removeHeader(key)
                }
            }
            chain.proceed(scoped.build())
        }
    }
}
