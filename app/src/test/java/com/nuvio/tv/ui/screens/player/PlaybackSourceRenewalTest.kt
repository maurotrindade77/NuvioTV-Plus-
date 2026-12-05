package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.repository.sourceRetryAfterMs
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.repository.AddonSourceRenewal
import com.nuvio.tv.domain.repository.RejectedAddonSource
import com.nuvio.tv.domain.repository.StreamRepository
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSourceRenewalTest {
    @Test fun `a new URL or a seek does not refill the budget and Retry-After gates manual requests`() {
        val budget = SourceRenewalBudget()
        assertTrue(budget.reserve(manual = false, now = 1L))
        assertFalse(budget.reserve(manual = false, now = 9_001L))
        val beforeSeek = budget.progressMark(0)
        budget.seek()
        budget.observeStableProgress(beforeSeek, 70_000)
        assertFalse(budget.reserve(manual = false, now = 10_000L))
        budget.defer(10_000L, 8_000L)
        assertFalse(budget.reserve(manual = true, now = 17_999L))
        assertTrue(budget.reserve(manual = true, now = 18_000L))
        budget.observeStableProgress(budget.progressMark(12_000), 16_000)
        assertTrue(budget.reserve(manual = false, now = 23_000L))
    }

    @Test fun `absent ambiguous and unchanged URLs never produce a replacement`() = runTest {
        val link = "https://fixture.example/session"
        val first = Stream("Channel", null, null, link, null, null, null, null, null, "Addon", null,
            addonSourceKey = "installed")
        val second = first.copy(url = "$link/another")
        val request = RejectedAddonSource(1, "tv", "fixture", null, null, first.addonName, first.addonSourceKey, link)
        val identity = CachedSourceIdentity(first.addonName, first.name, null, null, null, addonKey = "installed")
        val repository = mockk<StreamRepository>()
        for (candidates in listOf(emptyList(), listOf(first), listOf(second, second.copy(url = "$link/unsure")),
                listOf(second.copy(addonSourceKey = "different")))) {
            coEvery { repository.renewRejectedSource(request) } returns AddonSourceRenewal(candidates)
            assertNull(renewEquivalentPlaybackSource(repository, request, identity) { error("Ambiguous source was selected") }.replacement)
        }
        coEvery { repository.renewRejectedSource(request) } returns AddonSourceRenewal(listOf(second))
        assertNull(renewEquivalentPlaybackSource(repository, request, identity) { first }.replacement)
    }

    @Test fun `numeric and dated Retry-After values are interpreted without premature retries`() {
        assertEquals(15_000L, sourceRetryAfterMs("15", nowMs = 0))
        assertEquals(15_000L, sourceRetryAfterMs("Thu, 1 Jan 1970 00:00:15 GMT", nowMs = 0))
        assertEquals(0L, sourceRetryAfterMs("Thu, 1 Jan 1970 00:00:15 GMT", nowMs = 16_000))
        assertNull(sourceRetryAfterMs("-2", nowMs = 0))
    }
}
