package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamDebridCacheState

internal enum class SourceSurface(val paged: Boolean) { INITIAL(true), CURRENT(true), EPISODE(false) }
internal enum class SourceField { ORIGIN, AUDIO, QUALITY, SUBTITLE, TYPE, IMAGE, CODEC, FORMAT }
internal val primaryFields = listOf(SourceField.AUDIO, SourceField.QUALITY)
internal val extraFields = listOf(SourceField.SUBTITLE, SourceField.TYPE, SourceField.IMAGE,
    SourceField.CODEC, SourceField.FORMAT)

/** Index zero is All. Resolve each step from the full installation list, including disabled rows. */
internal fun neighborOrigin(keys: List<String>, selected: String?, eligible: Set<String>,
                            right: Boolean, rtl: Boolean): Int? {
    val step = if (right != rtl) 1 else -1
    var index = keys.indexOf(selected) + 1 + step
    while (index in 0..keys.size) {
        if (index == 0 || keys[index-1] in eligible) return index
        index += step
    }
    return null
}

internal typealias Criteria = Map<SourceField,String>

/** Only keyed installations use this opaque token. Names remain compatible with legacy queues. */
internal fun Stream.matchesOrigin(token: String?) =
    token == null || if (token.startsWith("\u0000")) originKey() == token.drop(1) else addonName == token

internal fun Stream.originKey() = addonSourceKey ?: serverTarget?.let { "server:${it.item.connectionId}" }
    ?: "group:$addonName"

// The same addon may be installed twice with the same name and file URLs.
internal fun Stream.manualKey(occurrence: Int = 0) = originKey() + "\u0000" + stableKey(occurrence)

internal data class SourceCard(
    val id: Long, val stream: Stream, val tags: SourceEvidence, val position: Int
) {
    val origin = stream.originKey()
    private val direct = !stream.url.isNullOrBlank() && !stream.getStreamUrl().isNullOrBlank()
    val access = when {
        direct || stream.serverTarget != null || stream.isDirectDebrid() ||
            stream.debridCacheStatus?.state == StreamDebridCacheState.CACHED -> 0
        stream.debridCacheStatus?.state == StreamDebridCacheState.CHECKING -> 2
        else -> 1
    }
    val eligible = direct || stream.serverTarget != null || stream.isUsenet() || stream.isDirectDebrid() ||
        !stream.externalUrl.isNullOrBlank() || !stream.ytId.isNullOrBlank() ||
        (stream.isTorrent() && access != 2 && stream.debridCacheStatus?.state != StreamDebridCacheState.NOT_CACHED)
    val audio get() = tags.audio.ifEmpty { if (tags.conflict) uncertain else unknown }

    // Read directly from evidence instead of retaining an eight-entry map and
    // per-field placeholder sets on every card, including those off screen.
    inline fun visit(field: SourceField, emit: (String) -> Unit) {
        val options = when (field) {
            SourceField.ORIGIN -> return emit(origin)
            SourceField.QUALITY -> return emit(tags.quality)
            SourceField.AUDIO -> audio
            SourceField.SUBTITLE -> tags.subs
            SourceField.TYPE -> tags.types
            SourceField.IMAGE -> tags.image
            SourceField.CODEC -> tags.codecs
            SourceField.FORMAT -> tags.formats
        }
        if (options.isEmpty()) emit("unknown") else for (value in options) emit(value)
    }

    fun matches(field: SourceField, key: String): Boolean {
        visit(field) { if (it == key) return true }
        return false
    }

    private companion object {
        val unknown = setOf("unknown")
        val uncertain = setOf("uncertain")
    }
}

private inline fun <T, K> List<T>.keepBrowsedRows(order: List<K>, key: (T) -> K): List<T> {
    if (order.isEmpty()) return this
    val remaining = associateByTo(LinkedHashMap(), key)
    return buildList(size) {
        for (id in order) remaining.remove(id)?.let { add(it) }
        addAll(remaining.values)
    }
}

internal data class StreamRow(val stream: Stream, val position: Int, val key: String)

internal fun streamRows(streams: List<Stream>, order: List<String>): List<StreamRow> {
    val seen = mutableMapOf<String, Int>()
    return streams.mapIndexed { index, stream ->
        val base = stream.stableKey(0)
        val n = seen.getOrDefault(base, 0)
        seen[base] = n + 1
        StreamRow(stream, index, if (n == 0) base else stream.stableKey(n))
    }.keepBrowsedRows(order) { it.key }
}

