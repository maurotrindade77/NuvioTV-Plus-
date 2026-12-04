package com.nuvio.tv.core.player

import androidx.media3.common.C
import androidx.media3.common.TrackGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.DefaultAllocator
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

@UnstableApi
class BitrateAwareLoadControlTest {

    private class FakeInternalPlayer(@JvmField val backBufferDurationUs: Long)

    @Test
    fun `back buffer starts at configured value and lowers to 0 on override including internalPlayer`() {
        val lc = BitrateAwareLoadControl(
            minBufferMs = 15_000,
            maxBufferMs = 50_000,
            bufferForPlaybackMs = 2_500,
            bufferForPlaybackAfterRebufferMs = 5_000,
            prioritizeTimeOverSizeThresholds = true,
            backBufferDurationMs = 15_000,
            retainBackBufferFromKeyframe = true,
            budgetBytes = 100L * 1024L * 1024L
        )

        assertEquals(15_000_000L, lc.getBackBufferDurationUs(PlayerId.UNSET))

        val fakeInternal = FakeInternalPlayer(backBufferDurationUs = 15_000_000L)
        val fakePlayer = object : ExoPlayer by (Proxy.newProxyInstance(
            ExoPlayer::class.java.classLoader,
            arrayOf(ExoPlayer::class.java)
        ) { _, method, _ ->
            if (method.name == "getPlaybackLooper") null else null
        } as ExoPlayer) {
            @Suppress("unused")
            private val internalPlayer = fakeInternal
        }

        assertEquals(BitrateAwareLoadControl.OverrideState.UNAVAILABLE,
            lc.setBackBufferDurationOverrideMs(0, fakePlayer).state)
        assertEquals(true, lc.applyBackBufferToInternalPlayer(fakePlayer, 0))
        assertEquals(BitrateAwareLoadControl.OverrideState.APPLIED, lc.setBackBufferDurationOverrideMs(0).state)

        assertEquals(0L, lc.getBackBufferDurationUs(PlayerId.UNSET))
        val updatedInternalUs = FakeInternalPlayer::class.java
            .getDeclaredField("backBufferDurationUs")
            .apply { isAccessible = true }
            .getLong(fakeInternal)
        assertEquals(0L, updatedInternalUs)
    }

    @Test
    fun `setBudgetBytesOverride updates active loadingStates after onTracksSelected`() {
        val initialBudget = 100 * 1024 * 1024
        val shrunkBudget = 55 * 1024 * 1024
        val lc = BitrateAwareLoadControl(
            minBufferMs = 15_000,
            maxBufferMs = 50_000,
            bufferForPlaybackMs = 2_500,
            bufferForPlaybackAfterRebufferMs = 5_000,
            prioritizeTimeOverSizeThresholds = true,
            backBufferDurationMs = 15_000,
            retainBackBufferFromKeyframe = true,
            budgetBytes = initialBudget.toLong()
        )

        val playerId = PlayerId.UNSET
        lc.onPrepared(playerId)
        val params = LoadControl.Parameters(
            playerId,
            androidx.media3.common.Timeline.EMPTY,
            MediaSource.MediaPeriodId(Any()),
            /* playbackPositionUs= */ 0L,
            /* bufferedDurationUs= */ 0L,
            /* playbackSpeed= */ 1f,
            /* playWhenReady= */ true,
            /* rebuffering= */ false,
            /* targetLiveOffsetUs= */ C.TIME_UNSET,
            /* lastRebufferRealtimeMs= */ C.TIME_UNSET
        )
        lc.onTracksSelected(params, TrackGroupArray.EMPTY, emptyArray<ExoTrackSelection?>())

        val calcTotalMethod = DefaultLoadControl::class.java
            .getDeclaredMethod("calculateTotalTargetBufferBytes")
            .apply { isAccessible = true }

        val other = PlayerId("second")
        lc.onPrepared(other)
        val secondParams = LoadControl.Parameters(
            other, androidx.media3.common.Timeline.EMPTY, MediaSource.MediaPeriodId(Any()),
            0L, 0L, 1f, true, false, C.TIME_UNSET, C.TIME_UNSET
        )
        lc.onTracksSelected(secondParams, TrackGroupArray.EMPTY, emptyArray<ExoTrackSelection?>())
        assertEquals(initialBudget * 2, calcTotalMethod.invoke(lc) as Int)
        assertEquals(BitrateAwareLoadControl.OverrideState.APPLIED, lc.setBudgetBytesOverride(shrunkBudget.toLong()).state)
        assertEquals(shrunkBudget * 2, calcTotalMethod.invoke(lc) as Int)

        // Simulate an incompatible loading-state layout after the first valid entry.
        val field = DefaultLoadControl::class.java.getDeclaredField("loadingStates").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val states = field.get(lc) as MutableMap<PlayerId, Any>
        val original = states.put(other, Any())!!
        assertEquals(BitrateAwareLoadControl.OverrideState.UNAVAILABLE, lc.setBudgetBytesOverride(1).state)
        states[other] = original
        assertEquals(shrunkBudget * 2, calcTotalMethod.invoke(lc) as Int)
        lc.setBudgetBytesOverride(-1)
        assertEquals(initialBudget * 2, calcTotalMethod.invoke(lc) as Int)
        lc.retireOverrides()
        assertEquals(BitrateAwareLoadControl.OverrideState.RELEASED, lc.setBudgetBytesOverride(1).state)
        assertEquals(initialBudget * 2, calcTotalMethod.invoke(lc) as Int)
    }

