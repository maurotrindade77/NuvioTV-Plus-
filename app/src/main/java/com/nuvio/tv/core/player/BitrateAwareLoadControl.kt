package com.nuvio.tv.core.player

import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultAllocator

/**
 * DefaultLoadControl with a byte target tied to the device memory budget, and a back
 * buffer / budget that can be adjusted at runtime once we know whether the stream is
 * really DV7.
 *
 * On a DV-capable display AUTO arms conversion for every file, but most never actually
 * convert. So we build with the full budget and the user's back buffer, then tighten
 * only for confirmed DV7 via the override setters below.
 */
@UnstableApi
class BitrateAwareLoadControl(
    minBufferMs: Int,
    maxBufferMs: Int,
    bufferForPlaybackMs: Int,
    bufferForPlaybackAfterRebufferMs: Int,
    prioritizeTimeOverSizeThresholds: Boolean,
    backBufferDurationMs: Int,
    retainBackBufferFromKeyframe: Boolean,
    /** Memory ceiling in bytes. */
    private val budgetBytes: Long,
    allocator: DefaultAllocator = DefaultAllocator(/* trimOnReset= */ true, C.DEFAULT_BUFFER_SEGMENT_SIZE, 64)
) : DefaultLoadControl(
    allocator,
    minBufferMs,
    maxBufferMs,
    bufferForPlaybackMs,
    bufferForPlaybackAfterRebufferMs,
    /* targetBufferBytes= */ C.LENGTH_UNSET,
    prioritizeTimeOverSizeThresholds,
    backBufferDurationMs,
    retainBackBufferFromKeyframe
) {

    enum class OverrideState { REQUESTED, SCHEDULED, APPLIED, UNAVAILABLE, RELEASED }
    class OverrideRequest internal constructor() {
        @Volatile var state: OverrideState = OverrideState.REQUESTED
            internal set
    }

    private val pending = mutableMapOf<OverrideRequest, (OverrideState) -> Unit>()
    private var retired = false

    fun retireOverrides() {
        val callbacks = synchronized(pending) {
            retired = true
            pending.keys.forEach { it.state = OverrideState.RELEASED }
            pending.values.toList().also { pending.clear() }
        }
        callbacks.forEach { it(OverrideState.RELEASED) }
    }

    internal val configuredBudgetBytes: Int get() = currentTargetBufferBytes()

    private fun updateOnPlaybackThread(
        player: ExoPlayer?,
        operation: () -> Boolean,
        finished: (OverrideState) -> Unit
    ): OverrideRequest {
        val request = OverrideRequest()
        val accepted = synchronized(pending) {
            if (retired) false else {
                pending[request] = finished
                true
            }
        }
        if (!accepted) {
            request.state = OverrideState.RELEASED
            finished(request.state)
            return request
        }
        fun finish(result: () -> OverrideState) {
            val callback = synchronized(pending) {
                val callback = pending.remove(request) ?: return
                request.state = result()
                callback
            }
            callback(request.state)
        }
        fun apply() = finish { if (operation()) OverrideState.APPLIED else OverrideState.UNAVAILABLE }
        val looper = try { player?.playbackLooper } catch (_: RuntimeException) { null }
        when {
            player == null -> apply()
            looper == null || !looper.thread.isAlive -> finish { OverrideState.UNAVAILABLE }
            Thread.currentThread() === looper.thread -> apply()
            else -> {
                synchronized(pending) {
                    if (request !in pending) return request
                    request.state = OverrideState.SCHEDULED
                }
                if (!Handler(looper).post { apply() }) finish { OverrideState.RELEASED }
            }
        }
        return request
    }

    // Effective back buffer (µs) when >= 0, else the constructed value.
    @Volatile
    private var backBufferOverrideUs: Long = -1L

    /**
     * Set the back buffer at runtime; negative restores the constructed value.
     *
     * Media3's `ExoPlayerImplInternal` caches `backBufferDurationUs` in a field during its
     * constructor and does not re-poll [getBackBufferDurationUs] mid-playback. When [player]
     * is provided, we also update `ExoPlayerImplInternal.backBufferDurationUs` so the new
     * back-buffer duration takes effect immediately for the active session.
     */
    fun setBackBufferDurationOverrideMs(
        ms: Int, player: ExoPlayer? = null, finished: (OverrideState) -> Unit = {}
    ): OverrideRequest = updateOnPlaybackThread(player, {
        val override = if (ms < 0) -1L else ms.toLong() * 1000L
        val effective = if (override >= 0) override else super.getBackBufferDurationUs(PlayerId.UNSET)
        val ok = player == null || applyBackBufferToInternalPlayer(player, effective)
        if (ok) backBufferOverrideUs = override
        ok
    }, finished)

    // Effective byte budget when >= 0, else the constructed budget.
    @Volatile
    private var budgetBytesOverride: Long = -1L

    /**
     * Set the byte budget at runtime; negative restores the constructed budget.
     *
     * Also updates any already-created `PlayerLoadingState.targetBufferBytes` entries in
     * [DefaultLoadControl] and refreshes the allocator target size so overrides applied at
     * first frame (after `onTracksSelected`) take effect immediately.
     */
    fun setBudgetBytesOverride(
        bytes: Long, player: ExoPlayer? = null, finished: (OverrideState) -> Unit = {}
    ): OverrideRequest = updateOnPlaybackThread(player, {
        val target = (if (bytes < 0) budgetBytes else bytes).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val ok = applyBudgetToActiveLoadingStates(target)
        if (ok) budgetBytesOverride = bytes
        ok
    }, finished)

    override fun getBackBufferDurationUs(playerId: PlayerId): Long {
        val override = backBufferOverrideUs
        return if (override >= 0L) override else super.getBackBufferDurationUs(playerId)
    }

    override fun calculateTargetBufferBytes(
        trackSelectionArray: Array<out ExoTrackSelection?>
    ): Int {
        // Target = the memory budget. Time (Max Buffer Duration) is the real limit; this is
        // just the memory cap. Sizing from advertised bitrate starved variable-bitrate peaks,
        // so let high-bitrate fill up to the budget and low-bitrate stop at the time limit.
        return currentTargetBufferBytes()
    }

    private fun currentTargetBufferBytes(): Int {
        val effectiveBudget = if (budgetBytesOverride >= 0L) budgetBytesOverride else budgetBytes
        return effectiveBudget.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private fun applyBudgetToActiveLoadingStates(targetBytes: Int): Boolean {
        return try {
            val type = DefaultLoadControl::class.java
            val states = type.getDeclaredField("loadingStates").apply { isAccessible = true }.get(this) as Map<*, *>
            val refresh = type.getDeclaredMethod("updateAllocator").apply { isAccessible = true }
            // Resolve all fields before touching any loading state.
            val changes = states.values.map { state ->
                requireNotNull(state)
                val field = state.javaClass.getDeclaredField("targetBufferBytes").apply { isAccessible = true }
                Triple(state, field, field.getInt(state))
            }
            try {
                changes.forEach { (state, field, _) -> field.setInt(state, targetBytes) }
                refresh.invoke(this)
            } catch (failure: Exception) {
                changes.forEach { (state, field, old) -> field.setInt(state, old) }
                refresh.invoke(this)
                throw failure
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    internal fun applyBackBufferToInternalPlayer(player: ExoPlayer, effectiveUs: Long): Boolean {
        return try {
            val field = findFieldInHierarchy(player.javaClass, "internalPlayer") ?: return false
            field.isAccessible = true
            val internal = field.get(player) ?: return false
            val backBuffer = findFieldInHierarchy(internal.javaClass, "backBufferDurationUs") ?: return false
            backBuffer.isAccessible = true
            backBuffer.setLong(internal, effectiveUs)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun findFieldInHierarchy(clazz: Class<*>, name: String): java.lang.reflect.Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                return current.getDeclaredField(name)
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        return null
    }
}
