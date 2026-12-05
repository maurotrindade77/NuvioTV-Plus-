package com.nuvio.tv.core.runtime

import com.lagradost.cloudstream3.app
import com.lagradost.nicehttp.NiceFile
import com.lagradost.nicehttp.NiceResponse
import com.lagradost.nicehttp.Requests
import com.lagradost.nicehttp.ResponseParser
import com.nuvio.tv.core.network.validatedMediaRedirects
import com.nuvio.tv.core.network.withAppDns
import java.io.File
import java.net.ProtocolException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.RequestBody

private const val VALIDATED_CACHE = "cloudstream_validated_http_cache_v2"

private object CloudstreamSourceResolution : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<CloudstreamSourceResolution>
}

/** The extension's structured loadLinks work can upgrade to HTTPS on other origins. */
internal suspend fun <T> withCloudstreamSourceResolution(block: suspend () -> T): T =
    withContext(CloudstreamSourceResolution) { block() }

/** Installs the guarded client before extension code can read CloudStream's global Requests. */
internal fun installManagedCloudstreamHttp(
    cacheDir: File,
    cookies: CookieJar,
    transport: OkHttpClient.Builder = OkHttpClient.Builder().withAppDns(),
) {
    val base = transport.cookieJar(cookies)
        .validatedMediaRedirects()
        .build()
    // loadLinks executes opaque extension code. Keep HTTPS → HTTP blocked here and let the
    // selected media and the typed add-on stream endpoint carry the authorization they own.
    val sourceClient = base.newBuilder().cache(null).guardCloudstreamSchemes(allowUpgrade = true).build()
    val client = base.newBuilder()
        .followRedirects(true)
        .guardCloudstreamSchemes(allowUpgrade = false)
        .cache(Cache(File(cacheDir, VALIDATED_CACHE), 50L * 1024L * 1024L))
        .build()
    app = ValidatedCloudstreamRequests(client, app, sourceClient)
}

private fun OkHttpClient.Builder.guardCloudstreamSchemes(allowUpgrade: Boolean): OkHttpClient.Builder =
    addNetworkInterceptor { chain ->
        val request = chain.request()
        val original = chain.call().request()
        if (!original.url.canRedirectTo(request.url, allowUpgrade)) {
            throw ProtocolException("CloudStream requests cannot redirect to a different scheme")
        }
        val reply = chain.proceed(request)
        val next = reply.header("Location")?.let(request.url::resolve)
        // NiceHttp resets followSslRedirects on its per-call clone. Keep disallowed hops
        // out of the response before OkHttp can follow them or put them in the cache.
        if (reply.isRedirect && next != null && !request.url.canRedirectTo(next, allowUpgrade)) {
            reply.newBuilder().removeHeader("Location").build()
        } else reply
    }

private fun HttpUrl.canRedirectTo(target: HttpUrl, allowUpgrade: Boolean): Boolean =
    scheme == target.scheme || (allowUpgrade && !isHttps && target.isHttps)

private class ValidatedCloudstreamRequests(
    client: OkHttpClient,
    defaults: Requests,
    sourceClient: OkHttpClient? = null,
) : Requests(
    baseClient = client,
    defaultHeaders = defaults.defaultHeaders,
    defaultReferer = defaults.defaultReferer,
    defaultData = defaults.defaultData,
    defaultCookies = defaults.defaultCookies,
    defaultCacheTime = defaults.defaultCacheTime,
    defaultCacheTimeUnit = defaults.defaultCacheTimeUnit,
    defaultTimeOut = defaults.defaultTimeOut,
    responseParser = defaults.responseParser,
) {
    private val sourceRequests: ValidatedCloudstreamRequests? = sourceClient?.let { ValidatedCloudstreamRequests(it, defaults) }

    override suspend fun custom(
        method: String, url: String, headers: Map<String, String>, referer: String?,
        params: Map<String, String>, cookies: Map<String, String>, data: Map<String, String>?,
        files: List<NiceFile>?, json: Any?, requestBody: RequestBody?, allowRedirects: Boolean,
        cacheTime: Int, cacheUnit: TimeUnit, timeout: Long, interceptor: Interceptor?,
        verify: Boolean, responseParser: ResponseParser?,
    ): NiceResponse {
        val resolving = sourceRequests
        if (resolving != null && allowRedirects && coroutineContext[CloudstreamSourceResolution.Key] != null) {
            return resolving.custom(
                method, url, headers, referer, params, cookies, data, files, json, requestBody,
                allowRedirects, cacheTime, cacheUnit, timeout, interceptor, verify = true, responseParser = responseParser,
            )
        }
        return super.custom(
            method, url, headers, referer, params, cookies, data, files, json, requestBody,
            allowRedirects, cacheTime, cacheUnit, timeout, interceptor, verify = true, responseParser = responseParser,
        )
    }
}
