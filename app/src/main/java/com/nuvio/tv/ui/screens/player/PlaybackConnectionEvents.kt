package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import com.nuvio.tv.ui.screens.player.PlaybackAttemptRecord.Resource
import okhttp3.Call
import okhttp3.HttpUrl
import com.nuvio.tv.core.network.sameOrigin
import com.nuvio.tv.core.network.MediaConnectionPhase
import com.nuvio.tv.core.network.MediaConnectionTrace
import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import okhttp3.Connection
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.Protocol
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque

internal class PlaybackConnectionEventListener(
    private val id: Long,
    private val httpPermit: MediaHttpPermit? = null,
    private val trace: MediaConnectionTrace? = null,
    private val mode: AttemptDns = AttemptDns.UNOBSERVED,
    private val hlsOrigin: HttpUrl? = null,
    private val suppliedReferer: Boolean = false,
    private val suppliedOrigin: Boolean = false,
    private val dash: Boolean = false,
    private val command: AttemptCommand? = null,
) : EventListener() {

    private val emitted = AtomicBoolean(false)

    private var callT0 = 0L
    private var dnsT0 = -1L
    private var timing: CallDnsTiming? = null
    private var connT0 = 0L
    private var tlsT0 = 0L

    private var dnsEndT = 0L
    private var connEndT = 0L
    private var headersT = 0L
    private var acqT = 0L

    private var dnsMs = -1L
    private var connMs = -1L
    private var tlsMs = -1L
    private var headersMs = -1L

    private var opens = 0
    private var range: String? = null
    private var host: String? = null
    private var proto: String? = null
    private var inflightAtStart = -1
    private var hostInflightAtStart = -1
    private var code = -1
    private var hops = 0

    private fun now() = SystemClock.elapsedRealtime()

    override fun callStart(call: Call) {
        PlaybackFallbackCalls.started(call)
        callT0 = now()
        val request = call.request()
        range = request.header("Range")
        val reqHost = request.url.host
        host = reqHost
        val before = PlaybackConnectionEvents.enter(reqHost)
        inflightAtStart = before[0]
        hostInflightAtStart = before[1]
        httpPermit?.start(call)
    }

    override fun dnsStart(call: Call, domainName: String) {
        if (call.isCanceled() || emitted.get()) return
        dnsT0 = now()
        if (trace is PlaybackAttemptRecord) {
            val current = timing ?: CallDnsTiming(trace.dnsEvidence, mode).also { timing = it }
            current.start(domainName, dnsT0)
        }
        trace?.network(MediaConnectionPhase.DNS_START, null)
    }

    override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) {
        dnsEndT = now()
        if (call.isCanceled() || emitted.get()) return
        timing?.end(domainName, dnsEndT, inetAddressList.isNotEmpty())
        dnsMs = if (dnsT0 >= 0L && dnsEndT >= dnsT0) dnsEndT - dnsT0 else -1L
        trace?.network(MediaConnectionPhase.DNS_END, null)
    }

    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
        opens += 1
        connT0 = now()
        trace?.network(MediaConnectionPhase.CONNECT, null)
    }

    override fun secureConnectStart(call: Call) {
        tlsT0 = now()
        trace?.network(MediaConnectionPhase.TLS_START, null)
    }

    override fun secureConnectEnd(call: Call, handshake: Handshake?) {
        tlsMs = if (tlsT0 > 0L) (now() - tlsT0).coerceAtLeast(0L) else -1L
        if (handshake != null) trace?.network(MediaConnectionPhase.TLS_END, null)
    }

    override fun connectEnd(
        call: Call,
        inetSocketAddress: InetSocketAddress,
        proxy: Proxy,
        protocol: Protocol?
    ) {
        connEndT = now()
        connMs = if (connT0 > 0L) (connEndT - connT0).coerceAtLeast(0L) else -1L
        if (protocol != null) proto = protocol.toString()
    }

    override fun connectFailed(
        call: Call,
        inetSocketAddress: InetSocketAddress,
        proxy: Proxy,
        protocol: Protocol?,
        ioe: IOException
    ) {
        connMs = if (connT0 > 0L) (now() - connT0).coerceAtLeast(0L) else -1L
        val currentHost = host ?: "unknown"
        val msg = "NET_CONN id=$id connectFailed after ${connMs}ms host=$currentHost errorType=${ioe.javaClass.simpleName}"
        PlaybackConnectionEvents.recordEvent(msg)
    }

    override fun connectionAcquired(call: Call, connection: Connection) {
        acqT = now()
        if (proto == null) proto = connection.protocol().toString()
    }

    override fun responseHeadersEnd(call: Call, response: Response) {
        headersT = now()
        headersMs = if (callT0 > 0L) (headersT - callT0).coerceAtLeast(0L) else -1L
        code = response.code
        trace?.network(MediaConnectionPhase.HEADERS, code)
        if (code in 400..599 && hlsOrigin != null && trace is PlaybackAttemptRecord && !call.isCanceled()) {
            val request = response.request
            val initial = call.request().url
            val resource = if (initial == hlsOrigin) Resource.ENTRY else when (
                initial.encodedPath.substringAfterLast('.', "").lowercase()
            ) {
                "m3u8", "m3u", "mpd" -> Resource.LIST
                "ts", "m4s", "cmfv", "cmfa", "aac" -> Resource.SEGMENT
                "key" -> Resource.KEY
                else -> Resource.UNKNOWN
            }
            trace.route(!dash, resource, code, !hlsOrigin.sameOrigin(request.url), suppliedOrigin,
                request.header("Origin") != null, suppliedReferer, request.header("Referer") != null,
                request.url.isHttps, request.tag(com.nuvio.tv.core.network.FirstTlsRedirect::class.java) != null,
                request.tag(com.nuvio.tv.core.network.TrustedMediaTarget::class.java) != null)
        }
        if (!dash && code == 404 && hlsOrigin != null && trace is PlaybackAttemptRecord && !call.isCanceled()) {
            trace.hlsMiss(!hlsOrigin.sameOrigin(response.request.url), hops,
                suppliedReferer, response.request.header("Referer") != null)
        }
        if (response.isRedirect) hops++
        if (trace is PlaybackAttemptRecord && !call.isCanceled()) {
            trace.range(code, response.request.header("Range"), response.header("Content-Range"), command)
        }
        if (!response.isRedirect) {
            PlaybackConnectionEvents.setResolvedHost(response.request.url.host)
        }
    }

    override fun responseBodyStart(call: Call) {
        if (code in 200..299 && call.request().method != "HEAD") {
            (trace as? PlaybackAttemptRecord)?.firstBodyByte()
        }
    }

    override fun callEnd(call: Call) {
        httpPermit?.finish(call)
        emit("ok")
    }

    override fun callFailed(call: Call, ioe: IOException) {
        httpPermit?.finish(call)
        if (!call.isCanceled() && !emitted.get()) (trace as? PlaybackAttemptRecord)?.dnsEvidence?.failed(now(), ioe)
        emit("failed")
    }

    override fun canceled(call: Call) {
        android.os.Trace.beginSection("Nuvio playback HTTP cancel")
        try { PlaybackFallbackCalls.cancel(call) } finally { android.os.Trace.endSection() }
        emit("canceled")
    }

    private fun emit(outcome: String) {
        if (!emitted.compareAndSet(false, true)) return

        val currentHost = host ?: "unknown"
        if (callT0 > 0L) {
            PlaybackConnectionEvents.exit(currentHost)
        }

        val totalMs = if (callT0 > 0L) (now() - callT0).coerceAtLeast(0L) else -1L
        val rangeLabel = range ?: "none"
        val protoLabel = proto ?: "unknown"
        val preDnsMs = if (dnsT0 > 0L && callT0 > 0L) (dnsT0 - callT0).coerceAtLeast(0L) else -1L
        val routeMs = if (dnsEndT > 0L && connT0 > 0L) (connT0 - dnsEndT).coerceAtLeast(0L) else -1L
        val ttfbMs = if (connEndT > 0L && headersT > 0L) (headersT - connEndT).coerceAtLeast(0L) else -1L
        val acqToHdrMs = if (acqT > 0L && headersT > 0L) (headersT - acqT).coerceAtLeast(0L) else -1L
        val logLine = "NET_CONN id=$id outcome=$outcome pooled=${opens == 0} opens=$opens " +
            "dns=${dnsMs}ms connect=${connMs}ms tls=${tlsMs}ms " +
            "headers=${headersMs}ms total=${totalMs}ms " +
            "preDns=${preDnsMs}ms route=${routeMs}ms ttfb=${ttfbMs}ms acqToHdr=${acqToHdrMs}ms " +
            "inflight=$inflightAtStart hostInflight=$hostInflightAtStart " +
            "code=$code proto=$protoLabel range=$rangeLabel host=$currentHost"
        PlaybackConnectionEvents.recordEvent(logLine)
    }
}

