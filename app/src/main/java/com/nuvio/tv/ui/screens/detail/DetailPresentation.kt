package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.data.local.AudioLanguageOption
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.Video
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

internal fun Meta.canPresentBeforeEnrichment(): Boolean =
    id.isNotBlank() && name.isNotBlank() && when (type) {
        ContentType.MOVIE -> true
        ContentType.SERIES -> videos.any { it.id.isNotBlank() && it.season != null && it.episode != null }
        else -> false
    }

// If playback needs TMDB's original language, keep C50's ordering.
internal fun waitsForOriginalLanguage(primary: String, secondary: String?): Boolean =
    primary == AudioLanguageOption.ORIGINAL || secondary == AudioLanguageOption.ORIGINAL

/**
 * Give a cache hit one render. Only the waiter times out, never the lookup itself.
 * A slow optional lookup can populate the same screen later without repeating the
 * add-on request, the play action, progress initialization or the default selection.
 */
internal suspend fun resolveDetailPresentation(
    base: Meta,
    isCurrent: () -> Boolean,
    allowEarlyDisplay: suspend () -> Boolean,
    presentEarly: (Meta) -> Unit,
    enrich: suspend () -> Meta,
): Meta? = coroutineScope {
    val pending = async {
        try {
            enrich()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Optional metadata is not a prerequisite for a valid add-on response.
            base
        }
    }
    val quick = withTimeoutOrNull(200L) { pending.await() }
    // Reading the playback preference must not become a second, unbounded wait.
    if (quick == null && isCurrent() && !pending.isCompleted &&
        withTimeoutOrNull(50L) { allowEarlyDisplay() } == true && isCurrent() && !pending.isCompleted
    ) {
        presentEarly(base)
    }
    (quick ?: pending.await()).takeIf { isCurrent() }
}

// Only id, season and episode are inputs to watched-by-video-id projection.
internal fun sameEpisodeKeys(a: List<Video>?, b: List<Video>?): Boolean {
    if (a === b) return true
    if (a == null || b == null || a.size != b.size) return false
    return a.indices.all { i ->
        val left = a[i]
        val right = b[i]
        left.id == right.id && left.season == right.season && left.episode == right.episode
    }
}

internal fun resolveSeasonPosters(meta: Meta, seasons: List<Int>): Map<Int, String>? {
    if (seasons.isEmpty()) return null
    val posters = linkedMapOf<Int, String?>()
    for (season in seasons) posters[season] = null
    var missing = posters.size
    for (video in meta.videos) {
        val season = video.season ?: continue
        val poster = video.seasonPoster
        if (!poster.isNullOrBlank() && season in posters && posters[season] == null) {
            posters[season] = poster
            if (--missing == 0) break
        }
    }
    val result = linkedMapOf<Int, String>()
    for ((season, poster) in posters) {
        val value = poster ?: meta.seasonPosters[season]
        if (!value.isNullOrBlank()) result[season] = value
    }
    return result.takeIf { it.isNotEmpty() }
}

// A late description must not replay initialization, switch seasons or reset progress.
internal fun MetaDetailsUiState.withDetailArtwork(updated: Meta): MetaDetailsUiState {
    val displayed = meta ?: return this
    if (isLoading || error != null || displayed.id != updated.id || displayed.apiType != updated.apiType) return this
    return copy(
        meta = updated,
        episodesForSeason = if (displayed.videos === updated.videos) episodesForSeason
            else getEpisodesForSeason(updated, selectedSeason)
    )
}

internal fun getEpisodesForSeason(meta: Meta, season: Int): List<Video> {
    val videos = meta.videos
    if (meta.apiType.equals("tv", ignoreCase = true)) {
        // Match Mobile's groupedEpisodesForDisplay: ignore unnumbered EPG
        // rows and group videos without a season under specials (season 0).
        return videos
            .filter { (it.season != null || it.episode != null) && (it.season ?: 0) == season }
            .map { if (it.season == null) it.copy(season = 0) else it }
            .sortedBy { it.episode }
    }
    val filtered = videos.filter { it.season == season }
    if (filtered.isNotEmpty()) return filtered.sortedBy { it.episode }
    // Fallback: if no videos match the season (e.g. "other" type with
    // null seasons), return all videos with synthetic season/episode
    // numbers so the episode UI can track watched state.
    if (videos.isNotEmpty() && videos.all { it.season == null }) {
        return videos.mapIndexed { index, video ->
            video.copy(season = 1, episode = index + 1)
        }
    }
    return emptyList()
}
