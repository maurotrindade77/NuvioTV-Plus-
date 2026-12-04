package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.core.image.ImagePerformanceSettings
import com.nuvio.tv.data.local.ImagePerformancePreferences
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ImagePreferenceWriteTest {
    @Test fun closingSessionDuringRgb565CommitLeavesAnExplicitPendingRestart() = runTest {
        val session = Job()
        val writing = CountDownLatch(1)
        val finishWrite = CountDownLatch(1)
        val fixture = Fixture()
        every { fixture.preferences.setRgb565Enabled(true) } answers {
            writing.countDown()
            check(finishWrite.await(5, TimeUnit.SECONDS))
            fixture.savedRgb565 = true
            true
        }
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { io ->
            val settings = fixture.settings(backgroundScope, io)
            val save = settings.setRgb565Enabled(true) { session.isActive }
            runCurrent()
            try {
                assertTrue(writing.await(5, TimeUnit.SECONDS))
                session.cancel()
                assertFalse(settings.state.value.savedRgb565Enabled)
            } finally {
                finishWrite.countDown()
            }
            save.join()

            // Reopened settings observe the same process state as a newly created ViewModel.
            val reopened = settings.state.first()
            assertTrue(reopened.savedRgb565Enabled)
            assertFalse(reopened.appliedRgb565Enabled)
            assertTrue(reopened.rgb565RestartPending)
            assertEquals(0, fixture.restarts)
            assertEquals(0, fixture.clears)

            val nextProcess = fixture.settings(backgroundScope, io).state.value
            assertTrue(nextProcess.appliedRgb565Enabled)
            assertFalse(nextProcess.rgb565RestartPending)
        }
    }

    @Test fun closingSessionDuringHardwareCommitStillInvalidatesTheCacheOnce() = runTest {
        val writing = CountDownLatch(1)
        val finishWrite = CountDownLatch(1)
        val fixture = Fixture()
        every { fixture.preferences.setHardwareBitmapsEnabled(true) } answers {
            writing.countDown()
            check(finishWrite.await(5, TimeUnit.SECONDS))
            fixture.savedHardware = true
            true
        }
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { io ->
            val settings = fixture.settings(backgroundScope, io)
            // The caller owns its await, while the process owns the accepted write.
            val session = Job()
            val save = settings.setHardwareBitmapsEnabled(true)
            val observer = CoroutineScope(StandardTestDispatcher(testScheduler) + session)
            val awaiting = observer.launch { save.join() }
            runCurrent()
            try {
                assertTrue(writing.await(5, TimeUnit.SECONDS))
                session.cancel()
                assertFalse(settings.state.value.hardwareBitmapsEnabled)
            } finally {
                finishWrite.countDown()
            }
            save.join()
            assertTrue(awaiting.isCancelled)
            assertTrue(settings.state.first().hardwareBitmapsEnabled)
            settings.setHardwareBitmapsEnabled(true).join()
            assertEquals(1, fixture.clears)
            assertEquals(0, fixture.restarts)
        }
    }

    @Test fun failedWritesCanBeRetriedAndFastChangesAreAppliedInOrder() = runTest {
        val fixture = Fixture()
        val attempts = mutableListOf<Boolean>()
        every { fixture.preferences.setHardwareBitmapsEnabled(any()) } answers {
            val enabled = firstArg<Boolean>()
            attempts += enabled
            if (attempts.size == 1) {
                false
            } else {
                fixture.savedHardware = enabled
                true
            }
        }
        val settings = fixture.settings(backgroundScope, StandardTestDispatcher(testScheduler))
        listOf(true, true, true, false, true).map { settings.setHardwareBitmapsEnabled(it) }
            .forEach { it.join() }
        assertEquals(listOf(true, true, false, true), attempts)
        assertTrue(settings.state.value.hardwareBitmapsEnabled)
        assertEquals(3, fixture.clears)
        assertEquals(0, fixture.restarts)
    }

    @Test fun activeRgb565ChangesRequestOneRestartAndRevertingMatchesTheCurrentLoader() = runTest {
        val fixture = Fixture()
        val attempts = mutableListOf<Boolean>()
        every { fixture.preferences.setRgb565Enabled(any()) } answers {
            val enabled = firstArg<Boolean>()
            attempts += enabled
            fixture.savedRgb565 = enabled
            true
        }
        val settings = fixture.settings(backgroundScope, StandardTestDispatcher(testScheduler))
        listOf(true, true, false).map { settings.setRgb565Enabled(it) { true } }.forEach { it.join() }
        assertEquals(listOf(true, false), attempts)
        assertEquals(1, fixture.restarts)
        assertEquals(0, fixture.clears)
        assertFalse(settings.state.value.rgb565RestartPending)
    }

    private class Fixture {
        var savedRgb565 = false
        var savedHardware = false
        var restarts = 0
        var clears = 0
        val preferences = mockk<ImagePerformancePreferences> {
            every { rgb565Enabled } answers { savedRgb565 }
            every { hardwareBitmapsEnabled } answers { savedHardware }
        }

        fun settings(scope: CoroutineScope, io: CoroutineDispatcher) =
            ImagePerformanceSettings(preferences, scope, io, { restarts++ }, { clears++ })
    }
}
