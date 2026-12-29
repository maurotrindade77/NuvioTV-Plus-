package com.nuvio.tv.ui.screens.livetv

import com.nuvio.tv.core.streams.supportsStreamResource
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.*
import com.nuvio.tv.data.local.LiveChannel
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import kotlinx.coroutines.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun TvGuide.sportsChannels() = channelIndex().map { it.channel }.filter {
    val base = origins[it.origin]?.baseUrl.orEmpty()
    (base.startsWith("https://") || base.startsWith("http://")) &&
        it.type.lowercase() in setOf("tv", "channel") && it.safeToSave() &&
        origins[it.origin]?.let { addon -> addon.enabled && addon.supportsStreamResource(it.type, it.id) } == true
}.groupBy { broadcasterKey(it.title) }.filterKeys { it.isNotBlank() }

internal fun SportsEvent.links(index: Map<String, List<LiveChannel>>) =
    channels.flatMap { index[broadcasterKey(it)].orEmpty() }.distinctBy { it.key }

private val clock = DateTimeFormatter.ofPattern("HH:mm")
private val accent = Color(0xFF61EAC0)
private fun Long.hour(zone: ZoneId) = clock.format(Instant.ofEpochMilli(this).atZone(zone))

@Composable
internal fun SportsPanel(
    guide: TvGuide, search: (String) -> Unit, open: (LiveChannel, String) -> Unit,
    source: SportsSource = hiltViewModel<SportsViewModel>().schedule,
) {
    val scope = guide.scope ?: return
    val jobs = rememberCoroutineScope()
    var enabled by remember(scope) { mutableStateOf<Boolean?>(null) }
    var data by remember(scope) { mutableStateOf(Schedule()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(scope) { enabled = source.enabled(scope) }
    fun setActive(value: Boolean) {
        jobs.launch {
            source.change(scope, value)
            enabled = value
            data = Schedule()
        }
    }
    if (enabled == null) return
    if (enabled != true) {
        Text("Veja partidas, horários locais e emissoras da programação brasileira.", color = Color.White)
        Text("Ao ativar, este perfil consulta o guia XMLTV público riverpso/epg no GitHub. A agenda não envia seus canais, favoritos ou dados de conta. A cobertura pode incluir reprises e sofrer alterações.",
            color = Color.LightGray, modifier = Modifier.fillMaxWidth(.82f))
        Button(onClick = { setActive(true) }) { Text("Ativar agenda") }
        return
    }
    LaunchedEffect(scope, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            do {
                now = System.currentTimeMillis()
                if (data.retry <= now && !data.unavailable) data = source.load(scope)
                delay(60000 - System.currentTimeMillis() % 60000)
            } while (isActive)
        }
    }
    val index by produceState(emptyMap<String, List<LiveChannel>>(), guide.origins, guide.catalog, guide.row, guide.visited, guide.lists) {
        value = withContext(Dispatchers.Default) { guide.sportsChannels() }
    }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var focusKey by rememberSaveable { mutableStateOf<String?>(null) }
    var restore by remember { mutableStateOf(focusKey != null) }
    val zone = remember(now) { ZoneId.systemDefault() }
    val daily = remember(data, zone, now) { data.events.forDay(now, zone) }
    val selected = daily.find { it.key == chosen }
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    var lastOpen by remember { mutableLongStateOf(-1000L) }
    fun launch(channel: LiveChannel) {
        val elapsed = android.os.SystemClock.elapsedRealtime()
        if (elapsed - lastOpen < 1000 || lifecycle.currentState != Lifecycle.State.RESUMED) return
        lastOpen = elapsed
        val base = guide.origins[channel.origin]?.baseUrl ?: return
        open(channel.copy(shortcutProfile = scope.profile), base)
    }
    fun close() { chosen = null; restore = true }
    if (selected != null) {
        BackHandler { close() }
        Text(selected.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val back = remember { FocusRequester() }
        Button(onClick = { close() }, modifier = Modifier.focusRequester(back)) { Text("Voltar à agenda") }
        LaunchedEffect(Unit) { back.requestFocusAfterFrames() }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(8.dp)) {
            items(selected.links(index), key = { it.key }) { channel ->
                Button(onClick = { launch(channel) }) { Text("Abrir canal agora  ·  ${channel.title}  ·  ${channel.addon}") }
            }
            items(selected.channels) { name ->
                Button(onClick = { close(); search(name) }) { Text("Buscar canal  ·  $name") }
            }
        }
        return
    }
    val schedule = daily.filter { when (filter) {
        1 -> it.football
        2 -> it.current(now)
        else -> true
    } }.sortedBy { if (it.stop <= now) 1 else 0 }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf("Todos", "Futebol", "Neste horário").forEachIndexed { i, label ->
            Button(onClick = { filter = i; focusKey = null; jobs.launch { list.scrollToItem(0) } }) {
                Text(if (i == filter) "• $label" else label)
            }
        }
        Spacer(Modifier.weight(1f))
        Button(onClick = { setActive(false) }) { Text("Desativar") }
    }
    val stamp = if (data.updated > 0) "  ·  Atualizada às ${data.updated.hour(zone)}" else ""
    Text(when {
        data.unavailable -> "Guia indisponível. Confira os horários.$stamp"
        data.updated == 0L -> "Carregando agenda…"
        schedule.isEmpty() -> "Sem eventos nesta seleção.$stamp"
        else -> "Programação prevista  ·  Horário local$stamp  ·  Pode incluir reprises"
    }, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
    if (data.unavailable && now >= data.retry) {
        Button(onClick = { jobs.launch { data = source.load(scope) } }) { Text("Consultar novamente") }
    }
    LaunchedEffect(restore, schedule) {
        val pos = schedule.indexOfFirst { it.key == focusKey }
        if (restore && pos >= 0) {
            list.scrollToItem(pos)
            focus.requestFocusAfterFrames()
            restore = false
        }
    }
    LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(7.dp)) {
        items(schedule, key = { it.key }) { event ->
            val matches = remember(event, index) { event.links(index) }
            val active = event.current(now)
            val direct = matches.singleOrNull()?.takeIf { active && !data.unavailable && !event.repeat }
            val state = when {
                event.postponed -> "Alteração na grade"
                event.stop <= now -> "Encerrado"
                event.repeat -> "Reprise"
                active -> "Neste horário"
                else -> "A seguir"
            }
            val action = when {
                direct != null -> "Abrir canal"
                matches.isEmpty() -> "Buscar"
                else -> "Ver canais"
            }
            var focused by remember { mutableStateOf(false) }
            Button(onClick = {
                focusKey = event.key
                if (direct != null && event.current(System.currentTimeMillis())) launch(direct)
                else chosen = event.key
            }, modifier = Modifier.fillMaxWidth().then(if (restore && event.key == focusKey) Modifier.focusRequester(focus) else Modifier)
                .onFocusChanged { focused = it.isFocused; if (focused) focusKey = event.key },
                shape = ButtonDefaults.shape(shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)),
                colors = ButtonDefaults.colors(containerColor = Color(0xFF1B2431), contentColor = Color.White,
                    focusedContainerColor = accent, focusedContentColor = Color(0xFF0C2223)),
                scale = ButtonDefaults.scale(focusedScale = 1.01f)) {
                Text(event.start.hour(zone), fontWeight = FontWeight.Bold, modifier = Modifier.width(68.dp))
                Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
                    Text(event.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text("$state  ·  " + event.channels.joinToString("  •  "), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (focused) Color(0xFF173743) else if (active) accent else Color.LightGray,
                        style = MaterialTheme.typography.bodySmall)
                }
                Text(action, modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}
