package com.nuvio.tv.core.network

import com.google.common.net.InternetDomainName
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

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

// Only an explicitly supplied HTTPS site root is eligible. Never derive a Referer
// from a media URL or normalize a path, userinfo, port, query or fragment away.
private val siteRoot = Regex("https://(?:[a-zA-Z0-9-]+[.])+[a-zA-Z]{2,24}/?")
internal fun publicHlsSite(value: String): Boolean {
    if (value.length > 264 || !siteRoot.matches(value)) return false
    val host = value.removePrefix("https://").removeSuffix("/").lowercase()
    val site = try {
        InternetDomainName.from(host)
    } catch (_: IllegalArgumentException) {
        return false
    }
    return site.isTopPrivateDomain || (host.startsWith("www.") && site.parent().isTopPrivateDomain)
}

// Only data that OkHttp can emit. Never repair an opaque credential or allow control
// characters to be hidden by URL canonicalization. Keep the caller's map immutable.
internal fun mediaHeaders(raw: Map<*, *>?): Map<String, String> {
    if (raw.isNullOrEmpty()) return emptyMap()
    val result = linkedMapOf<String, String>()
    for ((name, field) in raw) {
        val key = (name as? String)?.trim(' ', '\t') ?: continue
        if (key.isEmpty() || key.equals("Range", true) || key.any {
                it !in '!'..'~' || it in "()<>@,;:\\\"/[]?={}"
            }) continue
        val value = (field as? String)?.trim(' ', '\t') ?: continue
        if (value.isEmpty() || value.any { (it < ' ' && it != '\t') || it == '\u007f' }) continue
        result[key] = when {
            value.all { it <= '~' } -> value
            key.equals("Referer", true) || key.equals("Origin", true) -> {
                val url = value.toHttpUrlOrNull() ?: continue
                if (url.encodedUsername.isNotEmpty() || url.encodedPassword.isNotEmpty()) continue
                if (key.equals("Origin", true)) {
                    if (!value.matches(originWithHost)) continue
                    url.toString().removeSuffix("/")
                } else url.toString()
            }
            else -> continue
        }
    }
    return result
}

private val originWithHost = Regex("https?://[^/?#@\\\\\\s]+/?")

// A direct HTTPS delegation is valid for a single Location only. No global CDN allowlist.
internal object FirstTlsRedirect
internal object TrustedMediaTarget

private fun HttpUrl.site(): String? = try {
    val domain = InternetDomainName.from(host)
    if (domain.isUnderPublicSuffix) domain.topPrivateDomain().toString() else null
} catch (_: IllegalArgumentException) { null }

internal fun trustedMediaRoute(source: HttpUrl, target: HttpUrl, firstTlsHop: Boolean): Boolean {
    if (!source.isHttps || !target.isHttps) return false
    if (firstTlsHop) return true
    // Direct segment URLs are only related at standard HTTPS ports. Use the
    // public suffix list (including private registries), never a string suffix.
    if (source.port != 443 || target.port != 443) return false
    val site = source.site() ?: return false
    return site == target.site()
}

/** Bind manifest, segment, audio and range calls from one factory to its source origin. */
internal fun OkHttpClient.Builder.bindMediaOrigin(
    origin: HttpUrl?,
    headers: Map<String, String>,
    cookies: CookieJar = CookieJar.NO_COOKIES,
    httpAccess: MediaHttpAccess = MediaHttpAccess.STRICT,
): OkHttpClient.Builder = apply {
    val httpPermit = httpAccess.permit
    val supplied = mediaHeaders(headers).filterKeys { it.lowercase() !in requestControlHeaders }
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
        val referer = if (origin != null && httpAccess.resource == "HLS") {
            supplied.entries.singleOrNull { it.key.equals("Referer", true) }?.value
        } else null
        // Keep public suffix lookups off the player thread. Evaluate on the network
        // thread, once per factory, and only for a cross-origin read.
        val siteAllowed by lazy { referer != null && publicHlsSite(referer) }
        val adaptive = httpAccess.resource == "HLS" || httpAccess.resource == "DASH"
        val siteOrigin = supplied.entries.singleOrNull { it.key.equals("Origin",true) }?.value
        val page = supplied.entries.singleOrNull { it.key.equals("Referer",true) }?.value
        val publicOrigin by lazy { siteOrigin != null && !siteOrigin.endsWith('/') && publicHlsSite(siteOrigin) }
        val publicPage by lazy {
            page != null && (publicHlsSite(page) || (publicOrigin && siteOrigin != null &&
                listOf("player", "tv", "live", "watch").any {
                    page.removeSuffix("/") == "https://$it." + siteOrigin.removePrefix("https://")
                }))
        }
        addNetworkInterceptor { chain ->
            val request = chain.request()
            val source = origin ?: chain.call().request().url
            val scoped = request.newBuilder()
            val initial = chain.call().request().url
            val first = request.tag(FirstTlsRedirect::class.java) != null && source.sameOrigin(initial)
            val trusted = adaptive && origin != null && !source.sameOrigin(request.url) &&
                (request.method == "GET" || request.method == "HEAD") && (siteOrigin != null || page != null) &&
                (first || initial == request.url) && trustedMediaRoute(source, request.url, first)
            scoped.tag(TrustedMediaTarget::class.java, if (trusted) TrustedMediaTarget else null)
            for ((key, value) in supplied) {
                val sendSite = referer != null && key.equals("Referer", true) && !source.sameOrigin(request.url) &&
                    (request.method == "GET" || request.method == "HEAD") &&
                    siteAllowed && (request.url.isHttps || (!source.isHttps && httpPermit?.active == true))
                val delegate = trusted && ((key.equals("Origin",true) && publicOrigin) ||
                    (key.equals("Referer",true) && publicPage))
                if (source.sameOrigin(request.url) || key.lowercase() in publicMediaHeaders || sendSite || delegate) {
                    scoped.header(key, value)
                } else {
                    scoped.removeHeader(key)
                }
            }
            chain.proceed(scoped.build())
        }
    }
}
