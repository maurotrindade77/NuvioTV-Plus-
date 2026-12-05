package com.nuvio.tv.ui.components

import android.content.Context
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.transformations
import com.nuvio.tv.core.image.CustomPosterFallbackInterceptor
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.ui.util.BlurTransformation

internal fun ContinueWatchingItem.continueWatchingOriginalPoster(): String? = when (this) {
    is ContinueWatchingItem.InProgress -> originalPoster
    is ContinueWatchingItem.NextUp -> originalPoster
}

internal class ContinueWatchingArtworkRequest(
    private val model: String?,
    private val widthPx: Int,
    private val heightPx: Int,
    private val shouldBlur: Boolean,
    fallbackUrl: String?,
) {
    private val cacheKey = MemoryCache.Key(
        continueWatchingImageCacheKey(model, widthPx, heightPx, shouldBlur),
        if (fallbackUrl.isNullOrBlank() || fallbackUrl == model) emptyMap()
        else mapOf(CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to fallbackUrl),
    )

    fun build(context: Context, enableCrossfade: Boolean = false): ImageRequest = ImageRequest.Builder(context)
        .data(model)
        .size(widthPx, heightPx)
        .memoryCacheKey(cacheKey)
        .apply {
            if (enableCrossfade) crossfade(true)
            if (shouldBlur) transformations(BlurTransformation())
        }
        .build()
}

/** The built request contains the key extras contributed by Coil transformations. */
internal fun ImageRequest.continueWatchingMemoryCacheKey(): MemoryCache.Key =
    MemoryCache.Key(checkNotNull(memoryCacheKey), memoryCacheKeyExtras)
