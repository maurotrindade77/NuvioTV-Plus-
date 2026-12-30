package com.nuvio.tv.ui.screens.livetv

import com.nuvio.tv.core.streams.supportsStreamResource
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import com.nuvio.tv.ui.components.TvFilterField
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
    guide: TvGuide, search: (String, TvCatalog?) -> Unit, browse: (TvCatalog) -> Unit, open: (LiveChannel, String) -> Unit,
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
    val index by key(guide.origins, guide.catalog, guide.row, guide.visited, guide.lists) {
        produceState<Map<String, List<LiveChannel>>?>(null) {
            value = withContext(Dispatchers.Default) { guide.sportsChannels() }
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val lookup = remember(guide.searchable, guide.catalogs) {
        (guide.searchable + guide.catalogs).distinctBy { it.origin }
    }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var focusKey by rememberSaveable { mutableStateOf<String?>(null) }
    var restore by remember { mutableStateOf(focusKey != null) }
    val zone = remember(now) { ZoneId.systemDefault() }
    val day = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val daily = remember(data.events, zone, day) { data.events.forDay(now, zone) }
    val results = remember(daily, query) { daily.searchSports(query) }
    val selected = chosen?.let { id -> results.find { it.key == id } }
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
        Text(selected.match, color = Color.White, style = MaterialTheme.typography.headlineSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(listOf(selected.competition, selected.start.hour(zone) + " – " + selected.stop.hour(zone),
            if (selected.repeat) "Reprise" else "Programação prevista").filter { it.isNotBlank() }.joinToString("  ·  "),
            color = Color.LightGray)
        val back = remember { FocusRequester() }
        Button(onClick = { close() }, modifier = Modifier.focusRequester(back)) { Text("Voltar à agenda") }
        LaunchedEffect(selected.key) { back.requestFocusAfterFrames() }
        val groups = selected.links(index.orEmpty()).groupBy { it.origin }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(9.dp)) {
            item {
                Text("Na grade  ·  " + selected.channels.joinToString("   /   "), color = accent)
                if (index == null) Text("Verificando canais locais…")
            }
            for ((origin, options) in groups) {
                item(key = "provider-$origin") {
                    Text(guide.origins[origin]?.displayName.orEmpty(), color = Color.White,
                        style = MaterialTheme.typography.titleMedium)
                }
                items(options, key = { it.key }) { channel ->
                    val number = if (options.size > 1) "  ·  Opção ${options.indexOf(channel)+1}" else ""
                    Button(onClick = { launch(channel) }) { Text("Abrir agora  ·  ${channel.title}$number") }
                }
            }
            item { Text("Localizar em outro catálogo", color = Color.LightGray) }
            for (name in selected.channels) {
                item { Button(onClick = { close(); search(name, null) }) { Text("Busca local  ·  $name") } }
                items(lookup.filter { it in guide.searchable }) { target ->
                    Button(onClick = { close(); search(name, target) }) {
                        Text("Buscar $name  ·  ${target.addon.displayName}")
                    }
                }
            }
            items(lookup.filterNot { it in guide.searchable }) { target ->
                Button(onClick = { close(); browse(target) }) { Text("Abrir catálogo  ·  ${target.addon.displayName}") }
            }
        }
        return
    }
    val filters = sportsFilters
    val counts = remember(results, now) { results.sportsCounts(now) }
    fun accepts(event: SportsEvent, id: Int) = when (id) {
        0 -> true
        4 -> event.current(now)
        else -> event.sport == filters[id]
    }
    val schedule = remember(results, filter, now) {
        results.filter { accepts(it, filter) }.sortedBy { if (it.stop <= now) 1 else 0 }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            TvFilterField("Buscar equipe, competição ou canal", query) {
                query = it.take(80)
                focusKey = null
                jobs.launch { list.scrollToItem(0) }
            }
        }
        Button(onClick = { setActive(false) }) { Text("Desativar") }
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 6.dp)) {
        items(filters.size) { i ->
            val count = counts[i]
            Button(onClick = { filter = i; focusKey = null; jobs.launch { list.scrollToItem(0) } },
                colors = ButtonDefaults.colors(containerColor = if (i == filter) Color(0xff145c58) else Color(0xff202d40),
                    contentColor = Color.White)) {
                Text("${filters[i]} ($count)")
            }
        }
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
    if (index == null) {
        Text("Verificando canais locais…", color = Color.LightGray)
        return
    }
    LaunchedEffect(restore, schedule) {
        if (!restore) return@LaunchedEffect
        val pos = schedule.indexOfFirst { it.key == focusKey }
        if (pos >= 0) {
            list.scrollToItem(pos)
            focus.requestFocusAfterFrames()
            restore = false
        }
    }
    LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(7.dp)) {
        items(schedule, key = { it.key }) { event ->
            val matches = remember(event, index) { event.links(index.orEmpty()) }
            val active = event.current(now)
            val direct = matches.singleOrNull()?.takeIf { active && !data.unavailable && !event.repeat &&
                lookup.none { provider -> provider.origin != it.origin } }
            val state = when {
                event.postponed -> "Alteração na grade"
                event.stop <= now -> "Encerrado"
                event.repeat -> "Reprise"
                active -> "Neste horário"
                else -> "A seguir"
            }
            val action = when {
                index == null -> "Ver canais"
                direct != null -> "Abrir canal"
                matches.size > 1 -> "${matches.map { it.origin }.distinct().size} prov.  ·  ${matches.size} opções"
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
                    if (event.competition.isNotBlank()) Text(event.competition, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    Text(event.match, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text("$state  ·  " + event.channels.joinToString("  •  "), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (focused) Color(0xFF173743) else if (active) accent else Color.LightGray,
                        style = MaterialTheme.typography.bodySmall)
                }
                Text(action, modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}
