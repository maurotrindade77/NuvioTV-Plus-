package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.data.local.*
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private fun toolLabel(tool: PlayerTool) = when (tool) {
    PlayerTool.MARK -> R.string.plus_mark
    PlayerTool.STATS -> R.string.plus_stats
    PlayerTool.SPEED -> R.string.cd_playback_speed
    PlayerTool.ASPECT -> R.string.cd_aspect_ratio
}

internal fun addonRows(history: ToolHistory, names: Map<String,String>, stages: List<String>): List<String> =
    history.addons.groupBy { Triple(it.key, it.stage, it.versionCode) }.map { (key, rows) ->
        val name = names[key.first] ?: "·"+key.first.takeLast(4)
        val counts = ToolOutcome.entries.joinToString(" / ") { outcome -> rows.count { it.outcome == outcome }.toString() }
        val average = rows.sumOf { it.elapsed } / rows.size
        val dispatch = if (rows.none { it.exchanges != null }) "" else
            " · HTTP " + rows.sumOf { it.exchanges ?: 0 } + " / " + rows.count { it.cache } +
                " / " + rows.count { it.paused } + " / " + rows.count { it.conditional }
        "v${key.third ?: "?"} · $name · ${stages[key.second.ordinal]} · ${rows.size} · $counts · $average ms$dispatch"
    }

@Composable
internal fun PlayerToolSettings(model: PlaybackSettingsViewModel, close: () -> Unit) {
    val scope by model.usageOwner.collectAsState(initial=null)
    val owner = scope ?: return
    if (!model.currentUsageOwner(owner)) return
    key(owner) { PlayerToolSettingsForOwner(model, owner, close) }
}

