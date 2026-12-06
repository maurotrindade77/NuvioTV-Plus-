package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.nuvio.tv.core.profile.ProfileManager
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StreamLinkCacheDataStoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `reuse respects its setting and rejection only removes the matching old profile link`() = runTest {
        val profile = MutableStateFlow(1)
        val manager = mockk<ProfileManager> { every { activeProfileId } returns profile }
        val stores = (1..2).associateWith { id ->
            PreferenceDataStoreFactory.create(scope = backgroundScope) { File(temp.root, "$id.preferences_pb") }
        }
        val factory = mockk<ProfileDataStoreFactory> {
            every { get(any(), "stream_link_cache") } answers { stores.getValue(firstArg()) }
        }
        val cache = StreamLinkCacheDataStore(factory, manager)
        val url = "https://fixtures.invalid/video"
        suspend fun read(id: Int, enabled: Boolean) =
            cache.getReusable("episode", 86_400_000, enabled, id)
        cache.save("episode", "https://fixture:local@fixtures.invalid/video", "Episode", null,
            addonSourceKey = "installed-addon", profileId = 1)
        cache.save("episode", url, "Episode", null, addonSourceKey = "different-addon", profileId = 2)
        assertNull(read(1, enabled = false))
        val rejected = checkNotNull(read(1, enabled = true))
        assertEquals("installed-addon", rejected.addonSourceKey)
        profile.value = 2
        cache.removeRejected(1, "episode", url, rejected.cachedAtMs - 1)
        assertEquals(rejected, read(1, enabled = true))
        cache.removeRejected(1, "episode", url, rejected.cachedAtMs)
        assertNull(read(1, enabled = true))
        assertEquals("different-addon", read(2, enabled = true)?.addonSourceKey)
    }
}
