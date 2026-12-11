package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.data.local.SavedLivePlaybackSession
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import java.text.DateFormat
import java.util.Date

@Composable
internal fun LivePlaybackTraceDialog(sessions: List<SavedLivePlaybackSession>, onClose: () -> Unit) {
    var index by remember(sessions) { mutableIntStateOf(0) }
    val selected = sessions.getOrNull(index)
    val lines = remember(selected) { selected?.trace.orEmpty().lineSequence().filter(String::isNotBlank).toList() }
    val pages = remember(lines) { lines.drop(1).chunked(5) }
    var page by remember(pages) { mutableIntStateOf((pages.size - 1).coerceAtLeast(0)) }
    val closeFocus = remember { FocusRequester() }
    NuvioDialog(
        onDismiss = onClose,
        title = stringResource(R.string.live_trace_title),
        subtitle = stringResource(R.string.live_trace_signal_help),
        width = 760.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (selected == null) {
                Text(stringResource(R.string.live_trace_empty))
            } else {
                val date = remember(selected.startedAtEpochMs) {
                    selected.startedAtEpochMs?.let { DateFormat.getDateTimeInstance().format(Date(it)) }
                } ?: stringResource(R.string.live_trace_date_unknown)
                val elapsed = selected.durationMs?.let { "$it ms" } ?: stringResource(R.string.attempt_trace_unobserved)
                val status = if (selected.closed) R.string.live_trace_closed else R.string.live_trace_partial
                Text(stringResource(R.string.live_trace_session_summary, index + 1, sessions.size, date, elapsed,
                    selected.rebuffers, selected.errors, stringResource(status)))
                if (selected.endedAtEpochMs != null) {
                    Text(stringResource(R.string.live_trace_correlation, selected.id.take(8)),
                        style = MaterialTheme.typography.bodySmall)
                }
                pages.getOrNull(page).orEmpty().forEach { line ->
                    Text(line, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                if (pages.isNotEmpty()) {
                    Text(stringResource(R.string.live_trace_page, page + 1, pages.size))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onClose, modifier = Modifier.focusRequester(closeFocus)) {
                    Text(stringResource(R.string.action_close))
                }
                if (sessions.size > 1) {
                    Button(onClick = { index = (index + 1) % sessions.size }) {
                        Text(stringResource(R.string.live_trace_next_session))
                    }
                }
                if (pages.size > 1) {
                    Button(onClick = { page-- }, enabled = page > 0) {
                        Text(stringResource(R.string.live_trace_previous))
                    }
                    Button(onClick = { page++ }, enabled = page < pages.lastIndex) {
                        Text(stringResource(R.string.live_trace_next))
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { closeFocus.requestFocusAfterFrames() }
}
