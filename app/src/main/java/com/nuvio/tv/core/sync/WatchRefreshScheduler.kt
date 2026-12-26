package com.nuvio.tv.core.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Only the two watch-state deltas. Library, settings and catalog have separate budgets. */
internal class WatchRefreshScheduler(
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val activeKey: () -> String?,
    private val pull: suspend () -> Unit
) {
    private var job: Job? = null
    private var last = SurfacePullFreshness()

    @Synchronized
    fun request(afterNavigation: Boolean = false) {
        val key = activeKey() ?: return
        if (job?.isActive == true) return
        val now = clock()
        val recent = last.isRecent(key, now, MIN_INTERVAL_MS)
        if (recent && !afterNavigation) return
        // A quick return from the player deserves a trailing update even if the
        // previous pull was recent. Keep one job through the cooldown.
        val wait = if (recent) MIN_INTERVAL_MS - (now - last.pulledAtMs) else 0L
        job = scope.launch {
            delay(maxOf(250L, wait))
            synchronized(this@WatchRefreshScheduler) {
                if (activeKey() != key || last.isRecent(key, clock(), MIN_INTERVAL_MS)) return@launch
                // Failed requests also count towards the rate limit.
                last = SurfacePullFreshness(key, clock())
            }
            pull()
        }
    }

    @Synchronized
    fun cancel() {
        job?.cancel()
        job = null
        last = SurfacePullFreshness()
    }

    @Synchronized
    fun startupCompleted(key: String) {
        last = SurfacePullFreshness(key, clock())
    }

    private companion object {
        const val MIN_INTERVAL_MS = 10_000L
    }
}