internal object PlaybackConnectionEvents : EventListener.Factory {
    internal class TraceBinding(val trace: MediaConnectionTrace?) {
        // Capture once, when OkHttp constructs the Call. A fallback reuses this same binding.
        val command = (trace as? PlaybackAttemptRecord)?.captureCommand()
    }
    private val bindings = WeakHashMap<Call, TraceBinding>()
    private val seq = AtomicLong(0L)

    private val inflightTotal = AtomicInteger(0)
    private val inflightPerHost = ConcurrentHashMap<String, AtomicInteger>()
    private val recentLogs = ConcurrentLinkedDeque<String>()
    private const val MAX_RECENT_LOGS = 50

    @Volatile private var resolvedServingHost: String? = null
    fun setResolvedHost(host: String?) { resolvedServingHost = host?.takeIf { it.isNotBlank() } }
    fun resolvedHost(): String? = resolvedServingHost
    fun clearResolvedHost() { resolvedServingHost = null }

    fun recordEvent(msg: String) {
        recentLogs.addLast(msg)
        while (recentLogs.size > MAX_RECENT_LOGS) {
            recentLogs.pollFirst()
        }
    }

    fun recentEvents(): List<String> = recentLogs.toList()
    fun clear() {
        recentLogs.clear()
        resolvedServingHost = null
        inflightTotal.set(0)
        inflightPerHost.clear()
    }

