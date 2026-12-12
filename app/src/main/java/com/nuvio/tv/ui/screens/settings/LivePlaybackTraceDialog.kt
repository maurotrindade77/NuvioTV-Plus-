package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.data.local.SavedLivePlaybackSession
import java.text.DateFormat
import java.util.Date

@Composable
internal fun LivePlaybackTraceDialog(sessions: List<SavedLivePlaybackSession>, onClose: () -> Unit) {
    var index by remember(sessions) { mutableIntStateOf(0) }
    val selected = sessions.getOrNull(index)
    val lines = remember(selected) { selected?.trace.orEmpty().lineSequence().filter(String::isNotBlank).toList() }
    val header = if (selected == null) {
        stringResource(R.string.live_trace_empty)
    } else {
        val date = remember(selected.startedAtEpochMs) {
            selected.startedAtEpochMs?.let { DateFormat.getDateTimeInstance().format(Date(it)) }
        } ?: stringResource(R.string.live_trace_date_unknown)
        val elapsed = selected.durationMs?.let { "$it ms" } ?: stringResource(R.string.attempt_trace_unobserved)
        val status = if (selected.closed) R.string.live_trace_closed else R.string.live_trace_partial
        stringResource(R.string.live_trace_session_summary, index + 1, sessions.size, date, elapsed,
            selected.rebuffers, selected.errors, stringResource(status)) +
            " · " + stringResource(R.string.live_trace_correlation, selected.id.take(8))
    }
    TraceReader(
        stringResource(R.string.live_trace_title), selected?.id.orEmpty(), header, lines,
        stringResource(R.string.live_trace_signal_help),
        if (sessions.size > 1) stringResource(R.string.live_trace_next_session) else null,
        { index = (index + 1) % sessions.size }, onClose
    )
}
