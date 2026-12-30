package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.data.local.*
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun elapsed(ms: Long) = "%02d:%02d:%02d".format(Locale.ROOT, ms/3600000, ms/60000%60, ms/1000%60)
private fun decimal(ms: Long) = "%.3f s".format(Locale.forLanguageTag("pt-BR"), ms/1000.0)

private fun flowLabel(detail: String): String = when (detail.substringAfter("FLOW ").substringBefore(' ')) {
    "SHORT" -> "Espera breve"
    "DROPS" -> "Descartes de vídeo"
    "AUDIO" -> "Interrupção de áudio"
    "QUIET" -> "Posição e saídas sem avanço"
    "VIDEO" -> "Contador de vídeo parado com áudio em progresso"
    "SOUND" -> "Contador de áudio parado com vídeo em progresso"
    else -> "Observação de reprodução"
}

// Short first screen for photographs. Subsequent pages are stable for filming.
// Keep the visit identifier private. A visible title is a separate, temporary choice.
internal fun playbackLogLines(log: PlaybackLog, usage: UsageItem?, reveal: Boolean): List<String> = buildList {
    val item = usage?.takeIf { it.id == log.visit }
    if (reveal && item != null) {
        add(listOf(usageLabel(item.title),usageLabel(item.source)).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "—" })
    }
    val last = log.attempts.lastOrNull()
    add("${log.kind} · ${last?.engine ?: "—"} · ${log.protocol} · DNS ${last?.observed ?: "—"}")
    add("Sessão ${elapsed(log.duration)} · Assistido ${item?.played?.let(::elapsed) ?: "—"}")
    if (item != null && item.measured) add("${usageVolume(item.bytes)} · ${item.mbps?.let(::rateText) ?: item.state.name}")
    add("Preparações ${log.preparations} · Reaberturas ${log.reopens} · Seleções de fonte ${log.sourceChanges}")
    add("Esperas após iniciar ${log.buffers} · ${decimal(log.waited)} concluídos")
    add("HTTP 404 ${if (log.responses == 0) "—" else log.misses} · Reparos HLS recebidos ${log.recovered}")
    add("Falhas de carga ${log.failures} · Erros do player ${log.errors} · Marcas ${log.marks}")
    log.facts.lastOrNull { it.detail.startsWith("BUFFER ") }?.let { add("Última espera em ${elapsed(it.at)}") }
    log.facts.lastOrNull { it.detail.startsWith("FLOW ") }?.let {
        add("Último indício em ${elapsed(it.at)} · ${flowLabel(it.detail)}")
    }
    if (log.contextPending) add("Contexto posterior incompleto")
    if (log.omitted > 0 || log.preparations > log.attempts.size)
        add("Detalhes limitados · ${log.omitted} eventos/amostras omitidos · ${log.attempts.size} tentativas mantidas")
    fun section(label: String) { add("\u000c$label") }
    section("INCIDENTES E RETOMADAS · desde a abertura")
    val important = log.facts.filter { !it.detail.startsWith("FORMAT ") && !it.detail.startsWith("VIDEO ") &&
        !it.detail.startsWith("AUDIO ") || it.detail == "AUDIO UNDERRUN" }
    if (important.isEmpty()) add("Sem eventos registrados")
    if (log.sourceChanges > 0) add("Desvio desconhecido sem referência comum. Delta local mede posição ao iniciar, não a cena exibida.")
    for (event in important.asReversed()) {
        val text = when {
            event.detail.startsWith("SOURCE ms ") -> "Etapas da troca · " + event.detail
            event.detail.startsWith("SOURCE DEFAULT ") -> "Sem correspondência segura · " + event.detail
            event.detail == "MEDIA LIVE REFILL" -> "Ao vivo · reserva voltou antes do reinício"
            event.detail.startsWith("MEDIA STALL ") -> "Sem avanço · " + event.detail
            event.detail.startsWith("MEDIA ETAG ") -> "Arquivo reaberto · " + event.detail
            event.detail.startsWith("SOURCE USER_DELAY ") -> "Atraso escolhido · " + event.detail
            event.detail.startsWith("SOURCE WINDOW_DELAY ") -> "Atraso estimado · " + event.detail
            event.detail.startsWith("HTTP 404 WAIT ") -> "Espera e previsão de playlist · " + event.detail
            event.detail == "USER MARK" -> "Marcação manual · USER MARK"
            event.detail.startsWith("BUFFER ") -> "Início da espera · " + event.detail
            event.detail.startsWith("READY ") -> "Pronto · " + event.detail
            event.detail.startsWith("FLOW ") -> "${flowLabel(event.detail)} · ${event.detail}"
            event.detail.startsWith("GAP ") -> "Intervalo sem amostra · " + event.detail
            else -> event.detail
        }
        add("+${event.at} ms · #${event.attempt} · $text")
    }
    section("REDE E DNS · tempos desde cada tentativa")
    add("Respostas observadas ${log.responses} · Redirecionamentos ${log.redirects}")
    for (a in log.attempts.asReversed()) {
        add("#${a.id} · ${a.engine} · +${a.start} ms · duração ${a.elapsed} ms")
        add("DNS configurado ${a.dns} · observado ${a.observed ?: "—"} · ${a.lookupMs ?: "—"} ms")
        a.issue?.let { add("DNS $it") }
        add(a.network)
        a.lastHlsMiss?.let { add(it) }
        addAll(a.mediaDetails)
        add("HTTP ${a.responses} · 404 ${a.misses} · mudanças ${a.statuses.joinToString(" → ").ifEmpty { "—" }}")
        add("Primeiro quadro ${a.firstFrame ?: "—"} ms · Espera ${a.waits} ms")
        add("Cargas com erro ${a.failures} · Canceladas ${a.cancelled} · Buscas ${a.seeks} · Ações ${a.actions}")
    }
    section("ÁUDIO E VÍDEO · último formato observado")
    add(log.format)
    add("Decodificadores · ${log.decoder}")
    add("Áudio · ${log.audio}")
    add("Legenda · ${log.subtitle}")
    add("Descartes ${log.dropped ?: "—"} · Interrupções de áudio ${log.underruns ?: "—"}")
    add("Cargas concluídas · ${log.loads}")
    add("FPS e HDR declarados. Contadores não comprovam sincronismo ou saída visível.")
    add(log.device)
    add(log.resources)
    log.facts.filter { it.detail.startsWith("FORMAT ") || it.detail.startsWith("VIDEO ") ||
        it.detail.startsWith("AUDIO ") }.forEach { add("+${it.at} ms #${it.attempt} · ${it.detail}") }
    if (log.samples.isNotEmpty()) {
        section("CONTEXTO · posição e reserva em ms · V/A são contadores")
        for (v in log.samples) add("+${v.at} #${v.attempt} ${v.state} p=${v.position} b=${v.ahead ?: "—"} " +
            "V/A=${v.video ?: "—"}/${v.audio ?: "—"} bytes=${v.bytes} seq=${v.sequence ?: "—"} load=${v.loading ?: "—"}")
    }
}