    fun enter(host: String): IntArray {
        val hostCounter = inflightPerHost.getOrPut(host) { AtomicInteger(0) }
        val totalBefore = inflightTotal.getAndIncrement().coerceAtLeast(0)
        val hostBefore = hostCounter.getAndIncrement().coerceAtLeast(0)
        return intArrayOf(totalBefore, hostBefore)
    }

    fun exit(host: String) {
        inflightTotal.updateAndGet { if (it > 0) it - 1 else 0 }
        inflightPerHost[host]?.updateAndGet { if (it > 0) it - 1 else 0 }
    }

    override fun create(call: Call): EventListener =
        PlaybackConnectionEventListener(seq.incrementAndGet())

    fun bindingOf(call: Call): TraceBinding? = synchronized(bindings) { bindings[call] }

    fun scopedTo(
        access: MediaHttpAccess, mode: AttemptDns = AttemptDns.UNOBSERVED,
        hlsOrigin: HttpUrl? = null, suppliedReferer: Boolean = false, suppliedOrigin: Boolean = false,
    ): EventListener.Factory = EventListener.Factory { call ->
        // An HTTP/2 fallback inherits the parent Call's record even if the player reopened meanwhile.
        val binding = call.request().tag(TraceBinding::class.java)
            ?: access.connectionTrace?.let { TraceBinding(it()) }
        if (binding != null) synchronized(bindings) { bindings[call] = binding }
        PlaybackConnectionEventListener(seq.incrementAndGet(), access.transportOwner, binding?.trace, mode, hlsOrigin, suppliedReferer, suppliedOrigin,
            access.resource == "DASH", binding?.command)
    }
}
