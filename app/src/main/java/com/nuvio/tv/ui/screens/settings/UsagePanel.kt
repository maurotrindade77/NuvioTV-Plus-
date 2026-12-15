package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.data.local.*
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun usageVolume(bytes: Long): String {
    val locale = Locale.forLanguageTag("pt-BR")
    return when {
        bytes < 10_000 -> "$bytes B"
        bytes < 1_000_000_000 -> "%.2f MB".format(locale, bytes / 1e6)
        else -> "%.2f GB".format(locale, bytes / 1e9)
    }
}

private fun stamp(time: Long) = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))

@Composable
internal fun UsageEntry(open: () -> Unit) {
    SettingsActionRow(stringResource(R.string.usage_title), stringResource(R.string.usage_summary), onClick = open)
}

@Composable
internal fun UsagePanel(model: PlaybackSettingsViewModel, close: () -> Unit) {
    val scope by model.usageOwner.collectAsState(initial = null)
    val meter = model.usageMeter
    val owner = scope ?: return
    key(owner) {
        val version by meter.version.collectAsState()
        val enabled by meter.enabled.collectAsState()
        val error by meter.unavailable.collectAsState()
        val interval by meter.appInterval.collectAsState()
        val report by produceState<UsageReport?>(null, owner, version) { value = meter.read(owner) }
        UsageContent(report ?: UsageReport(null, emptyList(), emptyList(), false), enabled, error,
            meter::setEnabled, { meter.clear(owner, it) }, close,
            interval?.takeIf { owner.startsWith("1:") }, meter::clearInterval)
    }
}

