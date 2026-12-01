package com.nuvio.tv.ui.screens.home

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ModernHomePosterPrefetchTest {

    @Test
    fun rapidChangesOnlyPrefetchTheFinalTargetAfterItSettles() = runTest {
        val targets = MutableStateFlow<String?>("old")
        val prefetched = mutableListOf<String>()
        backgroundScope.launch { targets.collectSettledPosterPrefetch(150) { prefetched.add(it) } }
        runCurrent()

        advanceTimeBy(100)
        targets.value = null
        runCurrent()
        advanceTimeBy(200)
        assertEquals(emptyList<String>(), prefetched)

        targets.value = "new"
        runCurrent()
        advanceTimeBy(149)
        assertEquals(emptyList<String>(), prefetched)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("new"), prefetched)
    }

    @Test
    fun startingToScrollCancelsAnImageAlreadyBeingPrefetched() = runTest {
        val targets = MutableStateFlow<String?>("poster")
        val started = mutableListOf<String>()
        val cancelled = mutableListOf<String>()
        backgroundScope.launch {
            targets.collectSettledPosterPrefetch(150) { target ->
                started.add(target)
                try {
                    awaitCancellation()
                } finally {
                    cancelled.add(target)
                }
            }
        }
        runCurrent()
        advanceTimeBy(150)
        runCurrent()
        assertEquals(listOf("poster"), started)

        targets.value = null
        runCurrent()
        assertEquals(listOf("poster"), cancelled)
    }
}
