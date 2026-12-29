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
    val words = channel.title.channelWords()
    val compact = words.replace(" ", "")
}

internal fun TvCatalog.channelHits(row: CatalogRow?) = row?.items.orEmpty().filterNot {
    it.apiType.lowercase() in setOf("movie", "series", "anime", "episode", "film", "show")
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

internal fun List<ChannelHit>.matchingChannels(query: String): List<ChannelHit> {
    val words = query.channelWords()
    if (words.isEmpty()) return emptyList()
    val compact = words.replace(" ", "")
    val parts = words.split(' ')
    return filter { hit ->
        // Short station names such as GE TV must match whole tokens, including GETV.
        val tokens = hit.words.split(' ')
        if (parts.size > 1 && parts.all { it.length <= 2 }) {
            compact in tokens || tokens.windowed(parts.size).any { it == parts }
        } else hit.compact.contains(compact) || parts.all { part ->
            if (part.length <= 2 && parts.size > 1) part in tokens else hit.words.contains(part)
        }
    }.sortedBy {
        when {
            it.compact == compact -> 0
            it.compact.startsWith(compact) -> 1
            else -> 2
        }
    }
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
