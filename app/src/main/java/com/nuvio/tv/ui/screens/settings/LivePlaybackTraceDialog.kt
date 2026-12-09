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
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames

@Composable
internal fun LivePlaybackTraceDialog(trace: String, onClose: () -> Unit) {
    val lines = remember(trace) { trace.lineSequence().filter(String::isNotBlank).toList() }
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
            if (lines.isEmpty()) {
                Text(stringResource(R.string.live_trace_empty))
            } else {
                Text(lines.first(), fontFamily = FontFamily.Monospace)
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
