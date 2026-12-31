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

@Immutable
internal data class ModernHomePresentationInput(
    val homeRows: List<HomeRow>,
    val catalogRows: List<CatalogRow>,
    val continueWatchingItems: List<ContinueWatchingItem>,
    val upcomingItems: List<ContinueWatchingItem>,
    val useLandscapePosters: Boolean,
    val showCatalogTypeSuffix: Boolean,
    val showFullReleaseDate: Boolean,
    val showImdbRatings: Boolean,
    val detailImdbRatingsVisibility: com.nuvio.tv.domain.model.DetailImdbRatingsVisibility =
        com.nuvio.tv.domain.model.DetailImdbRatingsVisibility.SHOW_ALL,
    val localeTag: String
)

internal fun buildModernHomePresentation(
    input: ModernHomePresentationInput,
    cache: ModernCarouselRowBuildCache,
    context: Context,
    maxCatalogRows: Int? = null,
    previousLookups: CarouselRowLookups? = null
): ModernHomePresentationState {
    val visibleHomeRows = resolveVisibleHomeRows(input)
    val localizedContext = context.withAppLocale()
    val strContinueWatching = localizedContext.getString(R.string.continue_watching)
    val strAirsDate = localizedContext.getString(R.string.cw_airs_date)
    val strUpcoming = localizedContext.getString(R.string.cw_upcoming)
    val strTypeMovie = localizedContext.getString(R.string.type_movie)
    val strTypeSeries = localizedContext.getString(R.string.type_series)

    val waiting = HashMap<HomeRow.PlaceholderCatalog, HeroCarouselRow>()
    val rows = buildList {
        val activeCatalogKeys = LinkedHashSet<String>()
        val activeCollectionKeys = LinkedHashSet<String>()
        val catalogRowLimit = maxCatalogRows?.coerceAtLeast(0)
        var renderedCatalogRows = 0

        if (input.continueWatchingItems.isNotEmpty()) {
            val reuseContinueWatchingRow =
                cache.continueWatchingRow != null &&
                    cache.continueWatchingItems == input.continueWatchingItems &&
                    cache.continueWatchingTitle == strContinueWatching &&
                    cache.continueWatchingAirsDateTemplate == strAirsDate &&
                    cache.continueWatchingUpcomingLabel == strUpcoming &&
                    cache.continueWatchingUseLandscapePosters == input.useLandscapePosters &&
                    cache.continueWatchingShowImdbRatings == input.showImdbRatings
            val continueWatchingRow = if (reuseContinueWatchingRow) {
                checkNotNull(cache.continueWatchingRow)
            } else {
                HeroCarouselRow(
                    key = MODERN_CONTINUE_WATCHING_ROW_KEY,
                    title = strContinueWatching,
                    globalRowIndex = -1,
                    items = input.continueWatchingItems.map { item ->
                        buildContinueWatchingItem(
                            item = item,
                            useLandscapePosters = input.useLandscapePosters,
                            showImdbRatings = input.showImdbRatings,
                            detailImdbRatingsVisibility = input.detailImdbRatingsVisibility,
                            airsDateTemplate = strAirsDate,
                            upcomingLabel = strUpcoming,
                            context = localizedContext
                        )
                    }.asStable()
                )
            }
            cache.continueWatchingItems = input.continueWatchingItems
            cache.continueWatchingTitle = strContinueWatching
            cache.continueWatchingAirsDateTemplate = strAirsDate
            cache.continueWatchingUpcomingLabel = strUpcoming
            cache.continueWatchingUseLandscapePosters = input.useLandscapePosters
            cache.continueWatchingShowImdbRatings = input.showImdbRatings
            cache.continueWatchingRow = continueWatchingRow
            add(continueWatchingRow)
        } else {
            cache.continueWatchingItems = emptyList()
            cache.continueWatchingRow = null
        }

        // Upcoming row (SPLIT_UPCOMING mode)
        val strUpcomingSectionTitle = localizedContext.getString(R.string.upcoming_section_title)
        if (input.upcomingItems.isNotEmpty()) {
            val reuseUpcomingRow =
                cache.upcomingRow != null &&
                    cache.upcomingItems == input.upcomingItems &&
                    cache.upcomingTitle == strUpcomingSectionTitle &&
                    cache.upcomingUseLandscapePosters == input.useLandscapePosters &&
                    cache.upcomingShowImdbRatings == input.showImdbRatings
            val upcomingRow = if (reuseUpcomingRow) {
                checkNotNull(cache.upcomingRow)
            } else {
                HeroCarouselRow(
                    key = MODERN_UPCOMING_ROW_KEY,
                    title = strUpcomingSectionTitle,
                    globalRowIndex = -1,
                    items = input.upcomingItems.map { item ->
                        buildContinueWatchingItem(
                            item = item,
                            useLandscapePosters = input.useLandscapePosters,
                            showImdbRatings = input.showImdbRatings,
                            detailImdbRatingsVisibility = input.detailImdbRatingsVisibility,
                            airsDateTemplate = strAirsDate,
                            upcomingLabel = strUpcoming,
                            context = localizedContext
                        )
                    }.asStable()
                )
            }
            cache.upcomingItems = input.upcomingItems
            cache.upcomingTitle = strUpcomingSectionTitle
            cache.upcomingUseLandscapePosters = input.useLandscapePosters
            cache.upcomingShowImdbRatings = input.showImdbRatings
            cache.upcomingRow = upcomingRow
            add(upcomingRow)
        } else {
            cache.upcomingItems = emptyList()
            cache.upcomingRow = null
        }

        visibleHomeRows.forEachIndexed { index, homeRow ->
            when (homeRow) {
                is HomeRow.Catalog -> {
                    val row = homeRow.row
                    if (catalogRowLimit != null && renderedCatalogRows >= catalogRowLimit) {
                        return@forEachIndexed
                    }
                    renderedCatalogRows++
                    val rowKey = catalogRowKey(row)
                    activeCatalogKeys += rowKey
                    val entry = catalogPresentation(
                        row, rowKey, index, input, cache.catalogRows[rowKey], strTypeMovie, strTypeSeries
                    )
                    cache.catalogRows[rowKey] = entry
                    add(entry.mappedRow)
                }

                is HomeRow.CollectionRow -> {
                    if (catalogRowLimit != null && renderedCatalogRows >= catalogRowLimit) {
                        return@forEachIndexed
                    }
                    val collection = homeRow.collection
                    val rowKey = collectionRowKey(collection)
                    activeCollectionKeys += rowKey
                    val cached = cache.collectionRows[rowKey]
                    val canReuseMappedRow =
                        cached != null &&
                            cached.source == collection

                    val mappedRow = if (canReuseMappedRow) {
                        val cachedMappedRow = checkNotNull(cached).mappedRow
                        if (cachedMappedRow.globalRowIndex == index) {
                            cachedMappedRow
                        } else {
                            cachedMappedRow.copy(globalRowIndex = index)
                        }
                    } else {
                        val occurrenceCounts = mutableMapOf<String, Int>()
                        HeroCarouselRow(
                            key = rowKey,
                            title = collection.title,
                            globalRowIndex = index,
                            items = collection.folders.map { folder ->
                                val occurrence = occurrenceCounts.getOrDefault(folder.id, 0)
                                occurrenceCounts[folder.id] = occurrence + 1
                                buildCollectionFolderItem(
                                    collection = collection,
                                    folder = folder,
                                    occurrence = occurrence
                                )
                            }.asStable()
                        )
                    }

                    cache.collectionRows[rowKey] = ModernCollectionRowBuildCacheEntry(
                        source = collection,
                        mappedRow = mappedRow
                    )
                    add(mappedRow)
                }

                is HomeRow.PlaceholderCatalog -> {
                    if (catalogRowLimit != null && renderedCatalogRows >= catalogRowLimit) {
                        return@forEachIndexed
                    }
                    renderedCatalogRows++
                    val placeholderRow = placeholderPresentation(
                        homeRow, index, input.showCatalogTypeSuffix, cache.placeholderRows
                    )
                    waiting[homeRow] = placeholderRow
                    add(placeholderRow)
                }
            }
        }

        cache.catalogRows.keys.retainAll(activeCatalogKeys)
        cache.collectionRows.keys.retainAll(activeCollectionKeys)
    }

    cache.placeholderRows = waiting
    val lookups = buildCarouselRowLookups(rows, previousLookups)
    return ModernHomePresentationState(
        rows = rows.asStable(),
        lookups = lookups
    )
}