@Composable
private fun PlayerToolSettingsForOwner(model: PlaybackSettingsViewModel, owner: LiveScope, close: () -> Unit) {
    val tools = model.tools
    val pair by remember(owner) { tools.observe(owner) }.collectAsState(initial=null)
    val settings by remember(owner) { tools.options(owner) }.collectAsState(initial=null)
    val options = settings ?: return
    val (recording,history) = pair ?: return
    val usage by model.usageMeter.enabled.collectAsState()
    val coroutine = rememberCoroutineScope()
    val request = remember { FocusRequester() }
    var reader by remember { mutableStateOf<Boolean?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var resetResult by remember { mutableIntStateOf(0) }
    val resetButton = remember { FocusRequester() }
    var savingRecording by remember { mutableStateOf(false) }
    var failedRecording by remember { mutableStateOf(false) }
    var failedClear by remember { mutableStateOf<Boolean?>(null) }
    var warning by remember { mutableIntStateOf(0) }
    fun save(next: PlayerToolsOptions) {
        if (!model.currentUsageOwner(owner)) return
        warning = if (next.conflict) R.string.plus_conflict else 0
        if (next.valid()) coroutine.launch {
            try { tools.update(owner,next) }
            catch (_: java.io.IOException) { warning = R.string.plus_save_error }
        }
    }
    val buttons = stringResource(R.string.plus_keys).split(',')
    NuvioDialog(onDismiss=close,title=stringResource(R.string.plus_tools)) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=352.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            item {
                SettingsActionRow(stringResource(R.string.plus_record),
                    stringResource(when {
                        failedRecording -> R.string.plus_save_error
                        usage -> R.string.plus_control
                        else -> R.string.plus_paused
                    }),
                    stringResource(if (usage && recording) R.string.plus_active else R.string.plus_off),
                    onClick = {
                        if (!savingRecording && model.currentUsageOwner(owner)) {
                            savingRecording = true
                            failedRecording = false
                            val saved = tools.recording(owner, !recording)
                            coroutine.launch {
                                try {
                                    failedRecording = !saved.await()
                                } finally {
                                    savingRecording = false
                                }
                            }
                        }
                    }, enabled = usage, modifier = Modifier)
            }
            item(key = "reset-diagnostics") {
                SettingsActionRow(stringResource(R.string.plus_reset_diagnostics),
                    stringResource(when {
                        resetting -> R.string.plus_reset_pending
                        resetResult != 0 -> resetResult
                        else -> R.string.plus_reset_summary
                    }),
                    onClick = {
                        if (!resetting && model.currentUsageOwner(owner)) confirmReset = true
                    }, modifier = Modifier.focusRequester(resetButton))
            }
            for (issues in listOf(true,false)) {
                val title = if (issues) R.string.plus_incidents else R.string.plus_addons
                val amount = if (issues) history.incidents.size else history.addons.size
                item {
                    SettingsActionRow(stringResource(title),stringResource(if (issues) R.string.plus_keep else R.string.plus_period),
                        amount.toString(),onClick={ reader=issues },
                        modifier=if (issues) Modifier.focusRequester(request) else Modifier)
                }
                if (amount > 0) item {
                    SettingsActionRow(stringResource(R.string.plus_erase)+" · "+stringResource(title),
                        if (failedClear == issues) stringResource(R.string.plus_save_error) else null,
                        onClick = {
                            if (model.currentUsageOwner(owner)) {
                                val result = tools.clear(owner, issues)
                                coroutine.launch {
                                    if (result.await()) {
                                        failedClear = null
                                        request.requestFocusAfterFrames()
                                    } else failedClear = issues
                                }
                            }
                        })
                }
            }
            item {
                SettingsActionRow(stringResource(R.string.plus_watched),null,
                    stringResource(if (options.dimWatched) R.string.plus_dim else R.string.plus_show),
                    onClick={ save(options.copy(dimWatched=!options.dimWatched)) })
            }
            for (mark in listOf(true,false)) {
                val shortcut = if (mark) options.mark else options.stats
                val title = if (mark) R.string.plus_mark else R.string.plus_stats
                fun assign(next: Shortcut) = save(if (mark) options.copy(mark=next) else options.copy(stats=next))
                item {
                    SettingsActionRow(stringResource(title),if (warning==0) null else stringResource(warning),
                        buttons[shortcut.button.ordinal],onClick={
                            val keys = OptionalButton.entries
                            val next = keys[(shortcut.button.ordinal+1)%keys.size]
                            val candidate = shortcut.copy(button=next)
                            if (next != OptionalButton.NONE && candidate == (if (mark) options.stats else options.mark)) {
                                assign(candidate.copy(button=keys[(next.ordinal+1)%keys.size]))
                                warning = R.string.plus_conflict
                            } else assign(candidate)
                        })
                }
                item {
                    SettingsActionRow(stringResource(title),null,stringResource(if (shortcut.hold) R.string.plus_hold else R.string.plus_press),
                        onClick={ assign(shortcut.copy(hold=!shortcut.hold)) })
                }
            }
            for (tool in options.order) {
                val hidden = tool in options.hidden
                item(key="visible-$tool") {
                    SettingsActionRow(stringResource(toolLabel(tool)),null,
                        stringResource(if (hidden) R.string.plus_show else R.string.plus_hide),
                        onClick={ save(options.copy(hidden=if (hidden) options.hidden-tool else options.hidden+tool)) })
                }
                item(key="move-$tool") {
                    SettingsActionRow(stringResource(R.string.plus_up),stringResource(toolLabel(tool)),
                        onClick={ save(options.move(tool)) })
                }
            }
            item {
                SettingsActionRow(stringResource(R.string.plus_default),null,
                    onClick={ save(PlayerToolsOptions(dimWatched=options.dimWatched)) })
            }
        }
        LaunchedEffect(Unit) { request.requestFocusAfterFrames() }
    }
    if (confirmReset) {
        val cancel = remember { FocusRequester() }
        fun dismiss() {
            confirmReset = false
            coroutine.launch { resetButton.requestFocusAfterFrames() }
        }
        NuvioDialog(onDismiss = ::dismiss, title = stringResource(R.string.plus_reset_diagnostics),
            subtitle = stringResource(R.string.plus_reset_confirm)) {
            SettingsActionRow(stringResource(R.string.usage_back), null,
                onClick = ::dismiss, modifier = Modifier.focusRequester(cancel))
            SettingsActionRow(stringResource(R.string.plus_reset_diagnostics), null, onClick = {
                if (!resetting && model.currentUsageOwner(owner)) {
                    resetting = true
                    val saved = model.clearDiagnostics(owner)
                    coroutine.launch {
                        try {
                            resetResult = if (saved.await()) R.string.plus_reset_done else R.string.plus_reset_error
                        } finally {
                            resetting = false
                        }
                    }
                }
                dismiss()
            })
            LaunchedEffect(Unit) { cancel.requestFocusAfterFrames() }
        }
    }
    if (reader == true) {
        var index by remember { mutableIntStateOf(0) }
        val entries = history.prune(System.currentTimeMillis()).incidents.asReversed()
        val selected = entries.getOrNull(index)
        val date = selected?.let { DateFormat.getDateTimeInstance().format(Date(it.time)) }.orEmpty()
        val status = stringResource(if (selected?.partial==true) R.string.live_trace_partial else R.string.live_trace_closed)
        TraceReader(stringResource(R.string.plus_incidents),selected?.id.orEmpty(),
            if (selected==null) "—" else "v${selected.versionCode ?: "?"} · $date · $status · ${selected.reason}",
            selected?.lines.orEmpty().map { "${it.ms} ms · #${it.attempt} · ${it.fact}" },
            stringResource(R.string.plus_outputs),
            if (entries.size>1) stringResource(R.string.live_trace_next_session) else null,
            { if (entries.isNotEmpty()) index=(index+1)%entries.size },{ reader=null })
    } else if (reader == false) {
        val origins by model.toolOrigins.collectAsState(initial=emptyList())
        val names = remember(origins) { origins.associate { (origin,title) ->
            liveOrigin(owner.binding+"|"+origin).take(16) to title
        } }
        val stages = stringResource(R.string.plus_stages).split(',')
        val rows = remember(history,names,stages) { addonRows(history.prune(System.currentTimeMillis()),names,stages) }
        TraceReader(stringResource(R.string.plus_addons),"addons",stringResource(R.string.plus_period),rows,
            stringResource(R.string.plus_outcomes),null,{},{ reader=null })
    }
}