@Composable
internal fun UsageContent(
    report: UsageReport, enabled: Boolean, error: Boolean, toggle: (Boolean) -> Unit,
    clear: (Boolean) -> Unit, close: () -> Unit,
    interval: PlaybackUsageMeter.AppInterval? = null, clearInterval: () -> Unit = {},
) {
    val today = LocalDate.now()
    val month = today.withDayOfMonth(1)
    val periods = listOf(
        R.string.usage_week to today.minusDays(today.dayOfWeek.value - 1L),
        R.string.usage_months to month.minusMonths(11),
        R.string.usage_year to today.withDayOfYear(1),
        R.string.usage_today to today,
        R.string.usage_month to month,
    )
    val dates = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    val months = (0L..11L).map {
        val from = month.minusMonths(it)
        report.period(from, from.plusMonths(1))
    }
    val max = months.maxOf { it.bytes }.coerceAtLeast(1)
    var history by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmation by remember { mutableStateOf<Int?>(null) }
    val focus = remember { FocusRequester() }
    val partial = stringResource(R.string.usage_partial)
    val empty = stringResource(R.string.usage_none)
    val since = report.since
    fun volume(day: UsageDay, end: LocalDate): String = when {
        since == null || since >= end.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() -> empty
        day.partial && day.bytes == 0L -> partial
        day.partial -> usageVolume(day.bytes) + " · " + partial
        else -> usageVolume(day.bytes)
    }
    NuvioDialog(onDismiss = close, title = stringResource(R.string.usage_title),
        subtitle = when {
            error -> stringResource(R.string.usage_error)
            !enabled -> stringResource(R.string.usage_paused)
            since != null -> stringResource(R.string.usage_since, stamp(since))
            else -> empty
        }, width = 860.dp, usePlatformDefaultWidth = false, contentPadding = 20.dp, contentSpacing = 8.dp) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                SettingsActionRow(stringResource(R.string.usage_recent), stringResource(R.string.usage_summary),
                    modifier = Modifier.focusRequester(focus), onClick = { history = true })
            }
            items(periods) { (label, start) ->
                val day = report.period(start, today.plusDays(1))
                val title = stringResource(label) + " · " + volume(day, today.plusDays(1))
                val extra = stringResource(R.string.usage_failed, usageVolume(day.failed))
                val exact = stringResource(R.string.usage_exact, day.bytes)
                SettingsActionRow(title, start.format(dates) + " – " + today.format(dates),
                    onClick = { detail = title to "$exact\n$extra" })
            }
            item { Text(stringResource(R.string.usage_months), color = Color.White) }
            items(months) { day ->
                val end = day.date.plusMonths(1)
                val title = day.date.format(DateTimeFormatter.ofPattern("MM/yyyy")) + " · " + volume(day, end)
                val exact = stringResource(R.string.usage_exact, day.bytes)
                val extra = stringResource(R.string.usage_failed, usageVolume(day.failed))
                Column {
                    SettingsActionRow(title, if (day.date == month) stringResource(R.string.usage_month) else null,
                        onClick = { detail = title to "$exact\n$extra" })
                    if (day.bytes > 0) Box(Modifier.height(5.dp).fillMaxWidth(day.bytes.toFloat() / max)
                        .background(if (day.date == month) Color.Cyan else Color.LightGray))
                }
            }
            item {
                SettingsActionRow(stringResource(if (enabled) R.string.usage_pause else R.string.usage_resume),
                    stringResource(R.string.usage_help), onClick = { toggle(!enabled) })
            }
            if (interval != null) item {
                val caption = stringResource(R.string.usage_app)
                val intervalText = stamp(interval.start) + " – " + stamp(interval.end)
                val info = stringResource(R.string.usage_app_info, usageVolume(interval.rx), usageVolume(interval.tx))
                SettingsActionRow(caption, intervalText, value = usageVolume(interval.rx + interval.tx),
                    onClick = { detail = caption to "$intervalText\n$info" })
            }
            if (interval != null) item {
                SettingsActionRow(stringResource(R.string.usage_reset_interval), null, onClick = { confirmation = R.string.usage_reset_interval })
            }
            item { SettingsActionRow(stringResource(R.string.usage_titles), null, onClick = { confirmation = R.string.usage_titles }) }
            item { SettingsActionRow(stringResource(R.string.usage_erase), null, onClick = { confirmation = R.string.usage_erase }) }
        }
        LaunchedEffect(Unit) { focus.requestFocusAfterFrames() }
    }
    if (history) {
        val first = remember { FocusRequester() }
        NuvioDialog(onDismiss = { history = false }, title = stringResource(R.string.usage_recent),
            width = 860.dp, usePlatformDefaultWidth = false) {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (report.items.isEmpty()) item {
                    SettingsActionRow(stringResource(R.string.usage_back), empty, onClick = { history = false },
                        modifier = Modifier.focusRequester(first))
                }
                items(report.items, key = { it.id }) { item ->
                    val amount = if (item.measured) usageVolume(item.bytes) else stringResource(R.string.usage_unknown)
                    val name = item.title.ifEmpty { "—" }
                    val source = item.source.ifEmpty { stringResource(R.string.usage_source) }
                    val date = stamp(item.started)
                    val duration = android.text.format.DateUtils.formatElapsedTime(item.played / 1000)
                    val info = stringResource(R.string.usage_detail, duration, item.attempts, source)
                    val status = if (item.partial) partial else stringResource(R.string.usage_complete)
                    val kind = if (item.live) stringResource(R.string.usage_live) + " · " else ""
                    SettingsActionRow(name, "$kind$date · $duration · $source · $status", value = amount,
                        modifier = if (item == report.items.first()) Modifier.focusRequester(first) else Modifier,
                        onClick = { detail = amount to "$name\n$kind$date\n$info\n$status" })
                }
            }
            LaunchedEffect(Unit) { first.requestFocusAfterFrames() }
        }
    }
    detail?.let { (title, body) ->
        TraceReader(title, body, "", body.lines(), stringResource(R.string.usage_help), null, {}, { detail = null })
    }
    confirmation?.let { action ->
        val cancel = remember { FocusRequester() }
        NuvioDialog(onDismiss = { confirmation = null },
            title = stringResource(action)) {
            SettingsActionRow(stringResource(R.string.usage_back), null, onClick = { confirmation = null },
                modifier = Modifier.focusRequester(cancel))
            SettingsActionRow(stringResource(R.string.usage_confirm), null, onClick = {
                if (action == R.string.usage_reset_interval) clearInterval() else clear(action == R.string.usage_titles)
                confirmation = null
            })
            LaunchedEffect(Unit) { cancel.requestFocusAfterFrames() }
        }
    }
}
