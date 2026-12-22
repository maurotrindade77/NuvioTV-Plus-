package com.nuvio.tv.ui.screens.player

import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.Call
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** Keep the retry inside open(), before any samples reach the extractor. If the extra
 * exchange fails, return the original terminal 404 to the unchanged HLS policy. Throwing
 * a generic cancellation or timeout here would schedule yet another load in Media3. */
internal class HlsRepairDataSource private constructor(
    private val repair: HlsSegmentRepair,
    private val binding: Binding,
    private val source: OkHttpDataSource,
) : DataSource by source {
    private var original: InvalidResponseCodeException? = null
    private var remaining = -1L
    private var complete = false
    private var overlap: HlsLiveOverlap.Reader? = null

    private class Exchange(val url: okhttp3.HttpUrl, val lease: HlsSegmentRepair.Lease?) {
        val sends = AtomicInteger()
        @Volatile var direct = false
    }

    private class Binding(val client: OkHttpClient, val retryClient: OkHttpClient) : Call.Factory {
        var lease: HlsSegmentRepair.Lease? = null
        var exchange: Exchange? = null
        override fun newCall(request: okhttp3.Request): Call {
            val ticket = lease
            val tag = Exchange(request.url, ticket)
            exchange = tag
            val call = (if (ticket == null) client else retryClient)
                .newCall(request.newBuilder().tag(Exchange::class.java, tag).build())
            if (ticket != null && !ticket.bind(call)) call.cancel()
            return call
        }
    }

    override fun open(dataSpec: DataSpec): Long {
        val version = repair.epoch
        try {
            val length = source.open(dataSpec)
            if (binding.exchange?.direct == true && source.responseCode == 200 &&
                dataSpec.position == 0L && dataSpec.length == -1L && dataSpec.flags == 0) {
                overlap = repair.overlap.begin(dataSpec.uri.toString(), length)
            }
            return length
        } catch (failure: InvalidResponseCodeException) {
            if (failure.responseCode != 404 || binding.exchange?.direct != true) throw failure
            repair.observeDirect(failure)
            source.close()
            try {
                val ticket = repair.reserve(version, dataSpec, failure) ?: throw failure
                binding.lease = ticket
                original = failure
                if (!ticket.ready()) throw failure
                // One loader and one lease. Only a new instruction or a new
                // publication during attempt 3 can admit the final exchange.
                for (attempt in 2..4) {
                    val length = try {
                        source.open(dataSpec)
                    } catch (miss: InvalidResponseCodeException) {
                        if (miss.responseCode != 404 || miss.dataSpec !== dataSpec ||
                            binding.exchange?.direct != true) throw miss
                        source.close()
                        repair.recordDirective(miss)
                        val again = when (attempt) {
                            2 -> ticket.lastChance(miss)
                            3 -> ticket.retryOnEvidence(miss)
                            else -> false
                        }
                        if (!again) throw miss
                        continue
                    }
                    if (!ticket.valid() || length == 0L || source.responseCode != 200) throw failure
                    remaining = length
                    return length
                }
                throw failure
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw failure
            } catch (e: IOException) {
                if (e is InvalidResponseCodeException && e.dataSpec === dataSpec &&
                    binding.exchange?.direct == true && repair.hasDirective(e)) throw e
                // Keep explicit server backoff intact, including its status and headers.
                if (e is InvalidResponseCodeException && e.responseCode in setOf(429,503) &&
                    e.headerFields.keys.any { it.equals("Retry-After",true) }) throw e
                throw failure
            }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val ticket = binding.lease ?: return source.read(buffer,offset,length).also {
            if (it > 0) overlap?.read(buffer,offset,it)
        }
        val failure = checkNotNull(original)
        if (complete) return if (length == 0) 0 else -1
        if (!ticket.valid()) throw failure
        val n = try { source.read(buffer,offset,length) } catch (_: IOException) { throw failure }
        if (!ticket.valid() || (n < 0 && remaining > 0)) throw failure
        if (remaining >= 0 && n > 0) remaining -= n
        if (n < 0 || remaining == 0L) complete = true
        return n
    }

    override fun close() {
        val ticket = binding.lease
        try {
            source.close()
        } finally {
            ticket?.finish(when {
                complete -> "received"
                !ticket.valid() -> "cancelled"
                else -> "unavailable"
            })
            overlap?.closed()
            overlap = null
            binding.lease = null
            binding.exchange = null
            original = null
            remaining = -1L
            complete = false
        }
    }

    class Factory(
        private val repair: HlsSegmentRepair,
        client: OkHttpClient,
        private val configure: (Call.Factory) -> OkHttpDataSource.Factory,
    ) : DataSource.Factory {
        // The tag is local to OkHttp and never becomes a header. Reject redirect hops,
        // range rewrites and transport retries of the speculative GET before sending.
        private val observed = client.newBuilder().addNetworkInterceptor { chain ->
            val request = chain.request()
            val tag = request.tag(Exchange::class.java)
            if (tag != null) {
                tag.direct = tag.sends.incrementAndGet() == 1 && request.url == tag.url &&
                    request.method == "GET" && request.header("Range") == null
                if (tag.lease != null && (!tag.direct || !tag.lease.valid())) throw IOException("HLS repair ended")
            }
            chain.proceed(request)
        }.build()
        private val once = observed.newBuilder().retryOnConnectionFailure(false).apply {
            interceptors().removeAll { it is PlayerPlaybackNetworking.Http2On403Interceptor }
        }.build()

        override fun createDataSource(): DataSource {
            val binding = Binding(observed,once)
            return HlsRepairDataSource(repair,binding,configure(binding).createDataSource())
        }
    }
}
