package com.nuvio.tv.ui.screens.settings

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.player.AttemptDns
import com.nuvio.tv.ui.screens.player.AttemptEngine
import com.nuvio.tv.ui.screens.player.AttemptEvent
import com.nuvio.tv.ui.screens.player.recentPlaybackAttempts
import kotlinx.coroutines.delay

@Composable
internal fun PlaybackAttemptTraceDialog(profile: Int, onClose: () -> Unit) {
    var attempts by remember(profile) { mutableStateOf(recentPlaybackAttempts.read(profile)) }
    var index by remember(profile) { mutableIntStateOf(0) }
    val selected = attempts.getOrNull(index.coerceAtMost(attempts.lastIndex))
    LaunchedEffect(profile) {
        while (true) {
            if (attempts.isEmpty()) break
            val now = SystemClock.elapsedRealtime()
            val expiry = attempts.minOf { it.expiresAtMs ?: (now + 5000L) }
            delay((expiry - now).coerceAtLeast(1L))
            attempts = recentPlaybackAttempts.read(profile)
            index = index.coerceAtMost(attempts.lastIndex.coerceAtLeast(0))
        }
    }
    val lines = mutableListOf<String>()
    val header = if (selected == null) {
        stringResource(R.string.attempt_trace_empty)
    } else {
        val engine = if (selected.engine == AttemptEngine.MEDIA3) "Media3" else "libmpv"
        val dns = when (selected.dns) {
            AttemptDns.SYSTEM -> stringResource(R.string.attempt_trace_system_dns)
            AttemptDns.CLOUDFLARE -> "Cloudflare"
            AttemptDns.UNOBSERVED -> stringResource(R.string.attempt_trace_unobserved)
        }
        val summary = stringResource(R.string.attempt_trace_header, index + 1, attempts.size, engine, dns, selected.elapsedMs)
        selected.dnsSummary?.let { lines += playbackDnsText(it) }
        selected.summary?.let { d ->
            val linked = attempts.filter { it.id == selected.id || selected.sessionId != null && it.sessionId == selected.sessionId }
            val preparations = linked.maxOf { it.summary?.preparation ?: 1 }
            val reopens = linked.sumOf { it.summary?.counts?.get(AttemptEvent.REOPEN) ?: 0 }
            lines += stringResource(R.string.c21_visit,d.preparation,preparations,linked.size,reopens)
            lines += stringResource(R.string.c21_kept,d.emitted,selected.events.size,d.omitted)
            if (d.omitted > 0 || preparations > linked.size) lines += stringResource(R.string.c21_incomplete)
            @Composable fun time(at: Long?) = at?.let { "$it ms" } ?: stringResource(R.string.attempt_trace_unobserved)
            lines += stringResource(R.string.c21_http,time(d.firstResponse),time(d.finalHeaders),time(d.firstByte))
            val phases = listOf(R.string.c21_preparing,R.string.c21_playing,R.string.c21_paused,
                R.string.c21_seeking,R.string.c21_waiting,R.string.c21_transition,R.string.c21_unknown)
            lines += d.clocks.map { (phase,duration) -> stringResource(phases[phase.ordinal])+" · $duration ms" }
                .joinToString("  |  ")
            lines += d.counts.map { (kind,n) -> stringResource(kind.label())+" × $n" }.joinToString("  |  ")
            listOf(d.firstFailure,d.lastFailure).forEachIndexed { i,event ->
                if (event != null) lines += stringResource(if (i == 0) R.string.c21_first_error else R.string.c21_last_error) +
                    " · "+time(event.atMs)+" · "+(event.failure?.describe() ?: stringResource(event.kind.label()))
            }
            for (seek in d.seeks) {
                val result = seek.outcome?.name ?: stringResource(R.string.attempt_trace_unobserved)
                lines += "#${seek.ordinal} · ${seek.origin} · ${seek.at} ms · ${seek.from} → ${seek.to} ms · $result"+
                    (seek.position?.let { " · $it ms" } ?: "")
                // Keep the first decision and valid interval visible after the timeline rotates.
                listOfNotNull(seek.held, seek.ready, seek.recoveredRange)
                    .filterNot { it in selected.events }.sortedBy { it.atMs }.forEach { event ->
                        val unit = if (event.kind == AttemptEvent.SEEK) " ms" else ""
                        lines += "#${seek.ordinal} · +${event.atMs - seek.at} ms · ${stringResource(event.kind.label())}" +
                            " · ${event.value}$unit · ${event.metrics}"
                    }
            }
        }
        selected.lastAppliedPlaylist?.let { lines += stringResource(R.string.live_trace_applied, it.describe()) }
        for (milestones in listOf(NETWORK_MILESTONES, MEDIA_MILESTONES)) {
            val summaries = milestones.map { kind ->
                val timestamp = selected.events.firstOrNull { it.kind == kind }?.atMs
                val value = if (timestamp == null) stringResource(R.string.attempt_trace_unobserved) else "$timestamp ms"
                stringResource(kind.label()) + " · " + value
            }
            lines += summaries.joinToString("  |  ")
        }
        selected.events.forEach { event ->
            val detail = listOfNotNull(
                event.recovery?.label,
                event.value?.let { if (event.recovery != null) "waitMs=$it" else it.toString() },
                event.metrics,
                event.failure?.describe(),
                event.livePoint?.describe(),
            ).joinToString(" · ").takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
            lines += "${event.atMs} ms  ·  ${stringResource(event.kind.label())}$detail"
        }
        summary + "\n" + stringResource(R.string.attempt_trace_correlation,
            selected.sessionId?.take(8) ?: "unknown", selected.id, selected.startedAtElapsedMs)
    }
    TraceReader(
        stringResource(R.string.attempt_trace_title), selected?.id.toString(), header, lines,
        stringResource(R.string.dns_media_help) + "\n" + stringResource(R.string.attempt_trace_help),
        if (attempts.size > 1) stringResource(R.string.attempt_trace_next_attempt) else null,
        { index = (index + 1) % attempts.size }, onClose
    )
}

