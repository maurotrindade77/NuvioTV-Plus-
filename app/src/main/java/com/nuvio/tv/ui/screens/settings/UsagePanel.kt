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

internal fun rateText(mbps: Double): String = if (mbps > 0 && mbps < 0.01) "< 0,01 Mbps"
    else "%.2f Mbps".format(Locale.forLanguageTag("pt-BR"), mbps)

@Composable
private fun reasonText(reason: UsageReason): String = stringResource(when (reason) {
    UsageReason.NONE -> R.string.usage_complete
    UsageReason.LEGACY -> R.string.usage_legacy
    UsageReason.PAUSED -> R.string.usage_gap
    UsageReason.INTERRUPTED -> R.string.usage_interruption
    UsageReason.CLOCK -> R.string.usage_clock
    UsageReason.LOCAL -> R.string.usage_local
    UsageReason.ENGINE -> R.string.usage_engine
    UsageReason.MISSING -> R.string.usage_missing
    UsageReason.STARTUP -> R.string.usage_startup
    UsageReason.SUBTITLE -> R.string.usage_subtitle
    UsageReason.BEFORE -> R.string.usage_before
})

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
    val current = { model.currentUsageOwner(owner) }
    key(owner) {
        val version by meter.version.collectAsState()
        val ready by meter.ready.collectAsState()
        val enabled by meter.enabled.collectAsState()
        val error by meter.unavailable.collectAsState()
        val interval by meter.appInterval.collectAsState()
        var retry by remember { mutableIntStateOf(0) }
        var failed by remember { mutableStateOf(false) }
        val report by produceState<UsageReport?>(null, version, ready, retry) {
            if (ready && current()) {
                val data = meter.read(owner.usageKey())
                if (current()) {
                    value = data
                    failed = data == null
                }
            }
        }
        val content = report
        if (content == null || !current()) {
            val request = remember { FocusRequester() }
            NuvioDialog(onDismiss = close, title = stringResource(R.string.usage_title)) {
                SettingsActionRow(stringResource(if (failed || error) R.string.usage_retry else R.string.usage_back),
                    stringResource(if (failed || error) R.string.usage_error else R.string.usage_loading),
                    onClick = { if (failed || error) retry++ else close() }, modifier = Modifier.focusRequester(request))
                LaunchedEffect(Unit) { request.requestFocusAfterFrames() }
            }
        } else UsageContent(content, enabled, error,
            { meter.setEnabled(it,current) }, { meter.clear(owner.usageKey(),it,current) }, close,
            visibleInterval(owner,interval), { meter.clearInterval(current) }, owner.profile)
    }
}

internal fun visibleInterval(owner: LiveScope, interval: PlaybackUsageMeter.AppInterval?) =
    interval?.takeIf { owner.profile == 1 && owner.account == it.account }

