package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.player.AttemptDns
import com.nuvio.tv.ui.screens.player.DnsIssue
import com.nuvio.tv.ui.screens.player.PlaybackDnsSummary
import com.nuvio.tv.ui.screens.player.TraceResource

@Composable
private fun dnsOffset(ms: Long): String = if (ms < 60000L) stringResource(R.string.dns_elapsed_ms, ms)
    else stringResource(R.string.dns_elapsed_minutes, ms / 60000, ms / 1000 % 60)

@Composable
internal fun playbackDnsText(summary: PlaybackDnsSummary): String {
    val label = stringResource(R.string.dns_attempt_number, summary.number)
    val duration = summary.durationMs
    val completed = summary.completedAtMs
    val measurement = if (duration != null && completed != null) {
        val client = stringResource(when (summary.observed) {
            AttemptDns.SYSTEM -> R.string.dns_media_system
            AttemptDns.CLOUDFLARE -> R.string.dns_media_cloudflare
            AttemptDns.UNOBSERVED -> R.string.dns_media_unknown
        })
        val timing = if (duration == 0L) stringResource(R.string.dns_media_zero)
            else stringResource(R.string.dns_media_duration, duration)
        val offset = if (completed >= 1000) " · " + stringResource(R.string.dns_media_at, dnsOffset(completed)) else ""
        "$client · $timing$offset"
    } else {
        val state = stringResource(if (summary.started) R.string.dns_media_pending else R.string.dns_media_none)
        when (summary.configured) {
            AttemptDns.SYSTEM -> stringResource(R.string.dns_system_active) + " · " + state
            AttemptDns.CLOUDFLARE -> stringResource(R.string.dns_cloudflare_active) + " · " + state
            AttemptDns.UNOBSERVED -> stringResource(R.string.dns_media_unavailable)
        }
    }
    val line = "$label · $measurement"
    val failure = summary.failureAtMs ?: return line
    val issue = stringResource(when (summary.issue) {
        DnsIssue.CAPACITY -> R.string.dns_media_busy
        DnsIssue.NETWORK_CHANGED -> R.string.dns_media_network
        DnsIssue.UNAVAILABLE -> R.string.dns_media_failed
        DnsIssue.UNRESOLVED -> R.string.dns_media_unresolved
        null -> return line
    })
    val resource = when (summary.resource) {
        TraceResource.SEGMENT -> R.string.dns_media_segment
        TraceResource.MANIFEST -> R.string.dns_media_manifest
        TraceResource.KEY -> R.string.dns_media_key
        TraceResource.INITIALIZATION -> R.string.dns_media_init
        TraceResource.MEDIA -> R.string.dns_media_file
        TraceResource.UNKNOWN -> null
    }
    val prefix = if (resource == null) "" else stringResource(resource) + " · "
    return line + "\n" + label + " · " + stringResource(R.string.dns_media_first_error, dnsOffset(failure)) +
        " · " + prefix + issue
}
