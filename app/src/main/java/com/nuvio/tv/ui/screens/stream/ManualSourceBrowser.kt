package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import com.nuvio.tv.ui.components.SourceStyle
import com.nuvio.tv.ui.components.sourceControl
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalFocusManager
import kotlin.math.roundToInt
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import com.nuvio.tv.R
import com.nuvio.tv.core.network.*
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.core.streams.StreamBadgePlacement
import com.nuvio.tv.ui.components.SourceChipItem
import com.nuvio.tv.ui.components.SourceChipStatus

private val silver = SourceStyle.secondary
private val mint = SourceStyle.accent
private val labels = mapOf(
    SourceField.ORIGIN to R.string.manual_origin, SourceField.AUDIO to R.string.manual_audio,
    SourceField.QUALITY to R.string.stream_filter_quality,
    SourceField.SUBTITLE to R.string.manual_subtitle, SourceField.TYPE to R.string.manual_type,
    SourceField.IMAGE to R.string.manual_image, SourceField.CODEC to R.string.manual_codec,
    SourceField.FORMAT to R.string.manual_format
)
@Composable
internal fun label(field: SourceField, value: String?, names: Map<String,String>): String {
    if (value == null) return stringResource(if (field == SourceField.AUDIO) R.string.manual_all else R.string.manual_all_f)
    if (field == SourceField.ORIGIN) return names[value] ?: stringResource(R.string.stream_filter_unknown)
    return when (value) {
        "uncertain" -> stringResource(R.string.manual_uncertain)
        "unknown" -> stringResource(R.string.stream_filter_unknown)
        "other" -> stringResource(R.string.manual_other)
        "2160p" -> "4K"
        "dub" -> stringResource(R.string.stream_filter_dubbed)
        "sub" -> stringResource(R.string.stream_filter_subbed)
        "original" -> stringResource(R.string.stream_filter_original)
        "dual" -> "Dual"
        "multi" -> "Multi"
        else -> when (field) {
            SourceField.AUDIO, SourceField.SUBTITLE -> if ('-' in value) value.uppercase() else streamLanguageLabel(value)
            else -> value
        }
    }
}

@Composable
private fun line(text: String, size: Int, modifier: Modifier = Modifier, color: Color = silver, strong: Boolean = false) {
    Text(text,modifier,color,fontSize=size.sp,lineHeight=(size+3).sp, maxLines=1,overflow=TextOverflow.Ellipsis,
        fontWeight=if (strong) FontWeight.Bold else FontWeight.Normal)
}

@Composable
private fun Control(
    tag: String, text: String, modifier: Modifier = Modifier, title: String? = null,
    applied: Boolean = false, requester: FocusRequester? = null, header: Boolean = true, click: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val ink = SourceStyle.ink(focused, applied)
    val icon = when (tag) {
        "more" -> Icons.Rounded.Tune
        "clear" -> Icons.Rounded.Clear
        "reload" -> Icons.Rounded.Refresh
        "back" -> Icons.AutoMirrored.Rounded.ArrowBack
        else -> null
    }
    Row(modifier.testTag("manual-$tag")
        .then(if (requester == null) Modifier else Modifier.focusRequester(requester))
        .onFocusChanged { focused = it.isFocused }
        .sourceControl(focused, applied)
        .semantics { selected = applied }
        .clickable(role = Role.Button, onClick = click)
        .heightIn(min = if (header) SourceStyle.filterHeight else SourceStyle.originHeight)
        .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (title != null) {
            line(title, 15, color = ink.copy(alpha = .85f))
            line(text, 16, Modifier.weight(1f).then(if (focused) Modifier.basicMarquee() else Modifier),
                color = ink, strong = true)
            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(20.dp), tint = ink)
        } else {
            if (icon != null) Icon(icon, null, Modifier.size(19.dp), tint = ink)
            if (!header && applied) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = ink)
            line(text, if (header) 15 else 17,
                if (focused && !header) Modifier.basicMarquee() else Modifier, color = ink, strong = true)
        }
    }
}

