package com.nuvio.tv.core.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WatchRefreshSchedulerTest {
    @Test fun navigationAndResumeCoalesceAndStayRateLimited() = runTest {
        val fired = mutableListOf<Long>()
        val scheduler = WatchRefreshScheduler(this, { testScheduler.currentTime }, { "user_p1" }) {
            fired += testScheduler.currentTime
        }
        repeat(12) { scheduler.request() }
        advanceTimeBy(250)
        assertEquals(emptyList<Long>(), fired)
        runCurrent()
        assertEquals(listOf(250L), fired)
        advanceTimeBy(9_999)
        scheduler.request()
        advanceTimeBy(1)
        scheduler.request()
        advanceTimeBy(251)
        assertEquals(listOf(250L, 10_500L), fired)
    }

    @Test fun profileSwitchSignOutAndStartupInvalidateDelayedWork() = runTest {
        var key: String? = "a_p1"
        val fired = mutableListOf<String?>()
        val scheduler = WatchRefreshScheduler(this, { testScheduler.currentTime }, { key }) { fired += key }
        scheduler.request()
        advanceTimeBy(120)
        key = "a_p2"
        advanceTimeBy(300)
        scheduler.startupCompleted("a_p2")
        scheduler.request()
        advanceTimeBy(400)
        key = "b_p2"
        scheduler.request()
        advanceTimeBy(300)
        key = null
        scheduler.request()
        advanceTimeBy(300)
        assertEquals(listOf("b_p2"), fired)
        key = "c_p3"
        scheduler.request()
        scheduler.cancel()
        advanceTimeBy(300)
        assertEquals(1, fired.size)
    }

    @Test fun quickReturnFromPlayerGetsOneUpdateWhenTheCooldownEnds() = runTest {
        val fired = mutableListOf<Long>()
        val scheduler = WatchRefreshScheduler(this, { testScheduler.currentTime }, { "a" }) {
            fired += testScheduler.currentTime
        }
        scheduler.request()
        advanceTimeBy(3_000)
        repeat(6) { scheduler.request(afterNavigation = true) }
        advanceTimeBy(7_250)
        assertEquals(listOf(250L), fired)
        runCurrent()
        assertEquals(listOf(250L, 10_250L), fired)
    }

    @Test fun neverOverlapEvenWhenTheServerIsSlow() = runTest {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val scheduler = WatchRefreshScheduler(this, { testScheduler.currentTime }, { "a" }) {
            calls++
            gate.await()
        }
        scheduler.request()
        advanceTimeBy(61_000)
        repeat(10) { scheduler.request() }
        advanceTimeBy(1_000)
        assertEquals(1, calls)
        gate.complete(Unit)
    }
}
