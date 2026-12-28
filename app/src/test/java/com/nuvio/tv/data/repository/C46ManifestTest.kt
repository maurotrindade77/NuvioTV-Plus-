package com.nuvio.tv.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.sync.AddonSyncService
import com.nuvio.tv.data.local.AddonPreferences
import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.data.remote.dto.AddonManifestDto
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class C46ManifestTest {
    private val urls = List(6) { "https://example.invalid/m$it" }
    private val state = MutableStateFlow(AddonPreferences.Installations(1, urls, emptyMap(), emptyMap()))
    private val calls = mutableListOf<String>()
    private var active = 0
    private var peak = 0
    private var failures = 0

    private fun TestScope.repository(): AddonRepositoryImpl {
        val api = mockk<AddonApi>()
        val context = mockk<Context>(relaxed = true)
        val disk = mockk<SharedPreferences>(relaxed = true)
        every { context.getSharedPreferences(any(), any()) } returns disk
        every { disk.getString(any(), null) } returns null
        coEvery { api.getManifest(any()) } coAnswers {
            val key = firstArg<String>().replace("/manifest.json", "")
            calls += key
            val attempt = calls.size
            peak = maxOf(peak, ++active)
            try {
                delay(140L + 65 * urls.indexOf(key).coerceAtLeast(0))
                if (key == urls.first() && failures > 0) {
                    failures--
                    Response.error(502, "offline".toResponseBody())
                } else Response.success(AddonManifestDto(id = "m$attempt", name = "Lab", version = "1"))
            } finally { active-- }
        }
        return AddonRepositoryImpl(api, mockk(), mockk<AddonSyncService>(), mockk<AuthManager>(), context,
            StandardTestDispatcher(testScheduler), { 86_400_000L + testScheduler.currentTime }, state, activeOwner = { state.value.owner })
    }

    @Test fun staggeredResultsAndChangesToOrderKeepOneCallPerInstall() = runTest {
        val repo = repository()
        advanceTimeBy(150)
        assertEquals(1, repo.getInstalledAddons().first().size)
        state.value = state.value.copy(names = mapOf(urls[1] to "TV"), urls = urls.reversed())
        advanceUntilIdle()
        assertEquals(3, peak)
        assertEquals(urls.sorted(), calls.sorted())
        assertEquals(urls.reversed(), repo.getInstalledAddons().first().map { it.baseUrl })
        assertEquals("TV", repo.getInstalledAddons().first()[4].displayName)
    }

    @Test fun oneReaderLeavingDoesNotCancelTheSharedValidation() = runTest {
        state.value = state.value.copy(urls = emptyList())
        val repo = repository()
        val reads = List(4) { async { repo.fetchAddon(urls[0]) } }
        runCurrent()
        reads.first().cancel()
        reads.drop(1).awaitAll()
        state.value = state.value.copy(urls = urls.take(1))
        advanceUntilIdle()
        assertEquals(listOf(urls[0]), calls)
        assertEquals("m1", repo.getInstalledAddons().first().single().id)
    }

    @Test fun reactivatingAndReplacingProfileDiscardsTheFirstGeneration() = runTest {
        state.value = state.value.copy(urls = urls.take(1), enabled = mapOf(urls.first() to false))
        val repo = repository()
        runCurrent()
        assertTrue(calls.isEmpty())
        state.value = state.value.copy(enabled = emptyMap())
        advanceTimeBy(60)
        state.value = state.value.copy(owner = 2)
        advanceUntilIdle()
        assertEquals(2, calls.size)
        assertEquals("m2", repo.getInstalledAddons().first().single().id)
    }

    @Test fun onlyFailedInstallIsRetriedOnce() = runTest {
        failures = 1
        val repo = repository()
        advanceUntilIdle()
        assertEquals(urls + urls.first(), calls)
        assertEquals(6, repo.getInstalledAddons().first().count { it.version == "1" })
    }

    @Test fun permanentGatewayErrorLeavesARemovablePlaceholder() = runTest {
        failures = 10
        val repo = repository()
        advanceUntilIdle()
        assertEquals(7, calls.size)
        assertTrue(repo.getInstalledAddons().first().first().resources.isEmpty())
        assertEquals("", repo.getInstalledAddons().first().first().version)
    }

    @Test fun signedQueriesKeepTheirCaseOrderAndFinalSlash() = runTest {
        val keys = listOf("?p=X&v=1/", "?p=x&v=1/", "?v=1/&p=x", "?p=x&v=1").map { urls[0] + it }
        state.value = state.value.copy(urls = keys)
        val repo = repository()
        advanceUntilIdle()
        assertEquals(keys, calls)
        assertEquals(keys, repo.getInstalledAddons().first().map { it.baseUrl })
    }

    @Test fun sixHourBoundaryAndFailedRefreshDoNotRearmOtherManifests() = runTest {
        state.value = state.value.copy(urls = urls.take(1))
        val repo = repository()
        advanceUntilIdle()
        val original = repo.getInstalledAddons().first().single().id
        advanceTimeBy(21_600_000)
        state.value = state.value.copy(names = mapOf(urls.first() to "A"))
        runCurrent()
        assertEquals(1, calls.size)
        advanceTimeBy(1)
        failures = 1
        state.value = state.value.copy(names = mapOf(urls.first() to "B"))
        advanceUntilIdle()
        assertEquals(2, calls.size)
        state.value = state.value.copy(names = emptyMap())
        advanceUntilIdle()
        assertEquals(2, calls.size)
        assertEquals(original, repo.getInstalledAddons().first().single().id)
    }

    @Test fun queuedRemovalAndSameUrlReinstallCannotPublishTheOldResponse() = runTest {
        val repo = repository()
        advanceTimeBy(30L)
        state.value = state.value.copy(urls = urls.drop(1).take(2))
        runCurrent()
        state.value = state.value.copy(urls = urls.take(3))
        advanceUntilIdle()
        assertEquals(2, calls.count { it == urls.first() })
        assertFalse(calls.any { it in urls.drop(3) })
        assertEquals("m4", repo.getInstalledAddons().first().first().id)
    }
}
