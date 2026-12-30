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

internal data class OldHit(val channel: LiveChannel, val image: String? = null) {
    val words = channel.title.channelWords()
    val compact = words.replace(" ", "")
}
internal fun List<OldHit>.matchOld(query: String): List<OldHit> {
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
