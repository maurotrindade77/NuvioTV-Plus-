package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.data.local.PlayerPreference
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import java.text.Normalizer

internal enum class SearchSetting(val title: Int, val terms: String, val section: PlaybackSection? = null) {
    AUDIO(R.string.audio_preferred_lang,"audio idioma language",PlaybackSection.AUDIO),
    SUBTITLES(R.string.sub_preferred_lang,"legendas subtitles idioma language",PlaybackSection.SUBTITLES),
    BUFFER(R.string.playback_buffer_custom,"buffer reserva",PlaybackSection.BUFFER_NETWORK),
    DNS(R.string.dns_cloudflare,"dns cloudflare rede network"),
    TOOLS(R.string.plus_tools,"atalhos shortcuts botoes estatisticas incidente add-ons assistidos"),
    LOG(R.string.playback_log_title,"log avançado avancado advanced playback reproducao buffer incidentes"),
    LIVE(R.string.live_trace_title,"diagnostico ao vivo live"),
    ATTEMPTS(R.string.attempt_trace_title,"diagnostico tentativas attempts");

    val category get() = if (this == DNS) SettingsCategory.NETWORK else SettingsCategory.PLAYBACK

    fun available(settings: PlayerSettings, categories: Set<SettingsCategory>): Boolean =
        category in categories && (section == null || section in visiblePlaybackSections(settings)) &&
            when (this) {
                LOG -> com.nuvio.tv.BuildConfig.FLAVOR == "full"
                AUDIO -> settings.playerPreference != PlayerPreference.EXTERNAL
                SUBTITLES -> settings.playerPreference != PlayerPreference.EXTERNAL || settings.externalPlayerForwardSubtitles
                else -> true
            }
}

internal fun searchKey(term: String) = Normalizer.normalize(term,Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"),"").lowercase().trim()

internal class LocalSettingsQuery(val categories: Set<SettingsCategory>, val navigate: (SettingsCategory)->Unit) {
    var opened by mutableStateOf(false)
    var query by mutableStateOf("")
    var previous by mutableStateOf<SearchSetting?>(null)
    var target by mutableStateOf<SearchSetting?>(null)
    fun select(entry: SearchSetting) {
        if (entry.category !in categories) return
        previous = entry
        target = entry
        opened = false
        navigate(entry.category)
    }
}

internal val LocalSettingsQueryState = compositionLocalOf<LocalSettingsQuery?> { null }

@Composable
internal fun searchFocus(entry: SearchSetting): Modifier {
    val state = LocalSettingsQueryState.current
    if (state?.target != entry) return Modifier
    val focus = remember { FocusRequester() }
    LaunchedEffect(entry) { focus.requestFocusAfterFrames() }
    return Modifier.focusRequester(focus)
}

@Composable
internal fun SettingsSearchEntry(settings: PlayerSettings) {
    val state = LocalSettingsQueryState.current ?: return
    val title = stringResource(R.string.plus_search)
    SettingsActionRow(title,null,onClick={ state.opened = true })
    if (!state.opened) return
    val rows = SearchSetting.entries.filter { it.available(settings,state.categories) }.map { entry ->
        val group = when {
            entry == SearchSetting.DNS -> stringResource(R.string.dns_settings_network)
            entry.section != null -> stringResource(entry.section.title)
            else -> stringResource(R.string.settings_playback)
        }
        entry to (group+" · "+stringResource(entry.title))
    }.filter { (entry,label) -> searchKey(state.query) in searchKey(label+" "+entry.terms) }
    val previous = rows.indexOfFirst { it.first == state.previous }
    val input = remember { FocusRequester() }
    val result = remember { FocusRequester() }
    val list = rememberLazyListState(previous.coerceAtLeast(0))
    NuvioDialog(onDismiss={ state.opened=false },title=title) {
        OutlinedTextField(state.query,{ state.query=it.take(80); state.previous=null },
            modifier=Modifier.focusRequester(input).fillMaxWidth(),singleLine=true,
            textStyle=androidx.compose.ui.text.TextStyle(color=Color.White))
        if (rows.isEmpty()) Text(stringResource(R.string.plus_no_results),color=Color.White)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=290.dp),state=list) {
            itemsIndexed(rows,key={ _,pair -> pair.first.name }) { index,(entry,label) ->
                SettingsActionRow(label,null,onClick={
                    if (entry.available(settings,state.categories)) state.select(entry)
                },modifier=if (index==previous) Modifier.focusRequester(result) else Modifier)
            }
        }
        LaunchedEffect(Unit) { (if (previous>=0) result else input).requestFocusAfterFrames() }
    }
}
