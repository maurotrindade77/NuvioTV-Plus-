package com.nuvio.tv.ui.screens.player

import androidx.media3.common.MimeTypes
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class VodCachePreparationTest {
    @Test fun disabledAndAdaptiveSourcesDoNotTouchStorage() = runTest {
        val context = io.mockk.mockk<android.content.Context>()
        val factory = PlayerMediaSourceFactory(context)
        factory.vodCacheEnabled = false
        factory.prepareVodCache("https://fixture.invalid/v.mp4", null, emptyMap(), "video/mp4", null)
        factory.vodCacheEnabled = true
        for (mime in listOf(MimeTypes.APPLICATION_M3U8, MimeTypes.APPLICATION_MPD, MimeTypes.APPLICATION_SS)) {
            factory.prepareVodCache("https://fixture.invalid/media", null, emptyMap(), mime, null)
        }
        io.mockk.confirmVerified(context)
    }

    @Test fun twoWaitersShareOneOpenAndOneCanLeave() = runTest {
        val owner = VodCachePreparation<Int>(backgroundScope)
        var opens = 0
        val first = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { owner.await { ++opens } }
        val second = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { owner.await { ++opens } }
        first.cancel()
        assertEquals(1, second.await())
        assertEquals(1, opens)
    }
    @Test fun failedIndexGetsAtMostOneRebuildAndLockedDirectoryIsPreserved() {
        var opens = 0
        assertEquals(null, openVodCacheWithRecovery<String>({ opens++; null }, { false }))
        assertEquals(1, opens)
        opens = 0
        assertEquals(null, openVodCacheWithRecovery<String>({ opens++; null }, { true }))
        assertEquals(2, opens)
        opens = 0
        assertEquals("rebuilt", openVodCacheWithRecovery({ if (++opens == 2) "rebuilt" else null }, { true }))
    }
}
