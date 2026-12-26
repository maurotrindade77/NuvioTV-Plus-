package com.nuvio.tv.data.local

import android.content.Context
import com.nuvio.tv.core.profile.ProfileManager
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProfileCacheTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun lateSnapshotRemainsWithItsOwnerAndDoesNotThrottleAnotherProfile() = runTest {
        val context = mockk<Context> { every { filesDir } returns files.root }
        val profile = MutableStateFlow(1)
        val manager = mockk<ProfileManager> { every { activeProfileId } returns profile }
        val cache = ContinueWatchingEnrichmentCache(context, manager)
        val item = CachedInProgressItem("one", "movie", "One", null, null, null, "one",
            null, null, null, 123L, 456L, 789L, null)
        profile.value = 2
        cache.saveInProgressSnapshot(listOf(item), profileId = 1)
        assertTrue(cache.getInProgressSnapshot().isEmpty())
        cache.saveInProgressSnapshot(listOf(item))
        assertEquals(listOf(item), cache.getInProgressSnapshot())
        cache.saveInProgressSnapshot(emptyList(), force = true, profileId = 1)
        assertTrue(cache.getInProgressSnapshot(1).isEmpty())
        assertEquals(listOf(item), cache.getInProgressSnapshot(2))
    }
}