internal data class SourceView(
    val cards: List<SourceCard>,
    val counts: Map<SourceField, Map<String?,Int>>,
    val eligibleOrigins: Set<String>,
    val checkingOrigins: Set<String>
) {
    // Keep the rows already being browsed in place. Only remember opaque IDs, never
    // stale streams or their positions. The new batch owns eligibility and playback.
    fun inNavigationOrder(order: List<Long>): SourceView {
        if (order.isEmpty() || cards.isEmpty()) return this
        return copy(cards = cards.keepBrowsedRows(order) { it.id })
    }

    // Each projection (including a reordered copy) owns its own display indices.
    private val indices by lazy { cards.indices.associateBy { cards[it].id } }
    fun positionOf(id: Long?): Int = if (id == null) -1 else indices[id] ?: -1

    fun pageSize(surface: SourceSurface, limit: Int, focus: Long?): Int {
        if (!surface.paged || limit >= cards.size) return cards.size
        val focusedPage = (positionOf(focus).coerceAtLeast(0) / 100 + 1) * 100
        return maxOf(limit, focusedPage).coerceAtMost(cards.size)
    }

    fun page(surface: SourceSurface, limit: Int, focus: Long?) =
        cards.subList(0, pageSize(surface, limit, focus))

    fun nearest(id: Long?, previous: Int = 0): SourceCard? {
        cards.getOrNull(positionOf(id))?.takeIf { it.eligible }?.let { return it }
        if (cards.isEmpty()) return null
        val pivot = previous.coerceIn(cards.indices)
        for (distance in cards.indices) {
            cards.getOrNull(pivot - distance)?.takeIf { it.eligible }?.let { return it }
            if (distance > 0) cards.getOrNull(pivot + distance)?.takeIf { it.eligible }?.let { return it }
        }
        return null
    }
}

/** One owner per profile/content/screen. The only retained snapshot is the latest batch. */
internal class ManualCatalog {
    private var serial = 0L
    var classified = 0
        private set
    private var snapshot: List<Stream>? = null
    var cards: List<SourceCard> = emptyList()
        private set
    private var reference = emptyList<SourceCard>()
    private var installationOrder = emptyList<String>()

    private fun identity(s: Stream): List<Any?> = listOf(
        s.originKey(),s.pluginSourceName,s.serverTarget?.key() ?: s.getEffectiveInfoHash() ?: s.ytId ?:
            s.behaviorHints?.videoHash ?: s.behaviorHints?.filename ?: s.clientResolve?.filename ?:
            s.nzbUrl ?: s.url?.substringBefore('?') ?: s.externalUrl?.substringBefore('?'),
        s.getEffectiveFileIdx(),s.fileMustInclude,s.clientResolve?.serviceIndex
    )
    private fun template(s: Stream) = listOf(s.originKey(),s.pluginSourceName,s.name,s.title,s.description,s.quality,s.fileIdx)
    private fun update(input: List<Stream>) {
        val old = cards
        if (input.isEmpty()) {
            cards = emptyList()
            snapshot = input
            return
        }
        // On initial load and append-only batches, the prefix already owns its IDs.
        // Any replacement or insertion still goes through full identity reconciliation.
        if (old.size <= input.size && old.indices.all { old[it].stream === input[it] }) {
            val cache = old.associateTo(mutableMapOf()) { it.stream to it.tags }
            cards = buildList(input.size) {
                addAll(old)
                for (index in old.size until input.size) {
                    val stream = input[index]
                    val tags = cache.getOrPut(stream) { classified++; SourceClassifier.read(stream) }
                    add(SourceCard(++serial, stream, tags, index))
                }
            }
            snapshot = input
            return
        }
        // Reserve exact matches in occurrence order before considering any changed links.
        // A late batch can add rows anywhere, including before the current selection.
        val exact = HashMap<Stream, ArrayDeque<SourceCard>>(old.size)
        val cache = HashMap<Stream, SourceEvidence>(input.size)
        for (card in old) {
            exact.getOrPut(card.stream) { ArrayDeque(1) }.addLast(card)
            cache[card.stream] = card.tags
        }
        var matched = 0
        val unchanged = input.map { exact[it]?.removeFirstOrNull()?.also { matched++ } }
        // If either side is exhausted there cannot be a replacement. Avoid building
        // the identity, slot and template indexes for insertions, removals and moves.
        val replacement = if (matched < minOf(old.size, input.size))
            replacementLookup(old, input, unchanged) else null
        cards = input.mapIndexed { index, s ->
            val exactCard = unchanged[index]
            if (exactCard?.stream === s && exactCard.position == index) return@mapIndexed exactCard
            val prior = exactCard ?: replacement?.invoke(s)
            val evidence = exactCard?.tags
                ?: cache.getOrPut(s) { classified++; SourceClassifier.read(s) }
            SourceCard(prior?.id ?: ++serial, s, evidence, index)
        }
        snapshot = input
    }

