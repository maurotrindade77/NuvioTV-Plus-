package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames

internal data class TracePage(val start: Int, val end: Int)

/** Prefer whole events. Only split a single oversize event, at a measured line boundary. */
internal fun tracePages(text: String, fit: (String) -> Int): List<TracePage> = buildList {
    var start = 0
    while (start < text.length) {
        var end = start
        while (end < text.length) {
            val next = text.indexOf('\n', end).let { if (it < 0) text.length else it }
            val candidate = text.substring(start, next)
            val count = fit(candidate)
            if (count < candidate.length) {
                if (end == start) end = start + count.coerceAtLeast(1)
                break
            }
            end = next
            if (end == text.length) break
            end++
        }
        add(TracePage(start, end))
        start = end
    }
}

/** A form feed starts a new photographed section. Existing readers use plain text. */
internal fun traceSections(text: String, fit: (String) -> Int): List<TracePage> {
    if ('\u000c' !in text) return tracePages(text, fit)
    return buildList {
        var offset = 0
        for (section in text.split('\u000c')) {
            // Measure a bounded chunk once per page instead of repeatedly laying out
            // every prefix of a potentially long sequence of context samples.
            var from = 0
            while (from < section.length) {
                val limit = (from + 2048).coerceAtMost(section.length)
                val count = fit(section.substring(from, limit)).coerceIn(1, limit - from)
                val to = from + count
                val boundary = if (to == section.length || section[to] == '\n') to
                    else section.lastIndexOf('\n', to - 1).takeIf { it > from } ?: to
                val end = if (section.getOrNull(boundary) == '\n') boundary + 1 else boundary
                add(TracePage(offset + from, offset + end))
                from = end
            }
            offset += section.length + 1
        }
    }
}

@Composable
internal fun TraceReader(
    title: String, identity: String, header: String, lines: List<String>, help: String,
    nextRecord: String?, advance: () -> Unit, close: () -> Unit,
    extra: String? = null, onExtra: () -> Unit = {}, clear: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("trace_reading", 0) }
    var size by remember { mutableIntStateOf(prefs.getInt("size", 1).coerceIn(0, 2)) }
    var mono by remember { mutableStateOf(prefs.getBoolean("mono", false)) }
    var menu by remember { mutableStateOf(false) }
    var helping by remember { mutableStateOf(false) }
    val closeFocus = remember { FocusRequester() }
    val textFocus = remember { FocusRequester() }
    val helpFocus = remember { FocusRequester() }
    val sizes = listOf(R.string.trace_compact, R.string.trace_normal, R.string.trace_large)
    val base = MaterialTheme.typography.bodyMedium
    val font = listOf(13, 16, 19)[size]
    val style = base.copy(
        fontSize = font.sp, lineHeight = (font + 5).sp, color = Color.White,
        fontFamily = if (mono) FontFamily.Monospace else base.fontFamily
    )
    val body = if (helping) help else remember(lines) { lines.joinToString("\n") }
    var anchor by remember(identity) { mutableIntStateOf(0) }
    var helpAnchor by remember(helping) { mutableIntStateOf(0) }
    val navigation = remember { mutableStateOf(TraceNavigation(0, listOf(TracePage(0, 0)))) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val measurer = rememberTextMeasurer()
    val dismiss = {
        when {
            menu -> menu = false
            helping -> helping = false
            else -> close()
        }
    }
    NuvioDialog(onDismiss = dismiss, title = title, width = 896.dp, usePlatformDefaultWidth = false,
        contentPadding = 20.dp, contentSpacing = 8.dp) {
        Text(header, color = Color.White, style = MaterialTheme.typography.bodyMedium)
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val width = constraints.maxWidth
            val height = (constraints.maxHeight - with(density) { 4.dp.roundToPx() }).coerceAtLeast(1)
            val pages = remember(body, style, width, height, measurer) {
                traceSections(body) { candidate ->
                    val result = measurer.measure(candidate, style, constraints = Constraints(maxWidth = width))
                    if (result.size.height <= height) candidate.length else {
                        val last = result.getLineForVerticalPosition(height.toFloat())
                        val line = if (result.getLineBottom(last) > height) last - 1 else last
                        result.getLineEnd(line.coerceAtLeast(0))
                    }
                }.ifEmpty { listOf(TracePage(0, 0)) }
            }
            val offset = if (helping) helpAnchor else anchor
            val page = pages.indexOfLast { it.start <= offset }.coerceAtLeast(0)
            val range = pages[page]
            BasicText(body.substring(range.start, range.end).removePrefix("\u000c").removeSuffix("\n"), Modifier.fillMaxWidth(), style)
            SideEffect {
                navigation.value = TraceNavigation(page, pages)
            }
        }
        if (menu) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val selected = remember { FocusRequester() }
                sizes.forEachIndexed { index, label ->
                    ReaderButton(stringResource(label), if (index == size) Modifier.focusRequester(selected) else Modifier) {
                        size = index
                        prefs.edit().putInt("size", index).apply()
                        menu = false
                    }
                }
                listOf(R.string.trace_reading, R.string.trace_technical).forEachIndexed { index, label ->
                    ReaderButton((if (mono == (index == 1)) "✓ " else "") + stringResource(label)) {
                        mono = index == 1
                        prefs.edit().putBoolean("mono", mono).apply()
                        menu = false
                    }
                }
                LaunchedEffect(Unit) { selected.requestFocusAfterFrames() }
            }
        } else {
            val nav = navigation.value
            fun move(delta: Int) {
                val target = nav.pages.getOrNull(nav.index + delta)?.start ?: return
                if (helping) helpAnchor = target else anchor = target
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReaderButton(stringResource(R.string.action_close), Modifier.focusRequester(closeFocus)) { close() }
                if (nextRecord != null && !helping) ReaderButton(nextRecord) { advance() }
                ReaderButton(stringResource(R.string.trace_previous)) { move(-1) }
                Text("${nav.index + 1}/${nav.pages.size}", color = Color.White, style = MaterialTheme.typography.labelMedium)
                ReaderButton(stringResource(R.string.trace_next)) { move(1) }
                ReaderButton(stringResource(R.string.trace_text), Modifier.focusRequester(textFocus)) { menu = true }
                ReaderButton(stringResource(if (helping) R.string.trace_back else R.string.trace_help),
                    Modifier.focusRequester(helpFocus)) { helping = !helping }
                if (!helping && extra != null) ReaderButton(extra, Modifier, onExtra)
                if (!helping && clear != null) ReaderButton(stringResource(R.string.plus_erase), Modifier, clear)
            }
        }
    }
    var wasHelping by remember { mutableStateOf(false) }
    var returning by remember { mutableStateOf(false) }
    LaunchedEffect(menu, helping, nextRecord == null) {
        if (menu) returning = true
        else {
            val target = when {
                returning -> textFocus
                helping || wasHelping -> helpFocus
                else -> closeFocus
            }
            target.requestFocusAfterFrames()
            wasHelping = helping
            returning = false
        }
    }
}

private data class TraceNavigation(val index: Int, val pages: List<TracePage>)

@Composable
private fun ReaderButton(label: String, modifier: Modifier = Modifier, action: () -> Unit) {
    Button(onClick = action, modifier = modifier, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
        scale = ButtonDefaults.scale(focusedScale = 1f)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}
