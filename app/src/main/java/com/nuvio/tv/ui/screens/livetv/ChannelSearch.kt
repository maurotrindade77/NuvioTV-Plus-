package com.nuvio.tv.ui.screens.livetv

import com.nuvio.tv.data.local.LiveChannel
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.supportsExtra
import java.text.Normalizer
import java.util.Locale

private val marks = Regex("\\p{M}+")
private val separators = Regex("[^\\p{L}\\p{N}+]+")
private fun String.channelWords() = Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(marks, "").replace(separators, " ").trim()

internal data class ChannelHit(val channel: LiveChannel, val image: String? = null) {
    // Visiting a category also feeds sports and favorites, which never need search tokens.
    val words by lazy { channel.title.channelWords() }
    val compact by lazy { words.replace(" ", "") }
}

private val nonChannelTypes = setOf("movie", "series", "anime", "episode", "film", "show")

internal fun TvCatalog.channelHits(row: CatalogRow?) = row?.items.orEmpty().filterNot {
    it.apiType.lowercase() in nonChannelTypes
}.map { item ->
    ChannelHit(LiveChannel(origin, item.apiType, item.id, item.name, addon.displayName), item.logo ?: item.poster)
}

// Bounded, in-memory only. Older categories remain searchable without a catalog crawl.
internal fun rememberChannels(page: List<ChannelHit>, previous: List<ChannelHit>) =
    (page.asSequence() + previous.asSequence()).distinctBy { it.channel.key }.take(2000).toList()

internal fun TvGuide.channelIndex(): List<ChannelHit> = buildList {
    catalog?.channelHits(row)?.let { addAll(it) }
    addAll(visited)
    lists.favorites.forEach { add(ChannelHit(it)) }
    lists.recent.forEach { add(ChannelHit(it)) }
}.distinctBy { it.channel.key }

// Both inputs have already been folded and whitespace collapsed by channelWords.
// Check whole tokens or a contiguous phrase without splitting every station name.
private fun String.containsPhrase(phrase: String): Boolean {
    var from = 0
    while (true) {
        val at = indexOf(phrase, from)
        if (at < 0) return false
        val end = at + phrase.length
        if ((at == 0 || this[at - 1] == ' ') && (end == length || this[end] == ' ')) return true
        from = at + 1
    }
}

internal fun List<ChannelHit>.matchingChannels(query: String): List<ChannelHit> {
    val words = query.channelWords()
    if (words.isEmpty()) return emptyList()
    val compact = words.replace(" ", "")
    val parts = words.split(' ')
    val initials = parts.size > 1 && parts.all { it.length <= 2 }
    // Stable exact / prefix / other ordering in a single pass.
    val exact = ArrayList<ChannelHit>()
    val prefixes = ArrayList<ChannelHit>()
    val others = ArrayList<ChannelHit>()
    for (hit in this) {
        if (initials) {
            if (!hit.words.containsPhrase(compact) && !hit.words.containsPhrase(words)) continue
        } else if (!hit.compact.contains(compact) && !parts.all { part ->
            if (part.length <= 2 && parts.size > 1) hit.words.containsPhrase(part) else hit.words.contains(part)
        }) continue
        when {
            hit.compact == compact -> exact.add(hit)
            hit.compact.startsWith(compact) -> prefixes.add(hit)
            else -> others.add(hit)
        }
    }
    if (prefixes.isNotEmpty()) exact.addAll(prefixes)
    if (others.isNotEmpty()) exact.addAll(others)
    return exact
}

// Only offer endpoints that explicitly advertise search, including search-only catalogs.
// Required arguments that this TV UI cannot supply make an endpoint ineligible.
internal fun searchCatalogs(origins: Map<String, Addon>) = origins.flatMap { (origin, addon) ->
    addon.catalogs.filter { descriptor ->
        val required = descriptor.extraRequired + descriptor.extra.filter { it.isRequired }.map { it.name }
        addon.enabled && descriptor.apiType.lowercase() in setOf("tv", "channel") &&
            descriptor.supportsExtra("search") && required.all {
                it.equals("search", true) || it.equals("genre", true)
            }
    }.map { TvCatalog(origin, addon, it) }.filter { !it.required || it.initial != null }
}.distinctBy { it.key }

internal data class ChannelSearch(
    val query: String = "",
    val catalog: TvCatalog? = null,
    val category: String? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val results: CatalogRow? = null,
) {
    val canSubmit get() = catalog != null && !loading && results == null &&
        query.channelWords().count { it.isLetterOrDigit() } >= 2 &&
        (!catalog.required || category in catalog.categories)
    val canPage get() = !loading && results?.hasMore == true && catalog?.descriptor?.supportsExtra("skip") == true
}
