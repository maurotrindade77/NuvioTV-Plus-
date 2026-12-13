package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.network.AppDns
import com.nuvio.tv.core.network.CloudflareDns
import java.net.UnknownHostException
import java.lang.ref.WeakReference
import kotlinx.serialization.Serializable
import okhttp3.Dns

internal enum class DnsIssue { CAPACITY, NETWORK_CHANGED, UNAVAILABLE, UNRESOLVED }

@Serializable
internal data class PlaybackDnsSummary(
    val number: Int,
    val configured: AttemptDns,
    val observed: AttemptDns = AttemptDns.UNOBSERVED,
    val started: Boolean = false,
    val completedAtMs: Long? = null,
    val durationMs: Long? = null,
    val failureAtMs: Long? = null,
    val issue: DnsIssue? = null,
    val resource: TraceResource = TraceResource.UNKNOWN
)

internal fun resolverMode(dns: Dns): AttemptDns = when {
    dns === Dns.SYSTEM -> AttemptDns.SYSTEM
    dns is CloudflareDns -> AttemptDns.CLOUDFLARE
    AppDns.isSessionResolver(dns) -> if (AppDns.activeCloudflare) AttemptDns.CLOUDFLARE else AttemptDns.SYSTEM
    else -> AttemptDns.UNOBSERVED
}

/** Owned by a single OkHttp Call. Do not pair either end of overlapping intervals. */
internal class CallDnsTiming(private val evidence: PlaybackDnsEvidence, private val mode: AttemptDns) {
    private var pending: String? = null
    private var at = 0L
    private var depth = 0

    @Synchronized fun start(name: String, now: Long) {
        if (depth++ == 0) {
            at = now
            pending = name
        } else pending = null
        evidence.started(now)
    }

    @Synchronized fun end(name: String, now: Long, hasAddresses: Boolean) {
        if (depth == 0) return
        depth--
        val matches = pending == name
        pending = null
        if (matches && hasAddresses) evidence.completed(at, now, mode)
    }
}

/** Attempt relative times. No destinations, exception messages or headers in the snapshot. */
internal class PlaybackDnsEvidence(private val opened: Long, configured: AttemptDns) {
    private var summary = PlaybackDnsSummary(1, configured)
    private var failedCause: WeakReference<UnknownHostException>? = null
    private var closed = false

    @Synchronized fun started(now: Long) {
        if (!closed && now >= opened && !summary.started) summary = summary.copy(started = true)
    }

    @Synchronized fun completed(start: Long, end: Long, mode: AttemptDns) {
        if (closed || start < opened || end < start || start < 0) return
        val relative = end - opened
        val duration = end - start
        // Earliest completion, then shortest interval, then enum order for exact ties.
        val last = summary.completedAtMs
        if (last != null && (relative > last || (relative == last &&
            (duration > summary.durationMs!! || (duration == summary.durationMs && mode >= summary.observed))))) return
        summary = summary.copy(started = true, completedAtMs = relative, durationMs = duration, observed = mode)
    }

    @Synchronized fun failed(now: Long, error: Throwable, resource: TraceResource = TraceResource.UNKNOWN) {
        if (closed || now < opened) return
        var cause: UnknownHostException? = null
        for (e in generateSequence(error) { it.cause }.take(16)) {
            when (e) {
                is java.util.concurrent.CancellationException -> return
                is CloudflareDns.LookupFailure -> { cause = e; break }
                is UnknownHostException -> cause = e
            }
        }
        val dns = cause ?: return
        val issue = when (dns) {
            is CloudflareDns.Busy -> DnsIssue.CAPACITY
            is CloudflareDns.GenerationLost -> DnsIssue.NETWORK_CHANGED
            is CloudflareDns.Unavailable -> DnsIssue.UNAVAILABLE
            else -> DnsIssue.UNRESOLVED
        }
        val at = now - opened
        if (dns === failedCause?.get()) {
            if (summary.resource == TraceResource.UNKNOWN) summary = summary.copy(resource = resource)
            return
        }
        val first = summary.failureAtMs
        if (first != null && (at > first || (at == first && issue >= summary.issue!!))) return
        failedCause = WeakReference(dns)
        summary = summary.copy(failureAtMs = at, issue = issue, resource = resource)
    }

    @Synchronized fun number(value: Int) { summary = summary.copy(number = value) }
    @Synchronized fun snapshot() = summary
    @Synchronized fun close(): PlaybackDnsSummary {
        closed = true
        failedCause = null
        return summary
    }
}
