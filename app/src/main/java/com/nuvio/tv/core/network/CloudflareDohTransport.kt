package com.nuvio.tv.core.network

// DoH bootstrap adapted from Nuvio Native Legacy by Mauro Trindade (GPL-3.0).

import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xbill.DNS.Address

/** Associates each running DNS family with its current HTTP call. */
internal class DohCancellation {
    @Volatile
    var cancelled: Boolean = false
        private set
    private var current: Call? = null

    fun <T> execute(call: Call, read: (Call) -> T): T {
        synchronized(this) {
            if (cancelled) {
                call.cancel()
                throw IOException("DoH query cancelled")
            }
            current = call
        }
        try {
            return read(call)
        } finally {
            synchronized(this) { current = null }
        }
    }

    fun cancel() {
        val call = synchronized(this) {
            cancelled = true
            current
        }
        call?.cancel()
    }
}

internal data class DohResponse(val wire: ByteArray, val ageSeconds: Long = 0)

internal fun interface DohSender {
    fun exchange(endpoint: Int, wire: ByteArray, timeout: Long, cancellation: DohCancellation): DohResponse
}

internal class CloudflareDohTransport {
    private val clients = CloudflareDns.ENDPOINTS.map { address -> lazy { bootstrapClient(address) } }

    fun send(endpoint: Int, wire: ByteArray, timeout: Long, cancellation: DohCancellation): DohResponse =
        executeDoh(clients[endpoint].value, ENDPOINT, wire, timeout, cancellation)

    fun close() {
        clients.filter { it.isInitialized() }.forEach {
            it.value.dispatcher.cancelAll()
            it.value.connectionPool.evictAll()
        }
    }

    companion object {
        private const val HOST = "cloudflare-dns.com"
        private const val ENDPOINT = "https://cloudflare-dns.com/dns-query"
        private const val MAX_WIRE = 65_535L
        private val DNS_WIRE = "application/dns-message".toMediaType()

        internal fun bootstrapClient(address: String, builder: OkHttpClient.Builder = OkHttpClient.Builder()): OkHttpClient {
            val bytes = Address.toByteArray(address, if (':' in address) Address.IPv6 else Address.IPv4)
            val pinned = InetAddress.getByAddress(bytes)
            return builder.proxy(Proxy.NO_PROXY).retryOnConnectionFailure(false)
                .followRedirects(false).followSslRedirects(false)
                .dns(object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> =
                        if (hostname == HOST) listOf(pinned) else throw CloudflareDns.Unavailable()
                })
                .build()
        }

        internal fun executeDoh(
            client: Call.Factory,
            url: String,
            wire: ByteArray,
            timeout: Long,
            cancellation: DohCancellation,
        ): DohResponse {
            val request = Request.Builder().url(url)
                .header("Accept", DNS_WIRE.toString()).post(wire.toRequestBody(DNS_WIRE)).build()
            val call = client.newCall(request)
            call.timeout().timeout(timeout, TimeUnit.MILLISECONDS)
            return cancellation.execute(call) {
                it.execute().use { response ->
                    val body = response.body ?: throw IOException("Missing DoH response body")
                    if (!response.isSuccessful || body.contentType()?.let { type ->
                            type.type == "application" && type.subtype == "dns-message"
                        } != true) {
                        throw IOException("Invalid DoH HTTP response")
                    }
                    val source = body.source()
                    if (source.request(MAX_WIRE + 1)) throw IOException("DoH response too large")
                    // RFC 9111 §5.1: consider only the first member and ignore invalid values.
                    val age = response.headers.values("Age").firstOrNull()?.substringBefore(',')?.trim()
                    val seconds = if (age.isNullOrEmpty() || age.any { it !in '0'..'9' }) 0L
                        else age.toLongOrNull() ?: Long.MAX_VALUE
                    DohResponse(source.readByteArray(), seconds)
                }
            }
        }
    }
}
