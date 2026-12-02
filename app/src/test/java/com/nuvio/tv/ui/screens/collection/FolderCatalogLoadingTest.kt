package com.nuvio.tv.ui.screens.collection

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.core.network.CloudflareDns
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.network.safeApiCall
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FolderCatalogLoadingTest {
    @Test
    fun waitsForTheFolderAddonInsteadOfUsingTheFirstStartupSnapshot() = runTest {
        val target = addon("target")
        val other = addon("other")
        val installed = MutableStateFlow(emptyList<Addon>())
        val resolved = async { installed.awaitCollectionAddons("target") }
        runCurrent()
        assertFalse(resolved.isCompleted)

        installed.value = listOf(other, target.copy(version = "", catalogs = emptyList()))
        runCurrent()
        assertFalse(resolved.isCompleted)

        installed.value = listOf(other, target.copy(enabled = false))
        runCurrent()
        assertFalse(resolved.isCompleted)

        installed.value = listOf(other, target)
        runCurrent()
        assertEquals(listOf(other, target), resolved.await())
    }

    @Test
    fun anUnavailableManifestEndsTheWaitAtTheDeadline() = runTest {
        val installed = MutableStateFlow(listOf(addon("other")))
        val resolved = async { installed.awaitCollectionAddons("target", timeoutMs = 150L) }
        advanceTimeBy(149L)
        assertFalse(resolved.isCompleted)
        advanceTimeBy(1L)
        runCurrent()
        assertNull(resolved.await())
    }

    @Test
    fun aFailedInitialLoadDiscardsItsPlaceholderRowAndShowsTheFailure() {
        val loading = FolderTab(label = "Movies", catalogRow = row(isLoading = true))
        val failed = loading.failInitialLoad("Catalog unavailable")

        assertTrue(FolderDetailUiState(tabs = listOf(loading)).hasPendingOrVisibleSources())
        assertNull(failed.catalogRow)
        assertFalse(failed.isLoading)
        assertEquals("Catalog unavailable", failed.error)
        assertFalse(FolderDetailUiState(tabs = listOf(FolderTab("All", isAllTab = true), failed)).hasPendingOrVisibleSources())
    }

    @Test
    fun aFailedSourceLeavesOtherLoadedTitlesAvailable() {
        val failed = FolderTab("Offline").failInitialLoad("Catalog unavailable")
        val loaded = FolderTab("Movies", catalogRow = row(), isLoading = false)
        assertTrue(FolderDetailUiState(tabs = listOf(failed, loaded)).hasPendingOrVisibleSources())

        val empty = loaded.copy(catalogRow = row().copy(items = emptyList()))
        assertFalse(FolderDetailUiState(tabs = listOf(empty)).hasPendingOrVisibleSources())
    }

    @Test
    fun aCloudflareAdmissionFailureRetriesOnceThroughTheSameCatalogLoader() = runTest {
        val context = mockk<Context>()
        every { context.getString(R.string.dns_resolution_error) } returns "DNS unavailable"
        val success = NetworkResult.Success(row())
        var attempts = 0
        val result = async {
            loadCollectionCatalog {
                if (++attempts == 1) {
                    safeApiCall<CatalogRow>(context) { throw IOException(CloudflareDns.Busy()) }
                } else {
                    success
                }
            }
        }
        advanceTimeBy(749L)
        assertEquals(1, attempts)
        assertFalse(result.isCompleted)
        advanceTimeBy(1L)
        runCurrent()
        assertEquals(success, result.await())
        assertEquals(2, attempts)
    }

    @Test
    fun aRepeatedAdmissionFailureStopsAfterTwoAttempts() = runTest {
        val busy = NetworkResult.Error("DNS unavailable", NetworkResult.DNS_BUSY_CODE)
        var attempts = 0
        val result = loadCollectionCatalog { attempts++; busy }
        assertEquals(busy, result)
        assertEquals(2, attempts)
    }

    @Test
    fun anHttpErrorIsReturnedWithoutRetrying() = runTest {
        val notFound = NetworkResult.Error("Not Found", 404)
        var attempts = 0
        val result = loadCollectionCatalog { attempts++; notFound }
        assertEquals(notFound, result)
        assertEquals(1, attempts)
    }

    private fun addon(id: String) = Addon(
        id = id,
        name = id,
        version = "1",
        description = null,
        logo = null,
        baseUrl = "https://$id.example",
        catalogs = listOf(CatalogDescriptor(type = ContentType.MOVIE, id = "movies", name = "Movies")),
        types = listOf(ContentType.MOVIE),
        resources = emptyList()
    )

    private fun row(isLoading: Boolean = false) = CatalogRow(
        addonId = "target",
        addonName = "Target",
        addonBaseUrl = "https://target.example",
        catalogId = "movies",
        catalogName = "Movies",
        type = ContentType.MOVIE,
        items = listOf(
            MetaPreview(
                id = if (isLoading) "__placeholder_movies_0" else "movie-1",
                type = ContentType.MOVIE,
                name = "Title",
                poster = null,
                posterShape = PosterShape.POSTER,
                background = null,
                logo = null,
                description = null,
                releaseInfo = null,
                imdbRating = null,
                genres = emptyList()
            )
        ),
        isLoading = isLoading,
        hasMore = false
    )
}