private fun originNames(origins: List<OriginProgress>): Map<String,String> {
    val duplicates = origins.groupingBy { it.name }.eachCount()
    val indices = mutableMapOf<String,Int>()
    return origins.associate {
        val n = indices.getOrDefault(it.name,0)+1
        indices[it.name] = n
        it.key to if (duplicates.getValue(it.name)>1) "#$n · ${it.name}" else it.name
    }
}

internal fun manualOrigins(
    progress: List<OriginProgress>, cards: List<SourceCard>, chips: List<SourceChipItem>
): List<OriginProgress> {
    val rows = progress.associateBy { it.key }.toMutableMap()
    for (card in cards) {
        val origin = rows[card.origin]
        if (origin == null)
            rows[card.origin] = OriginProgress(card.origin,card.stream.addonName,OriginStatus.READY)
    }
    val knownNames = rows.values.mapTo(mutableSetOf()) { it.name }
    for (chip in chips) if (knownNames.add(chip.name)) {
        val status = if (chip.status == SourceChipStatus.LOADING) OriginStatus.SEARCHING else OriginStatus.UNKNOWN
        rows["group:${chip.name}"] = OriginProgress("group:${chip.name}",chip.name,status)
    }
    return rows.values.toList()
}

@Composable
private fun originDetail(origin: OriginProgress?, count: Int): String {
    val id = when (origin?.status) {
        OriginStatus.SEARCHING -> R.string.manual_search
        OriginStatus.EMPTY -> R.string.manual_empty
        OriginStatus.FAILED -> R.string.manual_failed
        OriginStatus.TIMEOUT -> R.string.manual_time
        OriginStatus.UNKNOWN -> R.string.manual_unknown
        OriginStatus.READY -> if (count == 0) R.string.manual_filtered else return "$count"
        null -> return "$count"
    }
    return stringResource(id)
}

@Composable
private fun Options(
    field: SourceField?, criteria: Criteria,
    names: Map<String,String>, view: SourceView, close: () -> Unit,
    open: (SourceField) -> Unit, select: (SourceField,String?) -> Unit
) {
    val extras = extraFields
    val counts = field?.let { view.counts.getValue(it) }.orEmpty()
    val keys = when (field) {
        null -> extras.map { it.name }
        SourceField.ORIGIN -> error("Origin uses the fixed row")
        else -> listOf(null) + counts.keys.filterNotNull().sorted()
    }
    val current = field?.let { criteria[it] }
    val index = keys.indexOf(current).coerceAtLeast(0)
    Dialog(onDismissRequest=close) {
        key(field) {
            val requester = remember { FocusRequester() }
            val state = rememberLazyListState(index)
            Column(Modifier.width(440.dp).heightIn(max=440.dp).background(SourceStyle.panel, SourceStyle.card)
                .padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                line(stringResource(field?.let { labels.getValue(it) } ?: R.string.manual_more),18,strong=true)
                LazyColumn(state=state,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(keys) { i,value ->
                        val text = if (field == null) {
                            val extra = extras[i]
                            stringResource(labels.getValue(extra))+" · "+label(extra,criteria[extra],names)
                        } else {
                            val count = counts[value] ?: 0
                            label(field,value,names)+" · "+count
                        }
                        Control("option-$i",text,Modifier.fillMaxWidth(),header=false,
                            applied=field != null && current == value,requester=requester.takeIf { i == index }) {
                            if (field == null) open(extras[i]) else select(field,value)
                        }
                    }
                }
            }
            LaunchedEffect(Unit) { withFrameNanos { }; requester.requestFocus() }
        }
    }
}

// Instrumentation supplies the observer. No logging, counters or clocks on the release path.
internal interface SourceObserver {
    fun projected(input: Int, classified: Int, nanos: Long)
    fun input() {}
    fun drawn(index: Int) {}
    fun composed(nanos: Long)
    fun disposed()
}

internal val LocalSourceObserver = staticCompositionLocalOf<SourceObserver?> { null }

