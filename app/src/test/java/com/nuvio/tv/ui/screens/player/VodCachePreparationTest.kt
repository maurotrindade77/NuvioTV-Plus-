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
}
