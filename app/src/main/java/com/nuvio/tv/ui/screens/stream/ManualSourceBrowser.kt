package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.nuvio.tv.ui.components.SourceChipItem
import com.nuvio.tv.ui.components.SourceChipStatus
import com.nuvio.tv.ui.theme.NuvioTheme

private val graphite = Color(0xFF1E2731)
private val silver = Color(0xFFE1E8F0)
private val mint = Color(0xFF94EDCF)
private val shape = RoundedCornerShape(4.dp)
private val labels = mapOf(
    SourceField.ORIGIN to R.string.manual_origin, SourceField.AUDIO to R.string.manual_audio,
    SourceField.QUALITY to R.string.stream_filter_quality, SourceField.ORDER to R.string.manual_order,
    SourceField.SUBTITLE to R.string.manual_subtitle, SourceField.TYPE to R.string.manual_type,
    SourceField.IMAGE to R.string.manual_image, SourceField.CODEC to R.string.manual_codec,
    SourceField.FORMAT to R.string.manual_format
)
private val orders = mapOf(SourceOrder.BRAZIL to R.string.manual_brazil,
    SourceOrder.RESOLUTION to R.string.manual_resolution, SourceOrder.ORIGINAL to R.string.manual_original,
    SourceOrder.RESOLUTION_SIZE to R.string.manual_resolution_size)