// Catalog arrivals trigger multiple presentations. Preserve the eight immutable
// cards and their focus indexes for each row still waiting for the same source.
internal fun placeholderPresentation(
    homeRow: HomeRow.PlaceholderCatalog,
    index: Int,
    showCatalogTypeSuffix: Boolean,
    previous: Map<HomeRow.PlaceholderCatalog, HeroCarouselRow>
): HeroCarouselRow {
    val placeholderTitle = if (showCatalogTypeSuffix) {
        homeRow.displayTitle
    } else {
        homeRow.catalogName.replaceFirstChar { it.uppercase() }
    }
    previous[homeRow]?.let { row ->
        return if (row.globalRowIndex == index && row.title == placeholderTitle) row
        else row.copy(globalRowIndex = index, title = placeholderTitle)
    }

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

// The preceding row already owns the previews and their original artwork.
// Index it only when rebuilding. Removed cards leave with their old row instead
// of accumulating in an unbounded second cache as the catalog rotates.
internal fun catalogPresentation(
    row: CatalogRow,
    rowKey: String,
    index: Int,
    input: ModernHomePresentationInput,
    previous: ModernCatalogRowBuildCacheEntry?,
    strTypeMovie: String,
    strTypeSeries: String
): ModernCatalogRowBuildCacheEntry {
    val sameOrigin = previous?.takeIf {
        it.source.addonBaseUrl == row.addonBaseUrl && it.source.addonId == row.addonId &&
            it.source.apiType == row.apiType && it.source.catalogId == row.catalogId
    }
    val reuseItems = sameOrigin != null &&
        sameOrigin.useLandscapePosters == input.useLandscapePosters &&
        sameOrigin.showFullReleaseDate == input.showFullReleaseDate &&
        sameOrigin.showImdbRatings == input.showImdbRatings &&
        sameOrigin.localeTag == input.localeTag
    if (reuseItems && sameOrigin.source == row &&
        sameOrigin.showCatalogTypeSuffix == input.showCatalogTypeSuffix
    ) {
        return if (sameOrigin.mappedRow.globalRowIndex == index) sameOrigin
        else sameOrigin.copy(mappedRow = sameOrigin.mappedRow.copy(globalRowIndex = index))
    }

    val items = if (reuseItems && sameOrigin.source.items == row.items) {
        sameOrigin.mappedRow.items
    } else {
        val old = sameOrigin?.mappedRow?.items?.list?.associateBy { it.key }
        val occurrences = HashMap<String, Int>()
        row.items.map { item ->
            val occurrence = occurrences.getOrDefault(item.id, 0)
            occurrences[item.id] = occurrence + 1
            val key = row.stableItemKey(item, occurrence)
            val cached = old?.get(key)?.takeIf { it.metaPreview?.id == item.id }
            if (reuseItems && cached?.metaPreview == item) cached
            else buildCatalogItem(
                item = item,
                row = row,
                useLandscapePosters = input.useLandscapePosters,
                occurrence = occurrence,
                strTypeMovie = strTypeMovie,
                strTypeSeries = strTypeSeries,
                showFullReleaseDate = input.showFullReleaseDate,
                showImdbRatings = input.showImdbRatings,
                previousCachedItem = cached
            ).copy(key = key)
        }.asStable()
    }
    return ModernCatalogRowBuildCacheEntry(
        source = row,
        useLandscapePosters = input.useLandscapePosters,
        showCatalogTypeSuffix = input.showCatalogTypeSuffix,
        showFullReleaseDate = input.showFullReleaseDate,
        showImdbRatings = input.showImdbRatings,
        localeTag = input.localeTag,
        mappedRow = HeroCarouselRow(
            key = rowKey,
            title = catalogRowTitle(row, input.showCatalogTypeSuffix, strTypeMovie, strTypeSeries),
            globalRowIndex = index,
            catalogId = row.catalogId,
            addonId = row.addonId,
            apiType = row.apiType,
            supportsSkip = row.supportsSkip,
            hasMore = row.hasMore,
            isLoading = row.isLoading,
            items = items
        )
    )
}

private fun resolveVisibleHomeRows(input: ModernHomePresentationInput): List<HomeRow> {
    if (input.homeRows.isNotEmpty()) {
        val latestCatalogByKey = input.catalogRows.associateBy(::catalogRowKey)
        return input.homeRows.mapNotNull { homeRow ->
            when (homeRow) {
                is HomeRow.Catalog -> {
                    val latest = latestCatalogByKey[catalogRowKey(homeRow.row)] ?: homeRow.row
                    latest.takeIf { it.items.isNotEmpty() }?.let(HomeRow::Catalog)
                }
                is HomeRow.CollectionRow -> {
                    homeRow.collection.takeIf(Collection::hasVisibleFolders)?.let(HomeRow::CollectionRow)
                }
                is HomeRow.PlaceholderCatalog -> {
                    // Keep placeholder rows as-is — they'll be rendered as shimmer skeletons
                    homeRow
                }
            }
        }
    }

    return input.catalogRows
        .filter { it.items.isNotEmpty() }
        .map(HomeRow::Catalog)
}

private fun collectionRowKey(collection: Collection): String {
    return "collection_${collection.id}"
}

private fun Collection.hasVisibleFolders(): Boolean {
    return folders.isNotEmpty()
}

internal fun buildCarouselRowLookups(
    carouselRows: List<HeroCarouselRow>,
    previous: CarouselRowLookups? = null
): CarouselRowLookups {
    val rowIndexByKey = LinkedHashMap<String, Int>(carouselRows.size)
    val rowByKey = LinkedHashMap<String, HeroCarouselRow>(carouselRows.size)
    val rowKeyByGlobalRowIndex = LinkedHashMap<Int, String>(carouselRows.size)
    val firstHeroPreviewByRow = LinkedHashMap<String, HeroPreview>(carouselRows.size)
    val fallbackBackdropByRow = LinkedHashMap<String, String>(carouselRows.size)
    val activeRowKeys = LinkedHashSet<String>(carouselRows.size)
    val activeItemKeysByRow = LinkedHashMap<String, Set<String>>(carouselRows.size)
    val itemIdentitiesByRow = LinkedHashMap<String, StableList<String>>(carouselRows.size)
    val activeCatalogItemIds = LinkedHashSet<String>()

    carouselRows.forEachIndexed { index, row ->
        rowIndexByKey[row.key] = index
        rowByKey[row.key] = row
        if (row.globalRowIndex >= 0) {
            rowKeyByGlobalRowIndex[row.globalRowIndex] = row.key
        }
        row.items.list.firstOrNull()?.heroPreview?.let { firstHeroPreviewByRow[row.key] = it }
        row.items.list.firstNotNullOfOrNull { item ->
            item.heroPreview.backdrop?.takeIf { it.isNotBlank() }
        }?.let { fallbackBackdropByRow[row.key] = it }
        activeRowKeys += row.key

        // The presentation builds immutable item lists. A moved row can keep
        // its item identities, but its position and global membership are fresh.
        if (previous != null && previous.rowByKey[row.key]?.items === row.items) {
            activeItemKeysByRow[row.key] = previous.activeItemKeysByRow.getValue(row.key)
            itemIdentitiesByRow[row.key] = previous.itemIdentitiesByRow.getValue(row.key)
            row.items.list.forEach { item ->
                (item.payload as? ModernPayload.Catalog)?.let { activeCatalogItemIds += it.itemId }
            }
            return@forEachIndexed
        }

        val itemKeys = LinkedHashSet<String>(row.items.list.size)
        val itemIdentities = ArrayList<String>(row.items.list.size)
        row.items.list.forEach { item ->
            itemKeys.add(item.key)
            when (val payload = item.payload) {
                is ModernPayload.Catalog -> {
                    itemIdentities += "${payload.itemType}:${payload.itemId}"
                    activeCatalogItemIds += payload.itemId
                }
                is ModernPayload.CollectionFolder -> {
                    itemIdentities += "folder:${payload.folderId}"
                }
                is ModernPayload.ContinueWatching -> {
                    // The card's key, one per title: a hash of the item changes with its progress,
                    // so a card that was just watched would not be found again when it moves.
                    itemIdentities += "cw:${item.key}"
                }
            }
        }
        activeItemKeysByRow[row.key] = itemKeys
        itemIdentitiesByRow[row.key] = itemIdentities.asStable()
    }

    return CarouselRowLookups(
        rowIndexByKey = rowIndexByKey.asStable(),
        rowByKey = rowByKey.asStable(),
        rowKeyByGlobalRowIndex = rowKeyByGlobalRowIndex.asStable(),
        firstHeroPreviewByRow = firstHeroPreviewByRow.asStable(),
        fallbackBackdropByRow = fallbackBackdropByRow.asStable(),
        activeRowKeys = activeRowKeys.asStable(),
        activeItemKeysByRow = activeItemKeysByRow.asStable(),
        itemIdentitiesByRow = itemIdentitiesByRow.asStable(),
        activeCatalogItemIds = activeCatalogItemIds.asStable()
    )
}
