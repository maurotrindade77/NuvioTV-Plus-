package com.nuvio.tv.ui.screens.player

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class VodCacheIndexContractTest {
    @Suppress("DEPRECATION")
    @Test fun initializationFailureRemainsObservableAndReleaseUnlocksTheDirectory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // The cache root cannot be created below an ordinary file.
        val fixture = File.createTempFile("vod-index-fixture", ".tmp", context.cacheDir)
        val root = File(fixture, "index")
        try {
            val cache = SimpleCache(root, NoOpCacheEvictor())
            try {
                assertEquals(0L, cache.cacheSpace)
                try {
                    cache.checkInitialization()
                    fail("Expected a retained index initialization failure")
                } catch (_: Cache.CacheException) {
                    assertTrue(SimpleCache.isCacheFolderLocked(root))
                }
            } finally {
                cache.release()
            }
            assertFalse(SimpleCache.isCacheFolderLocked(root))
        } finally {
            fixture.delete()
        }
    }
}
