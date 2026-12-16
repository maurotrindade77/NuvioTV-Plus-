package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream

internal const val STREAM_FILTER_PAGE_SIZE = 100

internal fun List<Stream>.forAddon(addon: String?): List<Stream> =
    if (addon == null) this else filter { it.matchesOrigin(addon) }

/** Tracks the pre-language/quality picker order used by the Usenet fallback queue. */
data class UsenetFallbackPage(
    private val streams: List<Stream> = emptyList(),
    private val visibleCount: Int = 0,
) {
    internal fun onSearchResult(result: List<Stream>, addon: String?): UsenetFallbackPage {
        val ordered = groupStreamsByProvider(result.forAddon(addon))
        return UsenetFallbackPage(ordered, if (visibleCount == 0) minOf(ordered.size, STREAM_FILTER_PAGE_SIZE) else ordered.size)
    }

    internal fun onStreamDetails(result: List<Stream>, addon: String?, groupByProvider: Boolean = true): UsenetFallbackPage {
        val selected = result.forAddon(addon)
        val ordered = if (groupByProvider) groupStreamsByProvider(selected) else selected
        return UsenetFallbackPage(ordered, visibleCount.coerceIn(minOf(ordered.size, STREAM_FILTER_PAGE_SIZE), ordered.size))
    }

    internal fun more(): UsenetFallbackPage =
        copy(visibleCount = (visibleCount + STREAM_FILTER_PAGE_SIZE).coerceAtMost(streams.size))

    internal fun alternatives(allStreams: List<Stream>): List<Stream> =
        if (visibleCount == 0) allStreams else streams.take(visibleCount)
}

internal fun groupStreamsByProvider(streams: List<Stream>): List<Stream> =
    streams.groupBy { it.addonName }.values.flatMap { addonStreams ->
        addonStreams.groupBy { it.pluginSourceName?.takeIf(String::isNotBlank) ?: it.addonName }
            .entries.sortedBy { it.key.lowercase() }
            .flatMap { it.value }
    }

internal fun streamProviderHeader(stream: Stream, previous: Stream? = null): String? =
    stream.pluginSourceName?.takeIf {
        it.isNotBlank() && it != stream.addonName &&
            (previous?.addonName != stream.addonName || previous.addonSourceKey != stream.addonSourceKey || previous.pluginSourceName != it)
    }
