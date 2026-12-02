package com.nuvio.tv.ui.screens.collection

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.enabledAddons
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

internal suspend fun Flow<List<Addon>>.awaitCollectionAddons(
    addonId: String,
    timeoutMs: Long = 8_000L,
): List<Addon>? = withTimeoutOrNull(timeoutMs) {
    map { it.enabledAddons() }.firstOrNull { addons ->
        addons.any { addon ->
            addon.id == addonId &&
                (addon.version.isNotBlank() || addon.catalogs.isNotEmpty() || addon.resources.isNotEmpty())
        }
    }
}

internal fun FolderTab.failInitialLoad(message: String): FolderTab =
    copy(catalogRow = null, isLoading = false, error = message)

internal fun FolderDetailUiState.hasPendingOrVisibleSources(): Boolean =
    tabs.any { !it.isAllTab && (it.isLoading || it.catalogRow?.items?.isNotEmpty() == true) }

internal suspend fun loadCollectionCatalog(
    load: suspend () -> NetworkResult<CatalogRow>,
): NetworkResult<CatalogRow> {
    val result = load()
    if (result !is NetworkResult.Error || result.code != NetworkResult.DNS_BUSY_CODE) return result
    delay(750L)
    return load()
}
