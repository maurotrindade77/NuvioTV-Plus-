package com.nuvio.tv.ui.screens.settings

import androidx.lifecycle.ViewModelStore
import com.nuvio.tv.core.image.ImagePerformanceSettings
import com.nuvio.tv.core.usenet.UsenetConfiguration
import com.nuvio.tv.core.usenet.UsenetSettings
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.ImagePerformancePreferences
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ImagePreferenceWriteTest {
    @Test fun closingSessionDuringRgb565CommitLeavesAnExplicitPendingRestart() = runTest {
        val writing = CountDownLatch(1)
        val finishWrite = CountDownLatch(1)
        val fixture = Fixture()
        every { fixture.preferences.setRgb565Enabled(true) } answers {
            writing.countDown()
            check(finishWrite.await(5, TimeUnit.SECONDS))
            fixture.savedRgb565 = true
            true
        }
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val originalStore = ViewModelStore()
        val reopenedStore = ViewModelStore()
        try {
            Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { io ->
                val settings = fixture.settings(backgroundScope, io)
                val original = settingsViewModel(settings).also { originalStore.put("advanced", it) }
                original.onEvent(AdvancedSettingsEvent.SetRgb565Enabled(true) { true })
                runCurrent()
                try {
                    assertTrue(writing.await(5, TimeUnit.SECONDS))
                    originalStore.clear()
                    assertFalse(settings.state.value.savedRgb565Enabled)
                } finally {
                    finishWrite.countDown()
                }

                val saved = settings.state.first { it.savedRgb565Enabled }
                val reopened = settingsViewModel(settings).also { reopenedStore.put("advanced", it) }
                assertTrue(reopened.uiState.value.rgb565Enabled)
                assertTrue(reopened.uiState.value.rgb565RestartPending)
                assertFalse(saved.appliedRgb565Enabled)
                assertEquals(0, fixture.restarts)
                assertEquals(0, fixture.clears)

                val nextProcess = fixture.settings(backgroundScope, io).state.value
                assertTrue(nextProcess.appliedRgb565Enabled)
                assertFalse(nextProcess.rgb565RestartPending)
            }
        } finally {
            originalStore.clear()
            reopenedStore.clear()
            Dispatchers.resetMain()
        }
    }

    private fun settingsViewModel(settings: ImagePerformanceSettings) = AdvancedSettingsViewModel(
        layoutPreferenceDataStore = mockk {
            every { fastHorizontalNavigationEnabled } returns flowOf(false)
            every { smoothBringIntoViewEnabled } returns flowOf(true)
            every { composeHighlighterEnabled } returns flowOf(false)
        },
        playerSettingsDataStore = mockk { every { playerSettings } returns flowOf(PlayerSettings()) },
        deviceLocalPlayerPreferences = mockk { every { playerStatsHudEnabled } returns flowOf(false) },
        sentrySettingsDataStore = mockk { every { enabled } returns flowOf(true) },
        imagePerformanceSettings = settings,
        usenetSettings = mockk<UsenetSettings>().also { usenet ->
            every { usenet.settings } returns MutableStateFlow(UsenetConfiguration())
        }
    )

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
        verify(exactly = 0) { fixture.preferences.rgb565Enabled }
        verify(exactly = 0) { fixture.preferences.hardwareBitmapsEnabled }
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
