package com.nuvio.tv.ui.screens.player

import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class VodCachePreparationTest {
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
