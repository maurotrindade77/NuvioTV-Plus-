package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.BuildConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.net.ProtocolException
import java.security.MessageDigest

internal enum class IntervalIssue { RANGE, SIZE, ETAG }
internal class MediaIntervalFailure(val reason: IntervalIssue) : ProtocolException("Media interval: $reason")

/** One progressive resource per factory. No probes and no transfer of validators between visits. */
internal class ProgressiveRangeCheck(
    private val entry: HttpUrl,
    private val commandOf: (PlaybackConnectionEvents.TraceBinding) -> AttemptCommand? = { null },
) : Interceptor {
    private var validator: ByteArray? = null
    private var size: Long? = null
    private var minimumSize = 0L
    // Parallel reads may go directly to the final CDN URL of the checked GET.
    // Limit this to the exact destination learned in this factory, never a host.
    @Volatile private var resolved: HttpUrl? = null
    private val file = entry.pathSegments.last().substringAfterLast('.', "").lowercase() in VIDEO

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (request.method != "GET" || (request.url != entry && request.url != resolved) ||
            (response.code != 200 && response.code != 206)) return response
        val type = response.header("Content-Type").orEmpty().substringBefore(";").trim().lowercase()
        if ("mpegurl" in type || type == "application/dash+xml" || type == "video/mp2t") return response
        val progressive = type.startsWith("video/") || type.startsWith("audio/") || file
        val range = request.header("Range")
        if (!progressive && range == null) return response
        val issue = if (response.code == 206 && response.headers.values("Content-Range").size != 1)
            IntervalIssue.RANGE
        else validate(range, response.code, response.header("Content-Range"),
            response.body.contentLength(), if (progressive) response.header("ETag") else null, progressive)
        val call = chain.call()
        if (issue == null && !call.isCanceled() && request.url == entry && progressive) {
            resolved = response.request.url
        }
        if (!call.isCanceled() && (issue != null || range != null && response.networkResponse != null)) {
            val binding = PlaybackConnectionEvents.bindingOf(call)
            if (binding != null) {
                val record = binding.trace as? PlaybackAttemptRecord
                record?.checkedRange(commandOf(binding), response.code, range, response.header("Content-Range"), issue)
            }
        }
        if (issue != null) {
            response.close()
            throw MediaIntervalFailure(issue)
        }
        return response
    }

    internal fun accepts(request: String?, code: Int, served: String?, length: Long, tag: String?, track: Boolean = true) =
        validate(request,code,served,length,tag,track) == null

    @Synchronized
    private fun validate(request: String?, code: Int, served: String?, length: Long, tag: String?, track: Boolean): IntervalIssue? {
        var endExclusive = 0L
        val total = if (code == 206) {
            val asked = RANGE.matchEntire(request.orEmpty())?.groupValues ?: return IntervalIssue.RANGE
            val interval = CONTENT.matchEntire(served.orEmpty())?.groupValues ?: return IntervalIssue.RANGE
            val first = interval[1].toLongOrNull() ?: return IntervalIssue.RANGE
            val last = interval[2].toLongOrNull() ?: return IntervalIssue.RANGE
            if (first != asked[1].toLongOrNull() || last < first || last == Long.MAX_VALUE) return IntervalIssue.RANGE
            if (asked[2].isNotEmpty() && last > (asked[2].toLongOrNull() ?: return IntervalIssue.RANGE)) return IntervalIssue.RANGE
            if (length >= 0 && length != last - first + 1) return IntervalIssue.RANGE
            endExclusive = last + 1L
            if (interval[3] == "*") null else interval[3].toLongOrNull()?.takeIf { it > last } ?: return IntervalIssue.RANGE
        } else length.takeIf { it >= 0 }
        // A 200 response is read as an entire representation. Media3 performs the offset skip.
        if (!track) return null
        if (total != null && size != null && total != size) return IntervalIssue.SIZE
        // A wildcard full length does not invalidate a previously proven bound.
        if (endExclusive > (size ?: Long.MAX_VALUE) || (total != null && total < minimumSize)) return IntervalIssue.SIZE
        val strong = tag?.takeIf { it.length in 2..512 && it.first() == '"' && it.last() == '"' }
            ?.let { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()) }
        if (strong != null && validator != null && !strong.contentEquals(validator)) return IntervalIssue.ETAG
        if (strong != null) validator = strong
        if (total != null) size = total
        minimumSize = maxOf(minimumSize, endExclusive)
        return null
    }

    private companion object {
        val VIDEO = setOf("mp4","m4v","mkv","webm","avi","mov","mpg","mpeg")
        val RANGE = Regex("bytes=([0-9]{1,19})-([0-9]{0,19})",RegexOption.IGNORE_CASE)
        val CONTENT = Regex("bytes +([0-9]{1,19})-([0-9]{1,19})/([0-9]{1,19}|[*])",RegexOption.IGNORE_CASE)
    }
}

internal fun OkHttpClient.Builder.checkProgressiveMedia(
    source: String?,
    commandOf: (PlaybackConnectionEvents.TraceBinding) -> AttemptCommand? = { null },
) = apply {
    if (BuildConfig.FLAVOR == "full") {
        val url = source?.toHttpUrlOrNull() ?: return@apply
        if (!url.encodedPath.endsWith(".m3u8",true) && !url.encodedPath.endsWith(".mpd",true)) {
            addInterceptor(ProgressiveRangeCheck(url, commandOf))
        }
    }
}
