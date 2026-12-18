package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamDebridCacheState
import kotlinx.coroutines.flow.MutableStateFlow

internal enum class SourceOrder { BRAZIL, RESOLUTION, ORIGINAL, RESOLUTION_SIZE }
internal enum class SourceSurface(val paged: Boolean) { INITIAL(true), CURRENT(true), EPISODE(false) }
internal enum class SourceField { ORIGIN, AUDIO, QUALITY, ORDER, SUBTITLE, TYPE, IMAGE, CODEC, FORMAT }
internal val primaryFields = listOf(SourceField.AUDIO, SourceField.QUALITY, SourceField.ORDER)
internal val extraFields = listOf(SourceField.SUBTITLE, SourceField.TYPE, SourceField.IMAGE,
    SourceField.CODEC, SourceField.FORMAT)

internal fun fieldWeight(field: SourceField, wide: Boolean): Float =
    if (field == SourceField.ORDER) (if (wide) 1.15f else 1.35f) else 1f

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

internal object ManualOrderSession {
    private val orders = mutableMapOf<Int,MutableStateFlow<SourceOrder>>()
    @Synchronized fun forProfile(profile: Int) = orders.getOrPut(profile) { MutableStateFlow(SourceOrder.BRAZIL) }
}

/** Only keyed installations use this opaque token. Names remain compatible with legacy queues. */
internal fun Stream.matchesOrigin(token: String?) =
    token == null || if (token.startsWith("\u0000")) originKey() == token.drop(1) else addonName == token

internal fun Stream.originKey() = addonSourceKey ?: serverTarget?.let { "server:${it.item.connectionId}" }
    ?: "group:$addonName"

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
    val values = mapOf(
        SourceField.ORIGIN to setOf(origin),
        SourceField.AUDIO to tags.audio.ifEmpty { setOf(if (tags.conflict) "uncertain" else "unknown") },
        SourceField.QUALITY to setOf(tags.quality),
        SourceField.SUBTITLE to tags.subs.ifEmpty { setOf("unknown") },
        SourceField.TYPE to tags.types.ifEmpty { setOf("unknown") },
        SourceField.IMAGE to tags.image.ifEmpty { setOf("unknown") },
        SourceField.CODEC to tags.codecs.ifEmpty { setOf("unknown") },
        SourceField.FORMAT to tags.formats.ifEmpty { setOf("unknown") }
    )
}

