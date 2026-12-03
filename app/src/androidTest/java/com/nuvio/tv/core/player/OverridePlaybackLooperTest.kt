package com.nuvio.tv.core.player

import android.os.Handler
import android.os.HandlerThread
import androidx.media3.exoplayer.ExoPlayer
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class OverridePlaybackLooperTest {
    @Test fun queuedChangesRunOnPlaybackThreadOrCompleteOnceWhenRetired() {
        val thread = HandlerThread("override-fixture").apply { start() }
        val gate = CountDownLatch(1)
        try {
            val player = Proxy.newProxyInstance(ExoPlayer::class.java.classLoader, arrayOf(ExoPlayer::class.java)) { _, method, _ ->
                if (method.name == "getPlaybackLooper") thread.looper else null
            } as ExoPlayer
            val control = BitrateAwareLoadControl(15_000, 50_000, 2_500, 5_000, true, 15_000, true, 100_000_000L)
            val handler = Handler(thread.looper)
            val first = CountDownLatch(1)
            var appliedOn: Thread? = null
            val applied = control.setBudgetBytesOverride(55_000_000L, player) {
                appliedOn = Thread.currentThread()
                first.countDown()
            }
            assertTrue(first.await(5, TimeUnit.SECONDS))
            assertEquals(BitrateAwareLoadControl.OverrideState.APPLIED, applied.state)
            assertSame(thread, appliedOn)

            handler.post { gate.await(5, TimeUnit.SECONDS) }
            val completions = AtomicInteger()
            val queued = control.setBudgetBytesOverride(-1L, player) { completions.incrementAndGet() }
            assertEquals(BitrateAwareLoadControl.OverrideState.SCHEDULED, queued.state)
            control.retireOverrides()
            assertEquals(BitrateAwareLoadControl.OverrideState.RELEASED, queued.state)
            gate.countDown()
            val drained = CountDownLatch(1)
            handler.post { drained.countDown() }
            assertTrue(drained.await(5, TimeUnit.SECONDS))
            assertEquals(1, completions.get())
        } finally {
            gate.countDown()
            thread.quitSafely()
            thread.join(5_000)
        }
    }
}
