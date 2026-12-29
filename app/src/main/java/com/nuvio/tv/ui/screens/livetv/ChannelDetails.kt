package com.nuvio.tv.ui.screens.livetv

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.*
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.streams.supportsStreamResource
import com.nuvio.tv.data.local.*
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.repository.ChannelMeta
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

internal fun channelRoute(raw: String?, base: String?, id: String?, type: String?): LiveChannel? {
    if (raw == null || base == null || !(base.startsWith("https://") || base.startsWith("http://"))) return null
    return runCatching { kotlinx.serialization.json.Json.decodeFromString<LiveChannel>(raw) }.getOrNull()
        ?.takeIf { it.id == id && it.type == type && it.type.lowercase() in setOf("tv", "channel") &&
            it.origin == liveOrigin(base) && it.safeToSave() && it.routeScope != null }
}

internal fun LiveChannel.eligible(shelf: ChannelShelf): Addon? =
    shelf.origins[origin]?.takeIf { it.enabled && liveOrigin(it.baseUrl) == origin &&
        routeScope != null && routeScope == shelf.scope?.routeKey && safeToSave() }

internal fun LiveChannel.playable(provider: Addon?, details: ChannelMeta?): Boolean =
    provider != null && provider.enabled && (provider.supportsStreamResource(type, id) ||
        details?.meta?.videos?.any { it.id == id && it.streams.isNotEmpty() } == true)

@HiltViewModel
internal class ChannelDetailsModel @Inject constructor(
    private val store: ChannelFavorites,
    private val profiles: ProfileManager,
    private val meta: MetaRepository,
    state: SavedStateHandle,
) : ViewModel() {
    private val item = checkNotNull(channelRoute(state["liveChannel"], state["addonBaseUrl"], state["itemId"], state["itemType"]))
    val shelf = store.observe().stateIn(viewModelScope, SharingStarted.Eagerly, ChannelShelf())
    private val refresh = MutableStateFlow(0)
    var details by mutableStateOf<ChannelMeta?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    private var lastClick = -1000L
    private val opened = profiles.addonObservation(item.origin, ToolStage.CHANNEL_CARD, item.openedAt)

    init {
        viewModelScope.launch {
            combine(shelf.map { item.eligible(it) }.distinctUntilChanged(), refresh) { addon, _ -> addon }
                .collectLatest { addon ->
                    details = null
                    if (addon == null || item.routeScope != store.current().routeKey) return@collectLatest
                    val started = SystemClock.elapsedRealtime()
                    val value = meta.channelMeta(addon, item.type, item.id, store.current().routeKey)
                    if (!active() || addon != item.eligible(shelf.value)) return@collectLatest
                    details = value
                    val stage = if (value.cached) ToolStage.CHANNEL_CACHE else ToolStage.CHANNEL_META
                    profiles.addonObservation(item.origin, stage, started)?.invoke(when {
                        value.error == 408 -> ToolOutcome.TIMEOUT
                        value.error != null -> ToolOutcome.FAILURE
                        value.meta == null -> ToolOutcome.EMPTY
                        else -> ToolOutcome.OK
                    })
                }
        }
    }

    private fun active() = shelf.value.scope == store.current() && item.eligible(shelf.value) != null

    fun shown() { if (active()) opened?.invoke(ToolOutcome.OK) }
    fun retry() { if (active() && details != null) refresh.value++ }

    fun open(all: Boolean, navigate: (LiveChannel, Int) -> Unit) {
        val now = SystemClock.elapsedRealtime()
        if (!active() || now - lastClick < 1000 || (!all && !item.playable(item.eligible(shelf.value), details))) return
        lastClick = now
        val profile = store.current().profile
        navigate(item.copy(openedAt = now, shortcutProfile = if (all) null else profile), profile)
    }

    fun favorite() {
        val snapshot = shelf.value
        if (!active() || !snapshot.writable) return
        viewModelScope.launch {
            failed = !store.set(snapshot.scope, item.stored(), snapshot.favorites.none { it.key == item.key })
        }
    }
}

@Composable
internal fun ChannelDetails(item: LiveChannel, navigate: (LiveChannel, Int) -> Unit,
                            model: ChannelDetailsModel = hiltViewModel()) {
    val shelf by model.shelf.collectAsState()
    val addon = item.eligible(shelf)
    val details = model.details.takeIf { addon != null }
    val playable = item.playable(addon, details)
    val first = remember { FocusRequester() }
    LaunchedEffect(playable) {
        if (playable) {
            withFrameNanos { }
            model.shown()
            first.requestFocusAfterFrames()
        }
    }
    Column(Modifier.fillMaxSize().background(Color(0xff101923)).padding(horizontal = 64.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, androidx.compose.ui.Alignment.CenterVertically)) {
        Text("TV AO VIVO   /   " + (addon?.displayName ?: item.addon), color = Color(0xFF61EAC0))
        Text(item.title, style = MaterialTheme.typography.displaySmall, color = Color.White,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(when {
            shelf.scope == null -> "Verificando canal…"
            addon == null -> "Canal indisponível neste perfil. Volte ao catálogo."
            details == null -> "Carregando informações do canal…"
            details.error != null -> "Não foi possível carregar a descrição."
            else -> details.meta?.description?.takeIf { it.isNotBlank() } ?: "Sem descrição na grade."
        }, color = Color.LightGray, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(.8f))
        if (addon != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (playable) Button(onClick = { model.open(false, navigate) }, modifier = Modifier.focusRequester(first)) {
                    Text("Escolher fontes")
                } else if (details != null) Button(onClick = model::retry) { Text("Consultar ficha novamente") }
                Button(onClick = model::favorite, enabled = shelf.writable) {
                    Text(if (shelf.favorites.any { it.key == item.key }) "Remover dos favoritos" else "Favoritar")
                }
                Button(onClick = { model.open(true, navigate) }) { Text("Todos os add-ons") }
            }
            if (model.failed) Text("Não foi possível alterar os favoritos.", color = Color.White)
        }
    }
}