@Composable
internal fun ManualSourceBrowser(
    surface: SourceSurface, profile: Int, input: List<Stream>, generation: Long,
    chips: List<SourceChipItem>, progress: SearchProgress?, loading: Boolean, error: String?,
    addon: String?, onAddon: (String?) -> Unit, onClear: () -> Unit, reload: () -> Unit,
    onChoose: (Stream,Int) -> Unit, expand: () -> Unit = {}, onBack: (() -> Unit)? = null,
    active: Int = -1, summary: String? = null, restore: Int? = null, restored: () -> Unit = {},
    party: (Stream) -> Boolean = { false },
    pendingAll: Boolean = false,
    installationOrder: List<String> = emptyList(),
    showAddonLogo: Boolean = true, showFileSizeBadges: Boolean = true,
    badgePlacement: StreamBadgePlacement = StreamBadgePlacement.BOTTOM,
    firstFocus: () -> Unit = {},
    downloadTitle: String? = null,
    resolveDownload: (suspend (Stream) -> Stream?)? = null,
    valid: (Long,Stream) -> Boolean = { _,_ -> true }
) {
    val observer = LocalSourceObserver.current
    val started = if (observer == null) 0L else System.nanoTime()
    if (observer != null) DisposableEffect(observer) { onDispose { observer.disposed() } }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val focusManager = LocalFocusManager.current
    var downloadMode by remember(profile,downloadTitle,generation) { mutableStateOf(false) }
    var download by remember(profile,downloadTitle,generation) { mutableStateOf<Stream?>(null) }
    download?.let { source ->
        com.nuvio.tv.ui.screens.downloads.Downloads(
            profile, downloadTitle.orEmpty(), source, resolveDownload = resolveDownload
        ) { download = null }
    }
    androidx.activity.compose.BackHandler(enabled = downloadMode) { downloadMode = false }
    val catalog = remember(profile) { ManualCatalog() }
    var criteria by remember { mutableStateOf<Criteria>(emptyMap()) }
    var initialized by remember { mutableStateOf(addon == null) }
    var removed by remember { mutableStateOf(false) }
    var limit by remember { mutableIntStateOf(100) }
    val statuses = progress?.collectAsState()?.value.orEmpty()
    val installations = remember(statuses, installationOrder) {
        statuses.map { it.key }.ifEmpty { installationOrder }
    }
    val projection = remember(input,criteria,installations) {
        val before = if (observer == null) 0L else System.nanoTime()
        catalog.project(input,criteria,installations).also {
            observer?.projected(input.size,catalog.classified,System.nanoTime()-before)
        }
    }
    var navigationOrder by remember(profile,surface,generation,criteria) { mutableStateOf(emptyList<Long>()) }
    val view = remember(projection,navigationOrder) { projection.inNavigationOrder(navigationOrder) }
    val searching = loading || statuses.any { it.status == OriginStatus.SEARCHING } ||
        chips.any { it.status == SourceChipStatus.LOADING }
    val navigableIds by remember(view) { lazy { view.cards.map { it.id } } }
    val origins = remember(statuses,input,chips,installations) {
        val origins = manualOrigins(statuses,catalog.cards,chips)
        val rank = installations.withIndex().associate { it.value to it.index }
        origins.sortedBy { rank[it.key] ?: Int.MAX_VALUE }
    }
    val names = remember(origins) { originNames(origins) }
    val chosen = criteria[SourceField.ORIGIN]
    val origin = origins.firstOrNull { it.key == chosen }
    val activeId = catalog.cards.getOrNull(active)?.id
    var focus by remember { mutableStateOf<Long?>(null) }
    var previous by remember { mutableIntStateOf(0) }
    var moved by remember { mutableStateOf(false) }
    var inCards by remember { mutableStateOf(true) }
    var ticket by remember { mutableIntStateOf(0) }
    var immediateMoves by remember { mutableIntStateOf(0) }
    var requested by remember { mutableStateOf<Long?>(null) }
    // A removed LazyColumn item may hand focus to a control during remeasure.
    // Keep the explicit card command separate from incidental focus callbacks.
    var lateral by remember { mutableStateOf<Long?>(null) }
    // Each opening has its own viewport. Only explicit return navigation restores a card.
    val list = remember { LazyListState() }
    val controls = remember { primaryFields.associateWith { FocusRequester() } }
    val more = remember { FocusRequester() }
    val strip = remember { FocusRequester() }
    val keys = remember(origins) { origins.map { it.key } }
    var explicitAll by remember { mutableStateOf(false) }
    val requesters = remember { mutableMapOf<Long,FocusRequester>() }
    var menu by remember { mutableStateOf<FocusRequester?>(null) }
    var field by remember { mutableStateOf<SourceField?>(null) }
    val pageSize by remember(view, surface) {
        derivedStateOf { view.pageSize(surface, limit, requested ?: focus) }
    }
    val cards = remember(view, pageSize) { view.cards.subList(0, pageSize) }
    val latest by rememberUpdatedState(view)
    val latestInput by rememberUpdatedState(input)
    var lastOk by remember { mutableLongStateOf(-1000L) }
    var pressed by remember { mutableStateOf<Triple<Long,Long,Stream>?>(null) }

    // Auto-focus must follow installation order until the first real input.
    // Keep this order through the final batch, even after the loading flag drops.
    fun beginNavigation() {
        if (searching || navigationOrder.isNotEmpty()) navigationOrder = navigableIds
    }
    fun move(id: Long) {
        beginNavigation()
        // A visible target can take focus in the key dispatch itself. Invalidate any
        // pending scroll/restore before it can take focus back on the next frame.
        val index = view.positionOf(id)
        if (inCards && lateral == null && menu == null && restore == null &&
            list.layoutInfo.visibleItemsInfo.any { it.index == index && it.key == id } &&
            requesters[id]?.requestFocus() == true) {
            immediateMoves++
            requested = null
            return
        }
        requested = id
        ticket++
    }
    fun top() {
        navigationOrder = emptyList()
        pressed = null
        requested = null
        focus = null
        previous = 0
        limit = 100
        ticket++
    }
    fun apply(next: Criteria) {
        top()
        removed = false
        criteria = next
    }
    fun leaveCards() {
        // The TV may auto-focus the first toolbar item when the window attaches.
        // Only an actual input or selection may cancel the initial card request.
        inCards = false
        requested = null
        pressed = null
    }
    fun chooseOrigin(key: String?) {
        moved = true
        if (key != null && key !in view.eligibleOrigins) return
        if (key == criteria[SourceField.ORIGIN] && !(key == null && pendingAll && !explicitAll)) return
        initialized = true
        explicitAll = key == null
        pressed = null
        apply(if (key == null) criteria-SourceField.ORIGIN else criteria+(SourceField.ORIGIN to key))
        val row = origins.firstOrNull { it.key == key }
        onAddon(when {
            row == null -> null
            row.key.startsWith("group:") -> row.name
            else -> "\u0000"+row.key
        })
    }
    fun step(right: Boolean, fromCard: Long? = null) {
        val next = neighborOrigin(keys,criteria[SourceField.ORIGIN],view.eligibleOrigins,right,rtl) ?: return
        val destination = keys.getOrNull(next-1)
        lateral = fromCard
        ticket++
        // Release the disappearing node before the list removes it. Otherwise Compose
        // may auto-focus a toolbar control and start a competing scroll request.
        if (fromCard != null && destination != null) focusManager.clearFocus()
        chooseOrigin(destination)
        previous = 0
    }
    fun open(item: SourceField?) {
        moved = true
        lateral = null
        leaveCards()
        menu = item?.let(controls::getValue) ?: more
        field = item
    }
    fun dismiss() {
        val target = menu
        menu = null
        target?.requestFocus()
    }
    fun confirm(id: Long, batch: Long) {
        val now = android.os.SystemClock.elapsedRealtime()
        val current = latest.cards.getOrNull(latest.positionOf(id)) ?: return
        val stream = latestInput.getOrNull(current.position)?.takeIf { it == current.stream } ?: return
        if (batch != generation || !current.eligible || menu != null || now-lastOk < 650 ||
            !valid(batch,stream)) return
        lastOk = now
        if (downloadMode) {
            downloadMode = false
            download = stream
        } else onChoose(stream,current.position)
    }

    LaunchedEffect(origins,chosen,loading,addon) {
        if (!initialized && origins.isNotEmpty() && criteria[SourceField.ORIGIN] == null) {
            initialized = !loading || origins.any { it.name == addon || "\u0000"+it.key == addon }
            origins.singleOrNull { it.name == addon || "\u0000"+it.key == addon }?.let { criteria = criteria + (SourceField.ORIGIN to it.key) }
        }
        if (chosen != null && origin == null && !loading && chosen == criteria[SourceField.ORIGIN]) {
            apply(criteria-SourceField.ORIGIN)
            removed = true
            if (surface != SourceSurface.EPISODE) onClear() else onAddon(null)
        }
    }
    // Read the previous layout before a batch inserts earlier origins or changes row heights.
    // LazyColumn anchors its first visible key, which may differ from the focused card.
    val anchor = remember(view, restore, menu, ticket) {
        val id = focus
        if (!moved || !inCards || id == null || requested != null || lateral != null || menu != null || restore != null) null
        else list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.let { id to it.offset }
    }
    val movesAtStart = remember(view, restore, menu, ticket) { immediateMoves }
    LaunchedEffect(view,restore,menu,ticket) {
        if (menu != null) return@LaunchedEffect
        val atStart = restore == null && requested == null && (!moved || focus == null)
        if (atStart && cards.isNotEmpty() && (list.firstVisibleItemIndex != 0 || list.firstVisibleItemScrollOffset != 0 ||
            list.layoutInfo.visibleItemsInfo.firstOrNull()?.key != cards.first().id)) {
            // Override LazyColumn's keyed preservation when earlier installations arrive.
            list.scrollToItem(0, 0)
        }
        val target = when {
            restore != null -> view.nearest(catalog.cards.getOrNull(restore)?.id,restore)
            lateral != null -> view.nearest(null,0)
            requested != null -> view.nearest(requested,previous)
            // Remeasuring a long insertion can temporarily transfer focus to the toolbar.
            // Use the pre-layout owner until the next explicit navigation command.
            anchor != null -> view.nearest(anchor.first, previous)
            !moved -> view.nearest(null, 0)
            inCards -> view.nearest(focus,previous)
            else -> {
                // A new batch may share no identities with the prior scrolled page.
                // Keep focus in the toolbar, but don't show an unrelated tail of results.
                if (cards.isNotEmpty() && view.cards.none { it.id == focus && it.eligible }) {
                    previous = 0
                    list.scrollToItem(0)
                }
                return@LaunchedEffect
            }
        }
        if (target == null) {
            lateral = null
            if (!moved || inCards) strip.requestFocus()
            return@LaunchedEffect
        }
        val index = view.positionOf(target.id)
        if (index >= cards.size) {
            limit = ((index/100)+1)*100
            withFrameNanos { }
        }
        if (anchor?.first == target.id) {
            val visible = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == target.id }
            if (visible?.index != index || visible.offset != anchor.second) {
                list.scrollToItem(index, -anchor.second)
            }
        }
        // During an insertion an old visible index can still refer to a different key.
        // Wait for the matching composition and stop if navigation left the list.
        val command = ticket
        if (lateral != null) withFrameNanos { }
        fun stillRequested() = command == ticket && immediateMoves == movesAtStart && menu == null &&
            (anchor != null || lateral != null || inCards || requested != null || !moved || restore != null)
        repeat(3) {
            if (!stillRequested()) return@LaunchedEffect
            if (list.layoutInfo.visibleItemsInfo.none { it.index == index && it.key == target.id }) {
                list.scrollToItem(index)
            }
            withFrameNanos { }
            if (!stillRequested()) return@LaunchedEffect
            if (list.layoutInfo.visibleItemsInfo.any { it.index == index && it.key == target.id } &&
                requesters[target.id]?.requestFocus() == true) {
                lateral = null
                if (restore != null) {
                    moved = true
                    restored()
                }
                return@LaunchedEffect
            }
        }
        lateral = null
    }
    LaunchedEffect(view,limit) {
        if (!surface.paged || limit >= view.cards.size) return@LaunchedEffect
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.collect { last ->
            if (last >= limit-20) {
                limit += 100
                if (criteria.keys.all { it == SourceField.ORIGIN }) expand()
            }
        }
    }
    Column(Modifier.fillMaxSize().onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown) {
            if (lateral != null && it.nativeKeyEvent.repeatCount == 0) {
                lateral = null
                ticket++
            }
            if (it.key == Key.DirectionDown) observer?.input()
            when (it.key) {
                Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> moved = true
            }
        }
        false
    },verticalArrangement=Arrangement.spacedBy(7.dp)) {
        if (downloadMode) line("Escolha a fonte para baixar   ·   Voltar cancela",16,strong = true)
        if (summary != null) line("▶ "+stringResource(R.string.sources_playing)+" · "+summary,15,Modifier.basicMarquee(iterations = 1),mint,true)
        OriginStrip(origins,names,chosen,view,strip,controls.getValue(SourceField.AUDIO),
            ::leaveCards,::chooseOrigin) { step(it) }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            for (item in primaryFields) {
                Control(item.name,label(item,criteria[item],names),Modifier.weight(1f)
                    .focusProperties { up = strip; down = more }
                    .onFocusChanged { if (it.isFocused) leaveCards() },
                    stringResource(labels.getValue(item)),criteria.containsKey(item),controls.getValue(item)) { open(item) }
            }
        }
        val extras = criteria.filterKeys { it in extraFields }
        val total = stringResource(R.string.stream_filter_total,view.cards.size)
        val reason = when {
            removed -> stringResource(R.string.manual_gone)
            view.cards.isNotEmpty() && view.cards.none { it.eligible } -> stringResource(R.string.manual_unavailable)
            origin != null -> originDetail(origin,view.cards.size).takeUnless { it == view.cards.size.toString() }
            loading || origins.any { it.status == OriginStatus.SEARCHING } -> stringResource(R.string.manual_search)
            else -> null
        }
        // A new batch should not change the list origin while the user is reading.
        val inlineTotal = criteria.isEmpty() && !removed && (reason == null || loading ||
            origins.any { it.status == OriginStatus.SEARCHING })
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())
                .onFocusChanged { if (it.hasFocus) leaveCards() }.focusGroup()
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.DirectionDown) false else {
                        if (event.type == KeyEventType.KeyDown) view.nearest(focus,previous)?.let { move(it.id) }
                        true
                    }
                },horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Control("more",stringResource(R.string.manual_more)+(if (extras.isEmpty()) "" else " +${extras.size}"),
                    applied=extras.isNotEmpty(),requester=more) { open(null) }
                if (criteria.isNotEmpty()) Control("clear",stringResource(R.string.stream_filter_clear)) {
                    initialized = true
                    explicitAll = false
                    apply(if (surface == SourceSurface.EPISODE) criteria.filterKeys { it == SourceField.ORIGIN } else emptyMap())
                    if (surface != SourceSurface.EPISODE) onClear()
                    controls.getValue(SourceField.AUDIO).requestFocus()
                }
                if (downloadTitle != null) Control("download",if (downloadMode) "Cancelar download" else "Baixar",
                    applied = downloadMode) {
                    downloadMode = !downloadMode
                    if (downloadMode) view.nearest(focus,previous)?.let { move(it.id) }
                }
                Control("reload",stringResource(R.string.sources_reload)) {
                    downloadMode = false
                    moved = true
                    leaveCards()
                    top()
                    reload()
                }
                if (onBack != null) Control("back",stringResource(if (surface == SourceSurface.CURRENT)
                    R.string.sources_close else R.string.action_back),click=onBack)
            }
            if (inlineTotal) line(reason?.let { "$it · ${view.cards.size}" } ?: total, 15,
                Modifier.padding(start = 8.dp).widthIn(max = 166.dp))
        }
        if (extras.isNotEmpty()) line(extras.map { (k,v) ->
            stringResource(labels.getValue(k))+" "+label(k,v,names)
        }.joinToString(" · "),15,Modifier.basicMarquee(),mint)
        if (!inlineTotal) line(listOfNotNull(total,reason).joinToString(" · "),15,color=silver)
        if (cards.isEmpty()) {
            line(when {
                criteria.isNotEmpty() -> stringResource(R.string.stream_filter_empty)
                loading -> stringResource(R.string.manual_search)
                else -> error ?: stringResource(R.string.stream_no_streams)
            },17,Modifier.padding(8.dp).basicMarquee())
        }
        LazyColumn(modifier=Modifier.fillMaxWidth().weight(1f),state=list,
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            itemsIndexed(cards,key={ _,card -> card.id }) { index,card ->
                val request = remember { FocusRequester() }
                DisposableEffect(card.id) {
                    requesters[card.id] = request
                    onDispose { if (requesters[card.id] === request) requesters.remove(card.id) }
                }
                var focused by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().testTag("manual-card-${card.position}").focusRequester(request)
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused) {
                            firstFocus()
                            inCards = true
                            focus = card.id
                            previous = index
                            requested = null
                        }
                    }
                    .onPreviewKeyEvent { event ->
                        val down = event.type == KeyEventType.KeyDown
                        when (event.key) {
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                if (down && event.nativeKeyEvent.repeatCount == 0) {
                                    beginNavigation()
                                    pressed = Triple(card.id, generation, card.stream)
                                }
                                if (!down) {
                                    val token = pressed
                                    pressed = null
                                    if (token?.first == card.id && focus == card.id && token.third == card.stream) {
                                        confirm(card.id,token.second)
                                    }
                                }
                                true
                            }
                            Key.DirectionUp,Key.DirectionDown -> {
                                if (down) {
                                    val step = if (event.key == Key.DirectionUp) -1 else 1
                                    val base = view.positionOf(requested).takeIf { it >= 0 } ?: index
                                    var next = base + step
                                    while (next in view.cards.indices && !view.cards[next].eligible) next += step
                                    if (next in view.cards.indices) move(view.cards[next].id)
                                    else if (step < 0) more.requestFocus()
                                    else beginNavigation()
                                }
                                true
                            }
                            Key.DirectionLeft, Key.DirectionRight -> {
                                if (down && event.nativeKeyEvent.repeatCount == 0) {
                                    step(event.key == Key.DirectionRight,card.id)
                                }
                                true
                            }
                            else -> false
                        }
                    }.sourceCardSurface(focused, activeId == card.id)
                    .then(if (observer != null && focused) Modifier.drawWithContent {
                        drawContent()
                        observer.drawn(card.position)
                    } else Modifier)
                    .clickable(enabled = card.eligible, role = Role.Button) { confirm(card.id,generation) }
                    .heightIn(min = 104.dp).padding(horizontal = 18.dp, vertical = 13.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
                ) {
                    CardBody(card,names[card.origin] ?: card.stream.addonName,activeId == card.id,focused,
                        streamProviderHeader(card.stream,cards.getOrNull(index-1)?.stream),party(card.stream),
                        showAddonLogo, showFileSizeBadges, badgePlacement)
                }
            }
        }
    }
    if (observer != null) SideEffect { observer.composed(System.nanoTime()-started) }
    if (menu != null) Options(field,criteria,names,view,{
        if (menu === more && field != null) field = null else dismiss()
    },{ field = it }) { selected,value ->
        apply(if (value == null) criteria-selected else criteria+(selected to value))
        dismiss()
    }
}

