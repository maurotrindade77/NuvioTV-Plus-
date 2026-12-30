package com.nuvio.tv.ui.screens.livetv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.tv.material3.*
import kotlinx.coroutines.flow.first
import com.nuvio.tv.domain.model.supportsExtra
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.TvFilterField
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.data.local.LiveChannel
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.search.DiscoverDropdownPicker
import com.nuvio.tv.ui.screens.search.DiscoverOption
import com.nuvio.tv.ui.screens.stream.FocusedSourceCardBackground
import com.nuvio.tv.ui.screens.stream.SourceCardBackground
import com.nuvio.tv.ui.screens.stream.sourceCardFocusBorder

@Composable
internal fun LiveTvScreen(model: LiveTvViewModel = hiltViewModel(), open: (LiveChannel, String) -> Unit) {
    val guide = model.guide
    DisposableEffect(model) { onDispose { model.cancelSearch() } }
    key(guide.profile, guide.scope) {
        LiveTvContent(guide, model::select, model::load, { model.toggle(it, guide) }, model::claim,
            model::editSearch, model::searchPage, model::cancelSearch, open = { item, base ->
                guide.scope?.let { scope ->
                    if (model.guide.scope == scope && model.guide.origins[item.origin]?.baseUrl == base) {
                        val fast = item.safeToSave() && (base.startsWith("https://") || base.startsWith("http://"))
                        open(if (fast) item.navigate(scope, android.os.SystemClock.elapsedRealtime()) else item, base)
                    }
                }
            })
    }
}

internal enum class TvTab(val label: Int) {
    CATALOG(R.string.live_catalog), FAVORITES(R.string.live_favorites), RECENT(R.string.live_recent),
    SEARCH(R.string.live_search_tab), SPORTS(R.string.live_sports)
}

