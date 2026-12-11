package com.nuvio.tv.ui.screens.settings

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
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
    val pages = remember(selected) { selected?.events?.chunked(5).orEmpty() }
    var page by remember(selected?.id) { mutableIntStateOf(0) }
    val close = remember { FocusRequester() }
    LaunchedEffect(profile) {
        while (true) {
            val expiry = attempts.mapNotNull { it.expiresAtMs }.minOrNull() ?: break
            delay((expiry - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
            attempts = recentPlaybackAttempts.read(profile)
            index = index.coerceAtMost(attempts.lastIndex.coerceAtLeast(0))
        }
    }
    LaunchedEffect(profile, selected == null) { close.requestFocusAfterFrames() }
    NuvioDialog(
        onDismiss = onClose,
        title = stringResource(R.string.attempt_trace_title),
        subtitle = stringResource(R.string.attempt_trace_help),
        width = 780.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (selected == null) {
                Text(stringResource(R.string.attempt_trace_empty))
            } else {
                val engine = if (selected.engine == AttemptEngine.MEDIA3) "Media3" else "libmpv"
                val dns = when (selected.dns) {
                    AttemptDns.SYSTEM -> stringResource(R.string.attempt_trace_system_dns)
                    AttemptDns.CLOUDFLARE -> "Cloudflare"
                    AttemptDns.UNOBSERVED -> stringResource(R.string.attempt_trace_unobserved)
                }
                Text(stringResource(R.string.attempt_trace_header, index + 1, attempts.size, engine, dns, selected.elapsedMs))
                selected.sessionId?.let {
                    Text(stringResource(R.string.attempt_trace_correlation, it.take(8), selected.id, selected.startedAtElapsedMs),
                        style = MaterialTheme.typography.bodySmall)
                }
                selected.lastAppliedPlaylist?.let {
                    Text(stringResource(R.string.live_trace_applied, it.describe()), style = MaterialTheme.typography.bodySmall)
                }
                for (milestones in listOf(NETWORK_MILESTONES, MEDIA_MILESTONES)) {
                    val summaries = milestones.map { kind ->
                        val timestamp = selected.events.firstOrNull { it.kind == kind }?.atMs
                        val value = if (timestamp == null) stringResource(R.string.attempt_trace_unobserved) else "$timestamp ms"
                        stringResource(kind.label()) + " · " + value
                    }
                    Text(summaries.joinToString("  |  "), style = MaterialTheme.typography.bodySmall)
                }
                pages.getOrNull(page).orEmpty().forEach { event ->
                    val detail = listOfNotNull(
                        event.recovery?.label,
                        event.value?.let { if (event.recovery != null) "waitMs=$it" else it.toString() },
                        event.failure?.describe(),
                        event.livePoint?.describe(),
                    ).joinToString(" · ").takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
                    Text("${event.atMs} ms  ·  ${stringResource(event.kind.label())}$detail",
                        style = MaterialTheme.typography.bodyMedium)
                }
                Text(stringResource(R.string.live_trace_page, page + 1, pages.size))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onClose, modifier = Modifier.focusRequester(close)) {
                    Text(stringResource(R.string.action_close))
                }
                if (attempts.size > 1) {
                    Button(onClick = { index = (index + 1) % attempts.size }) {
                        Text(stringResource(R.string.attempt_trace_next_attempt))
                    }
                }
                if (pages.size > 1) {
                    Button(onClick = { page = (page + 1) % pages.size }) {
                        Text(stringResource(R.string.live_trace_next))
                    }
                }
            }
        }
    }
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
