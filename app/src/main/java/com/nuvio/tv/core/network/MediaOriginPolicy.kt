package com.nuvio.tv.core.network

import java.net.ProtocolException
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
        initial.headers.names().filterNot { it.lowercase() in publicMediaHeaders || it.equals("Range", true) }
            .forEach { scoped.removeHeader(it) }
        chain.proceed(scoped.build())
    }
}

internal fun OkHttpClient.Builder.validatedMediaRedirects(): OkHttpClient.Builder =
    followSslRedirects(false).addNetworkInterceptor(redirectOriginGuard)

/** Bind manifest, segment, audio and range calls from one factory to its source origin. */
internal fun OkHttpClient.Builder.bindMediaOrigin(
    origin: HttpUrl?,
    headers: Map<String, String>,
    cookies: CookieJar = CookieJar.NO_COOKIES
): OkHttpClient.Builder = apply {
    val supplied = headers.filterKeys { it.lowercase() !in requestControlHeaders }
    if (origin != null) {
        addInterceptor { chain ->
            if (origin.isHttps && !chain.request().url.isHttps) {
                throw ProtocolException("A secure media source cannot load cleartext media")
            }
            chain.proceed(chain.request())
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