private val NETWORK_MILESTONES = listOf(
    AttemptEvent.DNS_END, AttemptEvent.CONNECT, AttemptEvent.TLS_END, AttemptEvent.FIRST_RESPONSE,
)
private val MEDIA_MILESTONES = listOf(AttemptEvent.READY, AttemptEvent.FIRST_FRAME, AttemptEvent.FIRST_AUDIO_CLOCK)

private fun AttemptEvent.label(): Int = when (this) {
    AttemptEvent.OPEN -> R.string.attempt_event_open
    AttemptEvent.DNS_START -> R.string.attempt_event_dns_start
    AttemptEvent.DNS_END -> R.string.attempt_event_dns_end
    AttemptEvent.CONNECT -> R.string.attempt_event_connect
    AttemptEvent.TLS_START -> R.string.attempt_event_tls_start
    AttemptEvent.TLS_END -> R.string.attempt_event_tls_end
    AttemptEvent.FIRST_RESPONSE -> R.string.attempt_event_first_response
    AttemptEvent.HTTP_RESPONSE -> R.string.attempt_event_http_response
    AttemptEvent.READY -> R.string.attempt_event_ready
    AttemptEvent.FIRST_FRAME -> R.string.attempt_event_first_frame
    AttemptEvent.FIRST_AUDIO_CLOCK, AttemptEvent.AUDIO_CLOCK -> R.string.attempt_event_audio_clock
    AttemptEvent.AUDIO_UNDERRUN -> R.string.attempt_event_underrun
    AttemptEvent.BUFFERING -> R.string.attempt_event_buffering
    AttemptEvent.LOADING -> R.string.attempt_event_loading
    AttemptEvent.LOADED -> R.string.attempt_event_loaded
    AttemptEvent.PLAYING -> R.string.attempt_event_playing
    AttemptEvent.PAUSE -> R.string.attempt_event_pause
    AttemptEvent.SEEK -> R.string.attempt_event_seek
    AttemptEvent.NETWORK_CHANGED -> R.string.attempt_event_network_changed
    AttemptEvent.PLAYER_ERROR -> R.string.attempt_event_player_error
    AttemptEvent.LOAD_ERROR -> R.string.attempt_event_load_error
    AttemptEvent.LOAD_CANCELED -> R.string.attempt_event_load_canceled
    AttemptEvent.RECOVERY -> R.string.attempt_event_recovery
    AttemptEvent.RELOAD_SOURCES -> R.string.attempt_event_reload
    AttemptEvent.CONFIRM_SOURCE -> R.string.attempt_event_confirm
    AttemptEvent.REOPEN -> R.string.attempt_event_reopen
    AttemptEvent.SESSION_EXIT -> R.string.attempt_event_exit
    AttemptEvent.MPV_START -> R.string.attempt_event_mpv_start
    AttemptEvent.MPV_PROGRESS -> R.string.attempt_event_mpv_progress
    AttemptEvent.MPV_END, AttemptEvent.END_OF_MEDIA -> R.string.attempt_event_media_end
    AttemptEvent.TERMINAL -> R.string.attempt_event_terminal
    AttemptEvent.CLOSED -> R.string.attempt_event_closed
}
