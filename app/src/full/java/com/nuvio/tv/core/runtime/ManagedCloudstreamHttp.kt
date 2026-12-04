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
import okhttp3.Cache
import okhttp3.CookieJar
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.RequestBody

private const val VALIDATED_CACHE = "cloudstream_validated_http_cache_v2"

/** Installs the guarded client before extension code can read CloudStream's global Requests. */
internal fun installManagedCloudstreamHttp(
    cacheDir: File,
    cookies: CookieJar,
    transport: OkHttpClient.Builder = OkHttpClient.Builder().withAppDns(),
) {
    val client = transport.cookieJar(cookies)
        .followRedirects(true)
        .validatedMediaRedirects()
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            val original = chain.call().request()
            if (original.url.scheme != request.url.scheme) {
                throw ProtocolException("CloudStream requests cannot redirect to a different scheme")
            }
            val reply = chain.proceed(request)
            val next = reply.header("Location")?.let(request.url::resolve)
            // NiceHttp clones the client and resets followSslRedirects on each call. Suppress
            // the redirect before OkHttp can follow it or store it in the validated cache.
            if (reply.isRedirect && next != null && next.scheme != request.url.scheme) {
                reply.newBuilder().removeHeader("Location").build()
            } else {
                reply
            }
        }
        .cache(Cache(File(cacheDir, VALIDATED_CACHE), 50L * 1024L * 1024L))
        .build()
    app = ValidatedCloudstreamRequests(client, app)
}

private class ValidatedCloudstreamRequests(client: OkHttpClient, defaults: Requests) : Requests(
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
    override suspend fun custom(
        method: String, url: String, headers: Map<String, String>, referer: String?,
        params: Map<String, String>, cookies: Map<String, String>, data: Map<String, String>?,
        files: List<NiceFile>?, json: Any?, requestBody: RequestBody?, allowRedirects: Boolean,
        cacheTime: Int, cacheUnit: TimeUnit, timeout: Long, interceptor: Interceptor?,
        verify: Boolean, responseParser: ResponseParser?,
    ): NiceResponse = super.custom(
        method, url, headers, referer, params, cookies, data, files, json, requestBody,
        allowRedirects, cacheTime, cacheUnit, timeout, interceptor, verify = true, responseParser = responseParser,
    )
}