@Composable
internal fun UsageContent(
    report: UsageReport, enabled: Boolean, error: Boolean, toggle: (Boolean) -> Unit,
    clear: (Boolean) -> Unit, close: () -> Unit,
    interval: PlaybackUsageMeter.AppInterval? = null, clearInterval: () -> Unit = {},
    profile: Int? = null,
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
    var row by remember { mutableStateOf<String?>(null) }
    var confirmation by remember { mutableStateOf<Int?>(null) }
    val focus = remember { FocusRequester() }
    val partial = stringResource(R.string.usage_partial)
    val empty = stringResource(R.string.usage_none)
    val since = report.since
    val unknown = stringResource(R.string.usage_unknown)
    val complete = stringResource(R.string.usage_complete)
    val startText = since?.let { stringResource(R.string.usage_since, stamp(it)) }
    fun volume(day: UsageDay): String = when (day.state) {
        UsageState.EMPTY -> empty
        UsageState.UNKNOWN -> unknown
        UsageState.PARTIAL -> usageVolume(day.bytes) + " · " + partial
        UsageState.MEASURED -> usageVolume(day.bytes) + " · " + complete
    }
    @Composable fun periodInfo(day: UsageDay): String {
        if (day.state == UsageState.EMPTY) return empty
        val exact = if (day.state == UsageState.UNKNOWN) unknown else stringResource(R.string.usage_exact,day.bytes)
        val reason = reasonText(day.reason)
        val failed = stringResource(R.string.usage_failed,usageVolume(day.failed))
        val pending = stringResource(R.string.usage_pending)
        val abandoned = stringResource(R.string.usage_abandoned)
        return listOfNotNull(exact,reason,startText,failed,
            ("$pending · " + usageVolume(day.pending)).takeIf { day.pending > 0 },
            ("$abandoned · " + usageVolume(day.abandoned)).takeIf { day.abandoned > 0 }).joinToString("\n")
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
                val title = stringResource(label) + " · " + volume(day)
                val info = periodInfo(day)
                SettingsActionRow(title, start.format(dates) + " – " + today.format(dates),
                    onClick = { detail = title to info })
            }
            item { Text(stringResource(R.string.usage_months), color = Color.White) }
            items(months) { day ->
                val title = day.date.format(DateTimeFormatter.ofPattern("MM/yyyy")) + " · " + volume(day)
                val info = periodInfo(day)
                Column {
                    SettingsActionRow(title, if (day.date == month) stringResource(R.string.usage_month) else null,
                        onClick = { detail = title to info })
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
                val info = stringResource(R.string.usage_app_info, usageVolume(interval.rx), usageVolume(interval.tx)) + "\n" + stringResource(R.string.usage_lifetime)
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
                    val name = item.title.takeUnless { it.isBlank() || it=="—" || it=="-" } ?: stringResource(R.string.c21_no_title)
                    val source = item.source.ifEmpty { stringResource(R.string.usage_source) }
                    val date = stamp(item.started)
                    val duration = android.text.format.DateUtils.formatElapsedTime(item.played / 1000)
                    val info = stringResource(R.string.usage_detail, duration, item.attempts, source)
                    val status = if (!item.measured) unknown else if (item.partial) partial else complete
                    val reason = when {
                        item.observedMs == null -> stringResource(R.string.usage_old)
                        !item.measured && item.reason == UsageReason.NONE -> reasonText(UsageReason.MISSING)
                        else -> reasonText(item.reason)
                    }
                    val observed = item.observedMs?.let { "$it ms" } ?: stringResource(R.string.usage_unknown_time)
                    val average = item.mbps?.let(::rateText) ?: stringResource(R.string.usage_unavailable)
                    val exact = if (item.measured) stringResource(R.string.usage_exact,item.bytes) else unknown
                    val lines = listOf(exact, listOf(status,reason).distinct().joinToString(" · "), stringResource(R.string.usage_average) + " · " + average,
                        stringResource(R.string.usage_observed) + " · " + observed, info, stringResource(R.string.usage_session))
                        .joinToString("\n")
                    val kind = stringResource(if (item.live) R.string.usage_live else if (item.episode) R.string.usage_episode else R.string.usage_film) + " · "
                    SettingsActionRow(name, "$kind$date · $duration · $source · $status", value = amount,
                        modifier = if (item == report.items.first()) Modifier.focusRequester(first) else Modifier,
                        onClick = { row = item.id; detail = amount to "$name\n$kind$date\n$lines" })
                }
            }
            LaunchedEffect(Unit) { first.requestFocusAfterFrames() }
        }
    }
    detail?.let { (title, body) ->
        val link by produceState<String?>(null,row,profile) {
            val id = row ?: return@produceState
            val ownerId = profile ?: return@produceState
            while (true) {
                val evidence = com.nuvio.tv.ui.screens.player.recentPlaybackAttempts.correlation(ownerId,id)
                value = evidence?.first
                if (evidence == null) break
                val remaining = evidence.second?.minus(android.os.SystemClock.elapsedRealtime()) ?: 5000L
                kotlinx.coroutines.delay(remaining.coerceIn(1L,5000L))
            }
        }
        val correlation = link?.let { stringResource(R.string.live_trace_correlation,it) }
        TraceReader(title, body, "", listOfNotNull(correlation)+body.lines(), stringResource(R.string.usage_help), null, {},
            { detail = null; row = null })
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