    @Test
    fun `allocator failure after mutation restores all active states and reports unavailable once`() {
        val accepted = 55 * 1024 * 1024
        val rejected = 25 * 1024 * 1024
        val allocator = mockk<DefaultAllocator>(relaxed = true)
        val loadControl = BitrateAwareLoadControl(
            minBufferMs = 15_000,
            maxBufferMs = 50_000,
            bufferForPlaybackMs = 2_500,
            bufferForPlaybackAfterRebufferMs = 5_000,
            prioritizeTimeOverSizeThresholds = true,
            backBufferDurationMs = 15_000,
            retainBackBufferFromKeyframe = true,
            budgetBytes = 100L * 1024L * 1024L,
            allocator = allocator
        )
        for (player in listOf(PlayerId.UNSET, PlayerId("second"))) {
            loadControl.onPrepared(player)
            loadControl.onTracksSelected(
                LoadControl.Parameters(
                    player, androidx.media3.common.Timeline.EMPTY, MediaSource.MediaPeriodId(Any()),
                    0L, 0L, 1f, true, false, C.TIME_UNSET, C.TIME_UNSET
                ),
                TrackGroupArray.EMPTY,
                emptyArray<ExoTrackSelection?>()
            )
        }
        val field = DefaultLoadControl::class.java.getDeclaredField("loadingStates").apply { isAccessible = true }
        val states = (field.get(loadControl) as Map<*, *>).values.map { checkNotNull(it) }
        fun targets() = states.map { state ->
            state.javaClass.getDeclaredField("targetBufferBytes").apply { isAccessible = true }.getInt(state)
        }

        var allocatorTarget = 0
        val refreshes = mutableListOf<Int>()
        var targetsDuringFailure: List<Int>? = null
        every { allocator.setTargetBufferSize(any()) } answers {
            val size = firstArg<Int>()
            allocatorTarget = size
            refreshes += size
            if (size == rejected * 2) {
                targetsDuringFailure = targets()
                throw IllegalStateException("fixture: allocator refresh failed after mutation")
            }
        }

        assertEquals(BitrateAwareLoadControl.OverrideState.APPLIED, loadControl.setBudgetBytesOverride(accepted.toLong()).state)
        val completions = mutableListOf<BitrateAwareLoadControl.OverrideState>()
        val request = loadControl.setBudgetBytesOverride(rejected.toLong()) { completions += it }

        assertEquals(listOf(rejected, rejected), targetsDuringFailure)
        assertEquals(listOf(accepted, accepted), targets())
        assertEquals(listOf(accepted * 2, rejected * 2, accepted * 2), refreshes)
        assertEquals(accepted * 2, allocatorTarget)
        assertEquals(accepted, loadControl.configuredBudgetBytes)
        assertEquals(BitrateAwareLoadControl.OverrideState.UNAVAILABLE, request.state)
        loadControl.retireOverrides()
        assertEquals(listOf(BitrateAwareLoadControl.OverrideState.UNAVAILABLE), completions)
    }
}
