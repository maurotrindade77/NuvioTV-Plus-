package com.nuvio.tv.ui.screens.home

import android.content.Context
import androidx.compose.runtime.Immutable
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.Collection
import com.nuvio.tv.domain.model.PLACEHOLDER_IMAGE_URL
import com.nuvio.tv.domain.model.stableItemKey
import com.nuvio.tv.ui.util.StableList
import com.nuvio.tv.ui.util.asStable

internal fun baseline(
    homeRow: HomeRow.PlaceholderCatalog,
    index: Int,
    showCatalogTypeSuffix: Boolean,
): HeroCarouselRow {
    val stableRowKey = homeRow.stableCatalogKey
    val fakeItemCount = 8
    val fakeItems = (0 until fakeItemCount).map { i ->
        val fakeId = "__placeholder_${homeRow.catalogKey}_$i"
        ModernCarouselItem(
            key = "${stableRowKey}_$i",
            title = "",
            subtitle = null,
            // Dummy URL triggers shimmer instead of MonochromePosterPlaceholder
            imageUrl = PLACEHOLDER_IMAGE_URL,
            heroPreview = HeroPreview(
                title = "", logo = null, description = null,
                contentTypeText = null, yearText = null, imdbText = null,
                genres = StableList(emptyList()), poster = null, backdrop = null,
                imageUrl = PLACEHOLDER_IMAGE_URL
            ),
            payload = ModernPayload.Catalog(
                focusKey = "placeholder_${homeRow.catalogKey}_$i",
                itemId = fakeId,
                itemType = homeRow.apiType,
                addonBaseUrl = homeRow.addonBaseUrl,
                trailerTitle = "",
                trailerReleaseInfo = null,
                trailerApiType = homeRow.apiType
            )
        )
    }.asStable()
    val placeholderTitle = if (showCatalogTypeSuffix) {
        homeRow.displayTitle
    } else {
        homeRow.catalogName.replaceFirstChar { it.uppercase() }
    }
    return HeroCarouselRow(
        key = stableRowKey,
        title = placeholderTitle,
        globalRowIndex = index,
        catalogId = homeRow.catalogId,
        addonId = homeRow.addonId,
        apiType = homeRow.apiType,
        items = fakeItems,
        isLoading = true
    )
}