@Composable
internal fun PlaybackLogDialog(model: PlaybackSettingsViewModel, close: () -> Unit) {
    val scope by model.usageOwner.collectAsState(initial = null)
    val owner = scope ?: return
    if (!model.currentUsageOwner(owner)) return
    key(owner) {
        var rows by remember { mutableStateOf<List<PlaybackLog>?>(null) }
        var usage by remember { mutableStateOf<List<UsageItem>>(emptyList()) }
        var failed by remember { mutableStateOf(false) }
        val coroutine = rememberCoroutineScope()
        LaunchedEffect(owner) {
            try {
                val logs = model.tools.readLogs(owner)
                if (logs.isNotEmpty()) usage = model.usageMeter.read(owner.usageKey())?.items.orEmpty()
                rows = logs
            } catch (_: java.io.IOException) {
                failed = true
            }
        }
        PlaybackLogSheet(rows, usage, failed, close) {
            if (model.currentUsageOwner(owner)) {
                val result = model.tools.clearLogs(owner)
                coroutine.launch { if (result.await()) close() else failed = true }
            }
        }
    }
}

@Composable
internal fun PlaybackLogSheet(
    rows: List<PlaybackLog>?, usage: List<UsageItem>, failed: Boolean,
    close: () -> Unit, clear: () -> Unit,
) {
    var index by remember { mutableIntStateOf(0) }
    var names by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val list = rows.orEmpty()
    val selected = list.getOrNull(index)
    val title = stringResource(R.string.playback_log_title)
    val header = when {
        failed -> stringResource(R.string.plus_save_error)
        rows == null -> "…"
        selected == null -> stringResource(R.string.playback_log_empty)
        else -> {
            val date = SimpleDateFormat("dd/MM HH:mm:ss", Locale.ROOT).format(Date(selected.started))
            "${index+1}/${list.size} · ${selected.version} · ${selected.id.take(8)} · $date · " +
                (selected.end ?: stringResource(R.string.live_trace_partial))
        }
    }
    val lines by key(selected?.id, names) {
        produceState<List<String>>(emptyList()) {
            val reveal = names
            val item = usage.firstOrNull { it.id == selected?.visit }
            if (selected != null) value = withContext(Dispatchers.Default) {
                playbackLogLines(selected, item, reveal)
            }
        }
    }
    TraceReader(title, "${selected?.id}-$names", header, lines, stringResource(R.string.playback_log_help),
        if (list.size > 1) stringResource(R.string.live_trace_next_session) else null,
        { names = false; index = (index+1) % list.size }, close,
        extra = if (selected == null) null else stringResource(if (names) R.string.playback_log_hide else R.string.playback_log_show),
        onExtra = { names = !names }, clear = if (selected == null) null else ({ confirm = true }))
    if (confirm) {
        val cancel = remember { FocusRequester() }
        NuvioDialog(onDismiss = { confirm = false }, title = stringResource(R.string.plus_erase) + " · " + title) {
            SettingsActionRow(stringResource(R.string.usage_back), null, onClick = { confirm = false },
                modifier = Modifier.focusRequester(cancel))
            SettingsActionRow(stringResource(R.string.usage_confirm), null, onClick = {
                clear()
                confirm = false
            })
            LaunchedEffect(Unit) { cancel.requestFocusAfterFrames() }
        }
    }
}
