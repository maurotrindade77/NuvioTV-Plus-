package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.BuildConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.net.ProtocolException
import java.security.MessageDigest

/** One progressive resource per factory. No probes and no transfer of validators between visits. */
internal class ProgressiveRangeCheck(private val entry: HttpUrl) : Interceptor {
    private var validator: ByteArray? = null
    private var size: Long? = null
    private val file = entry.pathSegments.last().substringAfterLast('.', "").lowercase() in VIDEO

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (request.method != "GET" || request.url != entry || (response.code != 200 && response.code != 206)) return response
        val type = response.header("Content-Type").orEmpty().substringBefore(";").trim().lowercase()
        if ("mpegurl" in type || type == "application/dash+xml" || type == "video/mp2t") return response
        val progressive = type.startsWith("video/") || type.startsWith("audio/") || file
        val range = request.header("Range")
        if (!progressive && range == null) return response
        if (response.code == 206 && response.headers.values("Content-Range").size != 1) {
            response.close()
            throw ProtocolException("Ambiguous media byte interval")
        }
        val accepted = accepts(range, response.code, response.header("Content-Range"),
            response.body.contentLength(), if (progressive) response.header("ETag") else null, progressive)
        if (!accepted) {
            response.close()
            throw ProtocolException("Inconsistent media byte interval")
        }
        return response
    }

    @Synchronized
    internal fun accepts(request: String?, code: Int, served: String?, length: Long, tag: String?, track: Boolean = true): Boolean {
        val total = if (code == 206) {
            val asked = RANGE.matchEntire(request.orEmpty())?.groupValues ?: return false
            val interval = CONTENT.matchEntire(served.orEmpty())?.groupValues ?: return false
            val first = interval[1].toLongOrNull() ?: return false
            val last = interval[2].toLongOrNull() ?: return false
            if (first != asked[1].toLongOrNull() || last < first || last == Long.MAX_VALUE) return false
            if (asked[2].isNotEmpty() && last > (asked[2].toLongOrNull() ?: return false)) return false
            if (length >= 0 && length != last - first + 1) return false
            if (interval[3] == "*") null else interval[3].toLongOrNull()?.takeIf { it > last } ?: return false
        } else length.takeIf { it >= 0 }
        // A 200 response is read as an entire representation. Media3 performs the offset skip.
        if (!track) return true
        if (total != null && size != null && total != size) return false
        val strong = tag?.takeIf { it.length in 2..512 && it.first() == '"' && it.last() == '"' }
            ?.let { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()) }
        if (strong != null && validator != null && !strong.contentEquals(validator)) return false
        if (strong != null) validator = strong
        if (total != null) size = total
        return true
    }

    private companion object {
        val VIDEO = setOf("mp4","m4v","mkv","webm","avi","mov","mpg","mpeg")
        val RANGE = Regex("bytes=([0-9]{1,19})-([0-9]{0,19})",RegexOption.IGNORE_CASE)
        val CONTENT = Regex("bytes +([0-9]{1,19})-([0-9]{1,19})/([0-9]{1,19}|[*])",RegexOption.IGNORE_CASE)
    }
}

internal fun OkHttpClient.Builder.checkProgressiveMedia(source: String?) = apply {
    if (BuildConfig.FLAVOR == "full") {
        val url = source?.toHttpUrlOrNull() ?: return@apply
        if (!url.encodedPath.endsWith(".m3u8",true) && !url.encodedPath.endsWith(".mpd",true)) {
            addInterceptor(ProgressiveRangeCheck(url))
        }
    }
}