@Composable
internal fun LiveTvContent(
    guide: TvGuide,
    select: (TvCatalog?, String?) -> Unit,
    load: () -> Unit,
    toggle: (LiveChannel) -> Unit,
    claim: () -> Unit = {},
    editSearch: (String, String?, String?) -> Unit = { _, _, _ -> },
    searchPage: (Boolean) -> Unit = {},
    cancelSearch: () -> Unit = {},
    sports: SportsSource? = null,
    open: (LiveChannel, String) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(TvTab.CATALOG) }
    val holder = rememberSaveableStateHolder()
    val tabs = remember { TvTab.entries.associateWith { FocusRequester() } }
    val catalog = guide.catalog
    var hasRestoredCard by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(NuvioTheme.colors.Background).padding(horizontal = 32.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.nav_live_tv), color = NuvioTheme.colors.TextPrimary, style = MaterialTheme.typography.headlineMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvTab.entries.forEach { entry ->
                Column(Modifier.width(IntrinsicSize.Max)) {
                    Button(onClick = {
                        if (tab == TvTab.SEARCH && entry != tab) cancelSearch()
                        tab = entry
                    }, modifier = Modifier.focusRequester(tabs.getValue(entry)),
                        colors = ButtonDefaults.colors(containerColor = Color.Transparent, contentColor = Color.White),
                        scale = ButtonDefaults.scale(focusedScale = 1f)) {
                        Text(stringResource(entry.label))
                    }
                    Box(Modifier.fillMaxWidth().height(3.dp).background(
                        if (tab == entry) Color(0xFF47AFFF) else Color.Transparent))
                }
            }
        }
        if (tab == TvTab.FAVORITES || tab == TvTab.RECENT) {
            var confirming by remember(guide.scope) { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.live_local_only), color = Color.White)
                when (guide.migration) {
                    com.nuvio.tv.data.local.LiveImport.CONFIRM -> Button(onClick = { confirming = true }) {
                        Text(stringResource(R.string.live_import))
                    }
                    com.nuvio.tv.data.local.LiveImport.RESTORED ->
                        Text(stringResource(R.string.live_restored), color = Color.White)
                    com.nuvio.tv.data.local.LiveImport.UNREADABLE ->
                        Text(stringResource(R.string.live_import_invalid), color = Color.White)
                    else -> Unit
                }
            }
            if (confirming) {
                com.nuvio.tv.ui.components.NuvioDialog(onDismiss = { confirming = false },
                    title = stringResource(R.string.live_import)) {
                    Text(stringResource(R.string.live_import_confirm), color = Color.White)
                    val cancel = remember { FocusRequester() }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(modifier = Modifier.focusRequester(cancel), onClick = { confirming = false }) {
                            Text(stringResource(R.string.action_close))
                        }
                        Button(onClick = { confirming = false; claim() }) { Text(stringResource(R.string.live_import_yes)) }
                    }
                    LaunchedEffect(Unit) { cancel.requestFocusAfterFrames() }
                }
            }
        }
        holder.SaveableStateProvider(tab.name) {
            if (tab == TvTab.SPORTS) {
                SportsPanel(guide, { name, target ->
                    editSearch(name, target?.key ?: guide.search.catalog?.key, target?.initial ?: guide.search.category)
                    tab = TvTab.SEARCH
                }, { target ->
                    if (target != guide.catalog) select(target, target.initial)
                    tab = TvTab.CATALOG
                }, open, sports ?: hiltViewModel<SportsViewModel>().schedule)
                return@SaveableStateProvider
            }
            var filter by rememberSaveable { mutableStateOf<String?>(null) }
            val currentFilter = filter?.takeIf { guide.origins.containsKey(it) }
            val browsing = tab == TvTab.CATALOG
            val searching = tab == TvTab.SEARCH
            val search = guide.search
            val hits = if (searching) {
                val index = produceState(emptyList<ChannelHit>(), guide.row, catalog, guide.visited, guide.lists) {
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { guide.channelIndex() }
                }.value
                key(index, search.query, search.results, search.catalog) {
                    produceState(emptyList<ChannelHit>(), Unit) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            (index.matchingChannels(search.query) + search.catalog?.channelHits(search.results).orEmpty())
                                .distinctBy { it.channel.key }
                        }
                    }.value
                }
            } else emptyList()
            val channels = remember(tab, guide.row, catalog, guide.lists, currentFilter, hits) {
                when {
                    searching -> hits.map { it.channel }
                    browsing && catalog != null -> guide.row?.items.orEmpty().map { item ->
                        LiveChannel(catalog.origin, item.apiType, item.id, item.name, catalog.addon.displayName)
                    }
                    browsing -> emptyList()
                    else -> guide.lists.visible(tab == TvTab.FAVORITES, currentFilter)
                }
            }
            if (searching) {
                SearchControls(guide, editSearch, searchPage)
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (browsing && catalog != null) {
                    TvPicker(Modifier.weight(1f), R.string.live_catalog, catalog.key,
                        guide.catalogs.map { DiscoverOption(it.label, it.key) }) { value ->
                        val next = guide.catalogs.first { it.key == value }
                        select(next, next.initial)
                    }
                    if (catalog.categories.isNotEmpty()) {
                        val choices = buildList {
                            if (!catalog.required) add(DiscoverOption(stringResource(R.string.live_all_categories), ""))
                            addAll(catalog.categories.map { DiscoverOption(it, it) })
                        }
                        TvPicker(Modifier.weight(1f), R.string.live_category, guide.category.orEmpty(), choices) {
                            select(catalog, it.ifEmpty { null })
                        }
                    }
                } else if (!browsing) {
                    TvPicker(Modifier.weight(1f), R.string.live_provider, currentFilter.orEmpty(),
                        listOf(DiscoverOption(stringResource(R.string.live_all_providers), "")) +
                            guide.origins.map { DiscoverOption(it.value.displayName, it.key) }) {
                        filter = it.ifEmpty { null }
                    }
                }
                Text(stringResource(if (guide.saveFailed) R.string.live_save_error else R.string.live_hint),
                    color = NuvioTheme.colors.TextPrimary, style = MaterialTheme.typography.bodySmall)
            }
            val selection = when {
                browsing -> listOf(catalog?.key, guide.category)
                searching -> listOf(search.query, search.catalog?.key, search.category)
                else -> listOf(currentFilter)
            }
            key(selection) {
                val grid = rememberLazyGridState()
                var lastKey by rememberSaveable { mutableStateOf<String?>(null) }
                var lastIndex by rememberSaveable { mutableIntStateOf(0) }
                var gridFocused by remember { mutableStateOf(false) }
                val target = remember { FocusRequester() }
                val activeTab = tabs.getValue(tab)
                val restoreIndex = if (lastKey == null || channels.getOrNull(lastIndex)?.key == lastKey) lastIndex else
                    channels.indexOfFirst { it.key == lastKey }.takeIf { it >= 0 }
                        ?: lastIndex.coerceAtMost(channels.lastIndex)
                val missing = lastKey != null && channels.getOrNull(restoreIndex)?.key != lastKey
                LaunchedEffect(missing) {
                    if (lastKey != null && restoreIndex >= 0) {
                        hasRestoredCard = true
                        withFrameNanos { }
                        if (grid.layoutInfo.visibleItemsInfo.none { it.index == restoreIndex }) {
                            grid.scrollToItem(restoreIndex)
                        }
                        if (!target.requestFocusAfterFrames()) activeTab.requestFocusAfterFrames()
                    } else if (missing) {
                        lastKey = null
                        activeTab.requestFocusAfterFrames()
                    }
                }
                BackHandler(gridFocused) { activeTab.requestFocus() }
                val favorites = remember(guide.lists) { guide.lists.favorites.mapTo(hashSetOf()) { it.key } }
                val canLoad = browsing && guide.row?.hasMore == true && catalog?.descriptor?.supportsExtra("skip") == true
                LaunchedEffect(grid, channels.size, canLoad, guide.failed) {
                    if (canLoad && !guide.failed) {
                        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                            .first { it >= 0 && it >= channels.size - 5 }
                        load()
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(170.dp), state = grid,
                    modifier = Modifier.fillMaxSize().onFocusChanged { gridFocused = it.hasFocus },
                    contentPadding = PaddingValues(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(channels, key = { _, item -> item.key }) { index, item ->
                        val source = guide.origins[item.origin]
                        val image = when {
                            searching -> hits[index].image
                            browsing -> guide.row?.items?.getOrNull(index)?.let { it.logo ?: it.poster }
                            else -> null
                        }
                        ChannelCard(
                            item, source?.displayName, image, item.key in favorites,
                            Modifier.then(if (index == restoreIndex) Modifier.focusRequester(target) else Modifier)
                                .onFocusChanged {
                                    if (it.isFocused) {
                                        lastKey = item.key
                                        lastIndex = index
                                    }
                                },
                            onClick = { if (source != null) open(item, source.baseUrl) },
                            toggle = { toggle(item) }
                        )
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        when {
                            searching && channels.isEmpty() && search.query.isNotBlank() && !search.loading ->
                                Text(stringResource(R.string.live_search_empty), color = NuvioTheme.colors.TextPrimary)
                            searching -> Unit
                            browsing && guide.loading -> Text(stringResource(R.string.live_loading), color = NuvioTheme.colors.TextPrimary)
                            browsing && guide.failed -> Button(onClick = load) { Text(stringResource(R.string.stream_retry)) }
                            browsing && (catalog == null || catalog.required && guide.category == null) ->
                                Text(stringResource(R.string.live_missing_catalog), color = NuvioTheme.colors.TextPrimary)
                            channels.isEmpty() -> Text(stringResource(R.string.live_empty), color = NuvioTheme.colors.TextPrimary)
                            canLoad -> Button(onClick = load) { Text(stringResource(R.string.live_more)) }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        if (!hasRestoredCard) tabs.getValue(tab).requestFocusAfterFrames()
    }
}

@Composable
private fun SearchControls(
    guide: TvGuide,
    edit: (String, String?, String?) -> Unit,
    requestPage: (Boolean) -> Unit
) {
    val search = guide.search
    val target = search.catalog
    TvFilterField(stringResource(R.string.live_search_hint), search.query) {
        edit(it, target?.key, search.category)
    }
    if (target != null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TvPicker(Modifier.weight(1f), R.string.live_catalog, target.key,
                guide.searchable.map { DiscoverOption(it.label, it.key) }) { key ->
                val next = guide.searchable.firstOrNull { it.key == key }
                if (next != null && next != target) edit(search.query, key, next.initial)
            }
            if (target.required) {
                TvPicker(Modifier.weight(1f), R.string.live_category, search.category.orEmpty(),
                    target.categories.map { DiscoverOption(it, it) }) { category ->
                    edit(search.query, target.key, category)
                }
            }
            val label = when {
                search.loading -> R.string.live_loading
                search.failed -> R.string.stream_retry
                search.canPage -> R.string.live_more
                search.results != null -> R.string.live_search_complete
                else -> R.string.live_search_action
            }
            Button(
                onClick = { requestPage(search.results != null) },
                enabled = search.canSubmit || search.canPage
            ) { Text(stringResource(label), maxLines = 1) }
        }
    }
    val hint = when {
        guide.saveFailed -> R.string.live_save_error
        search.failed -> R.string.live_search_error
        search.results != null -> R.string.live_search_loaded
        target == null && search.query.isNotBlank() -> R.string.live_search_local
        search.query.isNotBlank() && !search.canSubmit && !search.loading -> R.string.live_search_min
        else -> R.string.live_search_scope
    }
    Text(stringResource(hint), color = NuvioTheme.colors.TextSecondary, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun TvPicker(modifier: Modifier, title: Int, selected: String, options: List<DiscoverOption>, choose: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    DiscoverDropdownPicker(modifier, stringResource(title), options.firstOrNull { it.value == selected }?.label.orEmpty(),
        selected, expanded, options, { expanded = it }, { expanded = false; choose(it.value) })
}

@Composable
internal fun ChannelCard(
    item: LiveChannel, provider: String?, image: String?, favorite: Boolean,
    modifier: Modifier, onClick: () -> Unit, toggle: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Card(
        onClick = onClick, onLongClick = toggle, modifier = modifier.height(124.dp),
        colors = CardDefaults.colors(containerColor = SourceCardBackground, focusedContainerColor = FocusedSourceCardBackground),
        border = CardDefaults.border(focusedBorder = sourceCardFocusBorder(shape)),
        shape = CardDefaults.shape(shape), scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 1f)
    ) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterStart) {
                if (image != null) AsyncImage(image, null, Modifier.fillMaxSize().padding(end = 22.dp), contentScale = ContentScale.Fit)
                else Text(item.title.take(2).uppercase(), style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold, color = Color(0xFFA4D6FF))
                if (favorite) Text("★", Modifier.align(Alignment.TopEnd), color = Color(0xFFFFD45B))
            }
            Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White,
                style = MaterialTheme.typography.titleMedium)
            Text(provider ?: stringResource(R.string.live_unavailable, item.addon), maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = Color(0xFFE0E9F2), style = MaterialTheme.typography.bodySmall)
        }
    }
}