@Composable
internal fun SharedChoice(host: String, onClick: () -> Unit) {
    Control("shared",stringResource(R.string.party_source)+" · "+host,header=false,click=onClick)
}

internal fun isManualVod(type: String?, episode: Boolean, live: Boolean) =
    com.nuvio.tv.BuildConfig.FLAVOR == "full" && !live && when (type?.lowercase()) {
        "movie","series","anime" -> true
        "tv", "other" -> episode
        else -> false
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OriginStrip(
    origins: List<OriginProgress>, names: Map<String,String>, chosen: String?, view: SourceView,
    requester: FocusRequester, below: FocusRequester, entered: () -> Unit,
    choose: (String?) -> Unit, step: (Boolean) -> Unit
) {
    val scroll = rememberScrollState()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var interval by remember(chosen,rtl) { mutableStateOf<IntRange?>(null) }
    val counts = view.counts.getValue(SourceField.ORIGIN)
    val current = origins.indexOfFirst { it.key == chosen } + 1
    var hasFocus by remember { mutableStateOf(false) }
    val all = stringResource(R.string.manual_all)
    Box(Modifier.fillMaxWidth().testTag("manual-strip").focusRequester(requester)
        .focusProperties { down = below }
        .onFocusChanged { hasFocus = it.isFocused; if (it.isFocused) entered() }
        .onPreviewKeyEvent { event ->
            val down = event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0
            when (event.key) {
                Key.DirectionLeft, Key.DirectionRight -> {
                    if (down) step(event.key == Key.DirectionRight)
                    true
                }
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                    if (down) choose(origins.getOrNull(current-1)?.key)
                    true
                }
                else -> false
            }
        }.focusable().horizontalScroll(scroll)) {
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            for (index in 0..origins.size) {
                val row = origins.getOrNull(index-1)
                key(row?.key) {
                    val active = index == current
                    val enabled = row == null || row.key in view.eligibleOrigins
                    val highlighted = hasFocus && active
                    val count = counts[row?.key] ?: 0
                    val info = when {
                        row != null && count > 0 && !enabled -> stringResource(
                            if (row.key in view.checkingOrigins) R.string.manual_checking else R.string.manual_unavailable)
                        else -> originDetail(row,count)
                    }
                    val status = if (info == count.toString()) info else "$count · $info"
                    val name = if (row == null) all else names.getValue(row.key).let {
                        if (it == all) "#$index · $it" else it
                    }
                    val ink = if (enabled) SourceStyle.ink(highlighted, active) else silver
                    val spoken = stringResource(R.string.manual_position,index+1,origins.size+1)
                    Row(Modifier.testTag("manual-origin-$index")
                        .then(if (active) Modifier.onGloballyPositioned { coordinates ->
                            val width = coordinates.size.width
                            val x = coordinates.positionInParent().x.roundToInt()
                            val parentWidth = coordinates.parentLayoutCoordinates?.size?.width ?: return@onGloballyPositioned
                            val start = if (rtl) parentWidth - x - width else x
                            interval = start until start + width
                        } else Modifier)
                        .semantics { selected = active; stateDescription = spoken; if (!enabled) disabled() }
                        .focusProperties { canFocus = false }
                        .sourceControl(highlighted, active, pill = true)
                        .clickable(enabled = enabled, role = Role.Button) { choose(row?.key) }
                        .heightIn(min = SourceStyle.originHeight).padding(horizontal = 15.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (active) Icon(Icons.Rounded.Check, null, Modifier.size(19.dp), tint = ink)
                        line(name, 17, Modifier.widthIn(max = 220.dp)
                            .then(if (highlighted) Modifier.basicMarquee() else Modifier), ink, true)
                        line(status, 15, color = ink.copy(alpha = .83f))
                    }
                }
            }
        }
    }
    // The inner Row is in content coordinates. Only reveal the clipped edge.
    val viewport = scroll.viewportSize
    LaunchedEffect(interval,viewport,hasFocus,current) {
        val selected = interval ?: return@LaunchedEffect
        if (viewport <= 0) return@LaunchedEffect
        val left = selected.first
        val right = selected.last + 1
        val offset = scroll.value
        when {
            left < offset || right-left > viewport -> scroll.scrollTo(left)
            right > offset + viewport -> scroll.scrollTo(right - viewport)
        }
    }
}
