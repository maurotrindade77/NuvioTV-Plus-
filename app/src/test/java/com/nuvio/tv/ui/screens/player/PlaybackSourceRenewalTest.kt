package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import com.nuvio.tv.core.network.sourceRetryAfterMs
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpPolicy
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

    @Test fun `incident cadence remains bounded after repeated failures and rejects URL cycles`() {
        val failure = PlaybackRecoveryFailure("fixture", RejectedMediaResource.SEGMENT, 404,
            renew = true, renewBeforeReopening = false, canReopen = true)
        var now = 0L
        val incident = PlaybackRecoveryIncident(PlaybackHttpPolicy(PlaybackHttpMode.ALLOW),
            RenewalResume(42_000L, false), "https://fixture.invalid/a", failure)
        for ((index, expected) in listOf(2_000L, 5_000L, 15_000L, 30_000L, 60_000L, 60_000L).withIndex()) {
            assertEquals(expected, incident.delayMs(now))
            now += expected
            assertEquals(index + 1, incident.nextAttempt())
        }
        assertTrue(incident.reserveLookup(now))
        assertFalse(incident.reserveLookup(now + 59_999))
        assertTrue(incident.reserveLookup(now + 60_000))
        assertTrue(incident.useReplacement("https://fixture.invalid/b"))
        assertFalse(incident.useReplacement("https://fixture.invalid/a"))
        assertTrue(incident.useReplacement("https://fixture.invalid/c"))
        assertFalse(incident.useReplacement("https://fixture.invalid/b"))
        incident.deferForServer(now, 180_000L)
        assertEquals(180_000L, incident.delayMs(now))
        assertEquals(100_000L, incident.delayMs(now + 80_000L))
    }

    @Test fun `a rejected initialization load is distinct from a segment or playlist`() {
        val failures = PlaybackLoadFailures()
        val source = "https://fixture.example/manifest"
        for ((type, resource) in listOf(
            C.DATA_TYPE_MEDIA_INITIALIZATION to RejectedMediaResource.INITIALIZATION,
            C.DATA_TYPE_MEDIA to RejectedMediaResource.SEGMENT,
            C.DATA_TYPE_MANIFEST to RejectedMediaResource.MANIFEST,
        )) {
            val rejected = InvalidResponseCodeException(
                404, "Not found", null, emptyMap(), DataSpec(mockk<android.net.Uri>()), byteArrayOf(),
            )
            failures.record(rejected, type)
            assertEquals(resource, failures.classify(rejected, source, adaptive = true))
        }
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
        assertNull(renewEquivalentPlaybackSource(repository, request, identity) {
            first.copy(url = "$link#fragment")
        }.replacement)
        coEvery { repository.renewRejectedSource(request) } returns AddonSourceRenewal(listOf(second), networkResponse = false)
        assertNull(renewEquivalentPlaybackSource(repository, request, identity) { error("A cached/304 response was reused") }.replacement)
    }

    @Test fun `numeric and dated Retry-After values are interpreted without premature retries`() {
        assertEquals(15_000L, sourceRetryAfterMs("15", nowMs = 0))
        assertEquals(15_000L, sourceRetryAfterMs("Thu, 1 Jan 1970 00:00:15 GMT", nowMs = 0))
        assertEquals(0L, sourceRetryAfterMs("Thu, 1 Jan 1970 00:00:15 GMT", nowMs = 16_000))
        assertNull(sourceRetryAfterMs("-2", nowMs = 0))
    }
}
