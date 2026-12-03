package com.nuvio.tv.core.diagnostics

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SentryPreferenceObserverTest {
    @Test fun waitsForPreferenceAndRetriesReadWithoutStartingProvisionally() = runTest {
        val release = CompletableDeferred<Unit>()
        var reads = 0
        val applied = mutableListOf<Boolean>()
        val preference = flow {
            reads++
            if (reads == 1) throw IOException()
            release.await()
            for (value in listOf(false, false, true, false)) emit(value)
        }
        val observer = SentryPreferenceObserver(backgroundScope)
        observer.start(false, preference) { applied.add(it) }
        runCurrent()
        assertEquals(0, reads)
        repeat(2) { observer.start(true, preference) { applied.add(it) } }
        runCurrent()
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(2, reads)
        assertEquals(emptyList<Boolean>(), applied)
        release.complete(Unit)
        runCurrent()
        assertEquals(listOf(false, true, false), applied)
    }
}