@Composable
private fun label(field: SourceField, value: String?, names: Map<String,String>): String {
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
            SourceField.ORDER -> stringResource(orders.getValue(SourceOrder.valueOf(value)))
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
    applied: Boolean = false, requester: FocusRequester? = null, compact: Boolean = false, click: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val ink = if (applied) graphite else Color.White
    Column(modifier.testTag("manual-$tag").then(if (requester == null) Modifier else Modifier.focusRequester(requester))
        .onFocusChanged { focused = it.isFocused }.clip(shape)
        .background(if (applied) Color(0xFFE9EDF3) else if (focused) Color(0xFF35404C) else graphite)
        .border(2.dp,if (focused) if (applied) Color(0xFF11705E) else silver else Color.Transparent,shape)
        .semantics { selected = applied }
        .clickable(onClick = click).padding(horizontal=8.dp,vertical=if (compact) 3.dp else 6.dp)) {
        if (title != null) line(title,11,color=ink.copy(alpha=0.84f))
        line((if (applied) "✓ " else "") + text,13,
            if (focused) Modifier.basicMarquee() else Modifier,color=ink,strong=true)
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
    for (chip in chips) if (rows.values.none { it.name == chip.name }) {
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
    field: SourceField?, criteria: Criteria, order: SourceOrder, origins: List<OriginProgress>,
    names: Map<String,String>, view: SourceView, close: () -> Unit,
    open: (SourceField) -> Unit, select: (SourceField,String?) -> Unit
) {
    val extras = extraFields
    val counts = field?.let { view.counts.getValue(it) }.orEmpty()
    val keys = when (field) {
        null -> extras.map { it.name }
        SourceField.ORIGIN -> error("Origin uses the fixed row")
        SourceField.ORDER -> SourceOrder.entries.map { it.name }
        else -> listOf(null) + counts.keys.filterNotNull().sorted()
    }
    val current = if (field == SourceField.ORDER) order.name else field?.let { criteria[it] }
    val index = keys.indexOf(current).coerceAtLeast(0)
    Dialog(onDismissRequest=close) {
        key(field) {
            val requester = remember { FocusRequester() }
            val state = rememberLazyListState(index)
            Column(Modifier.width(396.dp).heightIn(max=420.dp).background(NuvioTheme.colors.BackgroundElevated,shape)
                .padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                line(stringResource(field?.let { labels.getValue(it) } ?: R.string.manual_more),18,strong=true)
                LazyColumn(state=state,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(keys) { i,value ->
                        val text = if (field == null) {
                            val extra = extras[i]
                            stringResource(labels.getValue(extra))+" · "+label(extra,criteria[extra],names)
                        } else {
                            val count = counts[value] ?: 0
                            val info = when (field) {
                                SourceField.ORDER -> view.cards.size.toString()
                                SourceField.ORIGIN -> originDetail(origins.firstOrNull { it.key == value },count)
                                else -> count.toString()
                            }
                            label(field,value,names)+" · "+info
                        }
                        Control("option-$i",text,Modifier.fillMaxWidth(),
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

@Composable
private fun CardBody(card: SourceCard, origin: String, active: Boolean, focused: Boolean, header: String?, party: Boolean) {
    val tags = card.tags
    val main = mutableListOf(label(SourceField.QUALITY,tags.quality,emptyMap()))
    if (tags.quality == "uncertain") main += tags.declarations
    main += tags.dimensions
    main += card.values.getValue(SourceField.AUDIO).map { label(SourceField.AUDIO,it,emptyMap()) }
    if (tags.conflict) main += "⚠"
    main += tags.types.map { label(SourceField.TYPE,it,emptyMap()) }
    val details = mutableListOf<String>()
    if (tags.declaredSubs.isNotEmpty()) details += stringResource(R.string.manual_declared)+" "+tags.declaredSubs.joinToString("/").uppercase()
    if (tags.returnedSubs.isNotEmpty()) details += stringResource(R.string.manual_returned)+" "+tags.returnedSubs.joinToString("/").uppercase()
    details += tags.formats + tags.codecs + tags.image + tags.depth
    details += card.stream.badges.map { it.name }
    if (!card.eligible) details += stringResource(if (card.access == 2) R.string.manual_checking else R.string.manual_unavailable)
    if (party) details += stringResource(R.string.party_source)
    val marquee = if (focused) Modifier.basicMarquee() else Modifier
    if (header != null) line(header,11,color=mint)
    Row(verticalAlignment=Alignment.CenterVertically) {
        line(main.joinToString(" · "),15,Modifier.weight(1f).then(marquee),Color.White,true)
        if (active) line("▶ "+stringResource(R.string.sources_playing),12,
            Modifier.background(mint,shape).padding(horizontal=6.dp,vertical=2.dp),graphite,true)
    }
    Row {
        line(origin,12,Modifier.widthIn(max=146.dp).padding(end=8.dp).then(marquee),mint,true)
        line(card.stream.getDisplayNameOrNull().orEmpty(),12,marquee)
    }
    if (details.isNotEmpty()) line(details.joinToString(" · "),12,marquee)
    card.stream.getDisplayDescription()?.takeIf { it.isNotBlank() && it != card.stream.name }?.let {
        line(it.replace('\n',' '),11,marquee,silver.copy(alpha=0.85f))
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
    wide: Boolean = surface == SourceSurface.INITIAL, party: (Stream) -> Boolean = { false },
    pendingAll: Boolean = false,
    valid: (Long,Stream) -> Boolean = { _,_ -> true }
) {
    val observer = LocalSourceObserver.current
    val started = if (observer == null) 0L else System.nanoTime()
    if (observer != null) DisposableEffect(observer) { onDispose { observer.disposed() } }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val focusManager = LocalFocusManager.current
    val session = remember(profile) { ManualOrderSession.forProfile(profile) }
    val order by session.collectAsState()
    val catalog = remember { ManualCatalog() }
    var criteria by remember { mutableStateOf<Criteria>(emptyMap()) }
    var initialized by remember { mutableStateOf(addon == null) }
    var revision by remember { mutableIntStateOf(0) }
    var removed by remember { mutableStateOf(false) }
    var limit by remember { mutableIntStateOf(100) }
    val view = remember(input,criteria,order,revision) {
        val before = if (observer == null) 0L else System.nanoTime()
        catalog.project(input,criteria,order).also {
            observer?.projected(input.size,catalog.classified,System.nanoTime()-before)
        }
    }
    val statuses = progress?.collectAsState()?.value.orEmpty()
    val origins = remember(statuses,input,chips) { manualOrigins(statuses,catalog.cards,chips) }
    val names = remember(origins) { originNames(origins) }
    val chosen = criteria[SourceField.ORIGIN]
    val origin = origins.firstOrNull { it.key == chosen }
    val activeId = catalog.cards.getOrNull(active)?.id
    var focus by remember { mutableStateOf<Long?>(null) }
    var previous by remember { mutableIntStateOf(0) }
    var moved by remember { mutableStateOf(false) }
    var inCards by remember { mutableStateOf(true) }
    var ticket by remember { mutableIntStateOf(0) }
    var requested by remember { mutableStateOf<Long?>(null) }
    // A removed LazyColumn item may hand focus to a control during remeasure.
    // Keep the explicit card command separate from incidental focus callbacks.
    var lateral by remember { mutableStateOf<Long?>(null) }
    val list = rememberLazyListState()
    val controls = remember { primaryFields.associateWith { FocusRequester() } }
    val more = remember { FocusRequester() }
    val strip = remember { FocusRequester() }
    val keys = remember(origins) { origins.map { it.key } }
    var explicitAll by remember { mutableStateOf(false) }
    val requesters = remember { mutableMapOf<Long,FocusRequester>() }
    var menu by remember { mutableStateOf<FocusRequester?>(null) }
    var field by remember { mutableStateOf<SourceField?>(null) }
    val cards = remember(view,limit,focus,requested) { view.page(surface,limit,requested ?: focus) }
    val latest by rememberUpdatedState(view)
    var lastOk by remember { mutableLongStateOf(-1000L) }
    var pressed by remember { mutableStateOf<Pair<Long,Long>?>(null) }

    fun move(id: Long?) {
        requested = id
        ticket++
    }
    fun apply(next: Criteria) {
        removed = false
        criteria = next
        catalog.reorder()
        revision++
        limit = 100
    }
    fun leaveCards() {
        moved = true
        inCards = false
        requested = null
        pressed = null
    }
    fun chooseOrigin(key: String?) {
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
        val current = latest.cards.singleOrNull { it.id == id } ?: return
        if (batch != generation || !current.eligible || menu != null || now-lastOk < 650 ||
            !valid(batch,current.stream)) return
        lastOk = now
        onChoose(current.stream,current.position)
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
    LaunchedEffect(view,activeId,restore,menu,ticket) {
        if (menu != null) return@LaunchedEffect
        val target = when {
            restore != null -> view.nearest(catalog.cards.getOrNull(restore)?.id,restore)
            lateral != null -> view.nearest(lateral,0)
            requested != null -> view.nearest(requested,previous)
            !moved -> view.nearest(activeId)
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
            if (!loading || criteria.isNotEmpty()) strip.requestFocus()
            return@LaunchedEffect
        }
        val index = view.cards.indexOf(target)
        if (index >= cards.size) {
            limit = ((index/100)+1)*100
            withFrameNanos { }
        }
        // During a reorder an old visible index can still refer to a different key.
        // Wait for the matching composition and stop if navigation left the list.
        val command = ticket
        if (lateral != null) withFrameNanos { }
        repeat(3) {
            if (command != ticket || menu != null ||
                !(lateral != null || inCards || requested != null || !moved || restore != null)) return@LaunchedEffect
            if (list.layoutInfo.visibleItemsInfo.none { it.index == index && it.key == target.id }) {
                list.scrollToItem(index)
            }
            withFrameNanos { }
            if (command != ticket || menu != null ||
                !(lateral != null || inCards || requested != null || !moved || restore != null)) return@LaunchedEffect
            if (list.layoutInfo.visibleItemsInfo.any { it.index == index && it.key == target.id } &&
                requesters[target.id]?.requestFocus() == true) {
                lateral = null
                if (restore != null) restored()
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
            moved = true
            catalog.anchor()
        }
        false
    },verticalArrangement=Arrangement.spacedBy(if (surface == SourceSurface.INITIAL) 3.dp else 5.dp)) {
        if (summary != null) line("▶ "+stringResource(R.string.sources_playing)+" · "+summary,13,Modifier.basicMarquee(),mint,true)
        OriginStrip(origins,names,chosen,view,strip,controls.getValue(SourceField.AUDIO),
            ::leaveCards,::chooseOrigin) { step(it) }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            for (item in primaryFields) {
                val value = if (item == SourceField.ORDER) order.name else criteria[item]
                val full = label(item,value,names)
                val short = !wide && item == SourceField.ORDER && order == SourceOrder.RESOLUTION_SIZE
                val shown = if (short) stringResource(R.string.manual_resolution_size_short) else full
                Control(item.name,shown,Modifier.weight(fieldWeight(item,wide))
                    .semantics { if (short) contentDescription = full }
                    .focusProperties { up = strip; down = more }
                    .onFocusChanged { if (it.isFocused) leaveCards() },
                    stringResource(labels.getValue(item)),criteria.containsKey(item),controls.getValue(item),compact=wide) { open(item) }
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
        val inlineTotal = surface == SourceSurface.INITIAL && reason == null && !view.pending
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())
                .onFocusChanged { if (it.hasFocus) leaveCards() }.focusGroup()
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.DirectionDown) false else {
                        if (event.type == KeyEventType.KeyDown) view.nearest(focus,previous)?.let { move(it.id) }
                        true
                    }
                },horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                Control("more",stringResource(R.string.manual_more)+(if (extras.isEmpty()) "" else " +${extras.size}"),
                    applied=extras.isNotEmpty(),requester=more) { open(null) }
                if (criteria.isNotEmpty()) Control("clear",stringResource(R.string.stream_filter_clear)) {
                    initialized = true
                    explicitAll = false
                    apply(if (surface == SourceSurface.EPISODE) criteria.filterKeys { it == SourceField.ORIGIN } else emptyMap())
                    if (surface != SourceSurface.EPISODE) onClear()
                    controls.getValue(SourceField.AUDIO).requestFocus()
                }
                if (view.pending) Control("reorder",stringResource(R.string.manual_reorder)) {
                    // Keep a stable focus owner while the reorder action leaves composition.
                    val anchor = focus ?: view.cards.firstOrNull()?.id
                    more.requestFocus()
                    apply(criteria)
                    move(anchor)
                }
                Control("reload",stringResource(R.string.sources_reload),click=reload)
                if (onBack != null) Control("back",stringResource(if (surface == SourceSurface.CURRENT)
                    R.string.sources_close else R.string.action_back),click=onBack)
            }
            if (inlineTotal) line(total,12,Modifier.padding(start=4.dp).widthIn(max=154.dp).basicMarquee())
        }
        if (extras.isNotEmpty()) line(extras.map { (k,v) ->
            stringResource(labels.getValue(k))+" "+label(k,v,names)
        }.joinToString(" · "),12,Modifier.basicMarquee(),mint)
        if (!inlineTotal) line(listOfNotNull(total,reason).joinToString(" · "),12,color=silver)
        if (cards.isEmpty()) {
            line(when {
                criteria.isNotEmpty() -> stringResource(R.string.stream_filter_empty)
                loading -> stringResource(R.string.manual_search)
                else -> error ?: stringResource(R.string.stream_no_streams)
            },14,Modifier.padding(8.dp).basicMarquee())
        }
        LazyColumn(modifier=Modifier.fillMaxWidth().weight(1f),state=list,verticalArrangement=Arrangement.spacedBy(5.dp)) {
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
                            if (moved) catalog.anchor()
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
                                if (down && event.nativeKeyEvent.repeatCount == 0) pressed = card.id to generation
                                if (!down) {
                                    val token = pressed
                                    pressed = null
                                    if (token?.first == card.id) confirm(card.id,token.second)
                                }
                                true
                            }
                            Key.DirectionUp,Key.DirectionDown -> {
                                if (down) {
                                    val step = if (event.key == Key.DirectionUp) -1 else 1
                                    val next = generateSequence(index+step) { it+step }.takeWhile { it in view.cards.indices }
                                        .firstOrNull { view.cards[it].eligible }
                                    if (next != null) move(view.cards[next].id)
                                    else if (step < 0) more.requestFocus()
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
                    }.clip(shape).background(if (focused) Color(0xFF35404C) else graphite)
                    .border(2.dp,if (focused) silver else Color.Transparent,shape)
                    .then(if (observer != null && focused) Modifier.drawWithContent {
                        drawContent()
                        observer.drawn(card.position)
                    } else Modifier)
                    .clickable(enabled=card.eligible) { confirm(card.id,generation) }.padding(horizontal=10.dp,vertical=7.dp)
                ) {
                    CardBody(card,names[card.origin] ?: card.stream.addonName,activeId == card.id,focused,
                        streamProviderHeader(card.stream,cards.getOrNull(index-1)?.stream),party(card.stream))
                }
            }
        }
    }
    if (observer != null) SideEffect { observer.composed(System.nanoTime()-started) }
    if (menu != null) Options(field,criteria,order,origins,names,view,{
        if (menu === more && field != null) field = null else dismiss()
    },{ field = it }) { selected,value ->
        when (selected) {
            SourceField.ORDER -> {
                session.value = SourceOrder.valueOf(checkNotNull(value))
                apply(criteria)
            }
            SourceField.ORIGIN -> chooseOrigin(value)
            else -> apply(if (value == null) criteria-selected else criteria+(selected to value))
        }
        dismiss()
    }
}

@Composable
internal fun SharedChoice(host: String, onClick: () -> Unit) {
    Control("shared",stringResource(R.string.party_source)+" · "+host,click=onClick)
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
        Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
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
                    val ink = if (active) graphite else if (enabled) Color.White else silver.copy(alpha=0.78f)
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
                        .clickable(enabled=enabled) { choose(row?.key) }
                        .border(2.dp,if (highlighted) silver else Color.Transparent,shape)
                        .padding(2.dp).background(if (highlighted) Color.Black else Color.Transparent,shape)
                        .padding(2.dp).background(if (active) silver else graphite,shape)
                        .padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                        if (active) line("✓ ",13,color=ink,strong=true)
                        line(name,13,Modifier.widthIn(max=174.dp).then(if (highlighted) Modifier.basicMarquee() else Modifier),ink,true)
                        line(" · $status",12,color=ink)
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