internal data class SourceView(
    val cards: List<SourceCard>,
    val counts: Map<SourceField, Map<String?,Int>>,
    val eligibleOrigins: Set<String>,
    val checkingOrigins: Set<String>,
    val pending: Boolean
) {
    fun page(surface: SourceSurface, limit: Int, focus: Long?) =
        if (!surface.paged) cards else cards.take(maxOf(limit, ((cards.indexOfFirst { it.id == focus }.coerceAtLeast(0) / 100)+1)*100))

    fun nearest(id: Long?, previous: Int = 0): SourceCard? {
        cards.firstOrNull { it.id == id && it.eligible }?.let { return it }
        val index = cards.indices.filter { cards[it].eligible }.minByOrNull { kotlin.math.abs(it-previous) }
        return index?.let(cards::get)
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
    private var last: SourceView? = null
    private var lastChoice: Pair<Criteria,SourceOrder>? = null
    private var anchored = false

    fun anchor() { anchored = true }
    fun reorder() { anchored = false; last = null }

    private fun identity(s: Stream): List<Any?> = listOf(
        s.originKey(),s.pluginSourceName,s.serverTarget?.key() ?: s.getEffectiveInfoHash() ?: s.ytId ?:
            s.behaviorHints?.videoHash ?: s.behaviorHints?.filename ?: s.clientResolve?.filename ?:
            s.nzbUrl ?: s.url?.substringBefore('?') ?: s.externalUrl?.substringBefore('?'),
        s.getEffectiveFileIdx(),s.fileMustInclude,s.clientResolve?.serviceIndex
    )
    private fun template(s: Stream) = listOf(s.originKey(),s.pluginSourceName,s.name,s.title,s.description,s.quality,s.fileIdx)
    private fun update(input: List<Stream>) {
        val old = cards
        val byIdentity = old.groupBy { identity(it.stream) }
        val byTemplate = old.groupBy { template(it.stream) }
        val newIds = input.groupingBy(::identity).eachCount()
        val newTemplates = input.groupingBy(::template).eachCount()
        val used = mutableSetOf<Long>()
        val cache = old.associate { it.stream to it.tags }.toMutableMap()
        val exact = old.groupBy { it.stream }.mapValues { ArrayDeque(it.value) }
        val unchanged = input.map { exact[it]?.removeFirstOrNull()?.also { c -> used.add(c.id) } }
        cards = input.mapIndexed { index, s ->
            val key = identity(s)
            val label = template(s)
            val prior = unchanged[index] ?: (
                byIdentity[key]?.singleOrNull()?.takeIf { newIds[key] == 1 && key[2] != null } ?:
                byTemplate[label]?.singleOrNull()?.takeIf { newTemplates[label] == 1 && s.name != null &&
                    (s.description != null || s.title != null) && s.getEffectiveInfoHash() == null }
            )?.takeIf { used.add(it.id) }
            val evidence = cache.getOrPut(s) { classified++; SourceClassifier.read(s) }
            SourceCard(prior?.id ?: ++serial,s,evidence,index)
        }
        snapshot = input
    }

    fun project(input: List<Stream>, selected: Criteria, order: SourceOrder): SourceView {
        val choice = selected to order
        if (snapshot === input && lastChoice == choice) last?.let { return it }
        if (snapshot !== input) update(input)
        val counts = SourceField.entries.associateWith { field ->
            mutableMapOf<String?,Int>(null to 0).also { map -> selected[field]?.let { map[it] = 0 } }
        }
        val eligible = mutableSetOf<String>()
        val checking = mutableSetOf<String>()
        val matches = cards.filter { card ->
            val misses = selected.keys.filter { selected[it] !in card.values[it].orEmpty() }
            if (misses.isEmpty() || misses.singleOrNull() == SourceField.ORIGIN) {
                if (card.eligible) eligible += card.origin
                else if (card.access == 2) checking += card.origin
            }
            for ((field, options) in card.values) {
                val aggregate = counts.getValue(field)
                val increment = if (misses.isEmpty() || misses.singleOrNull() == field) 1 else 0
                aggregate[null] = aggregate.getValue(null) + increment
                for (key in options) aggregate[key] = (aggregate[key] ?: 0) + increment
            }
            misses.isEmpty()
        }
        val ordered = when (order) {
            SourceOrder.ORIGINAL -> matches
            SourceOrder.RESOLUTION_SIZE -> matches.sortedWith(compareBy<SourceCard> { it.access }
                .thenByDescending { it.tags.pixels }
                .thenByDescending { it.stream.behaviorHints?.videoSize?.takeIf { size -> size > 0L } })
            SourceOrder.BRAZIL -> matches.sortedWith(compareBy<SourceCard> { it.access }.thenBy { it.tags.priority }
                .thenByDescending { it.tags.pixels })
            SourceOrder.RESOLUTION -> matches.sortedWith(compareBy<SourceCard> { it.access }.thenByDescending { it.tags.pixels }
                .thenBy { it.tags.priority })
        }
        val pinned = last?.cards?.takeIf { anchored && choice == lastChoice }
        val sequence = if (pinned == null) ordered else {
            val pending = ordered.associateBy { it.id }.toMutableMap()
            pinned.mapNotNull { pending.remove(it.id) } + pending.values
        }
        lastChoice = choice
        return SourceView(sequence,counts,eligible,checking,sequence != ordered).also { last = it }
    }
}
