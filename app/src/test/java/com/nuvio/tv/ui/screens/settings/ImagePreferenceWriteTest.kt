package com.nuvio.tv.ui.screens.settings

import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ImagePreferenceWriteTest {
    @Test fun failedCommitCanBeRetriedAndDuplicateClicksHaveOnlyOneEffect() = runTest {
        var enabled = false
        var attempts = 0
        var effects = 0
        val mutex = Mutex()
        val io = StandardTestDispatcher(testScheduler)
        val jobs = List(3) {
            launch {
                mutex.persistImageChoice({ !enabled }, { ++attempts > 1 }, { effects++; enabled = true }, io)
            }
        }
        jobs.forEach { it.join() }
        assertEquals(2, attempts)
        assertEquals(1, effects)
    }
}