    private fun replacementLookup(
        old: List<SourceCard>, input: List<Stream>, unchanged: List<SourceCard?>
    ): (Stream) -> SourceCard? {
        val used = unchanged.mapNotNullTo(HashSet()) { it?.id }
        val byIdentity = old.groupBy { identity(it.stream) }
        val bySlot = old.filter { it.stream.responseIndex != null }
            .groupBy { identity(it.stream) to it.stream.responseIndex }
        val byTemplate = old.groupBy { template(it.stream) }
        val newIds = input.groupingBy(::identity).eachCount()
        val newTemplates = input.groupingBy(::template).eachCount()
        return { s ->
            val key = identity(s)
            val label = template(s)
            (
                byIdentity[key]?.singleOrNull()?.takeIf { newIds[key] == 1 && key[2] != null } ?:
                bySlot[key to s.responseIndex]?.singleOrNull()?.takeIf { key[2] != null } ?:
                byTemplate[label]?.singleOrNull()?.takeIf { newTemplates[label] == 1 && s.name != null &&
                    (s.description != null || s.title != null) && s.getEffectiveInfoHash() == null }
            )?.takeIf { used.add(it.id) }
        }
    }

    // Keep cards in the caller's index space for playing, restoring and confirming.
    // Rebuild the display reference only on a batch or installation change, never on focus/filter.
    fun project(input: List<Stream>, selected: Criteria, installations: List<String> = emptyList()): SourceView {
        if (snapshot !== input || installationOrder != installations) {
            if (snapshot !== input) update(input)
            installationOrder = installations
            val groups = cards.groupBy { it.origin }
            reference = buildList {
                // Unconfigured origins follow the configured row in C22 encounter order.
                for (key in installations.toSet() + groups.keys) {
                    val group = groups[key] ?: continue
                    addAll(group.sortedBy { it.stream.responseIndex ?: Int.MAX_VALUE })
                }
            }
        }
        val fields = SourceField.entries
        val totals = IntArray(fields.size)
        val counts = Array(fields.size) { index ->
            val field = fields[index]
            mutableMapOf<String?,Int>(null to 0).also { map -> selected[field]?.let { map[it] = 0 } }
        }
        val eligible = mutableSetOf<String>()
        val checking = mutableSetOf<String>()
        val matches = reference.filter { card ->
            var missed: SourceField? = null
            var multiple = false
            for ((field, key) in selected) {
                if (card.matches(field, key)) continue
                if (missed != null) {
                    multiple = true
                    break
                }
                missed = field
            }
            if (!multiple && (missed == null || missed == SourceField.ORIGIN)) {
                if (card.eligible) eligible += card.origin
                else if (card.access == 2) checking += card.origin
            }
            for (i in fields.indices) {
                val field = fields[i]
                val aggregate = counts[i]
                val contributes = !multiple && (missed == null || missed == field)
                if (contributes) totals[i]++
                card.visit(field) { key ->
                    // Preserve even unavailable options and their encounter order.
                    val previous = aggregate[key]
                    if (contributes) aggregate[key] = (previous ?: 0) + 1
                    else if (previous == null) aggregate[key] = 0
                }
            }
            missed == null
        }
        val result = fields.associateWith { field ->
            counts[field.ordinal].apply { put(null, totals[field.ordinal]) }
        }
        return SourceView(matches, result, eligible, checking)
    }
}
