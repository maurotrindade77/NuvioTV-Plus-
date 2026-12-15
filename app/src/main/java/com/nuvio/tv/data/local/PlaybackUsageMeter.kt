package com.nuvio.tv.data.local

import android.content.Context
import android.os.SystemClock
import com.nuvio.tv.BuildConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.CopyOnWriteArraySet

/** No database, profile lookup or UI events on the Media3 read path. */
internal class PlaybackUsageMeter(private val context: Context) {
    @Volatile internal var fixtureHost: ((String) -> Boolean)? = null
    private val db by lazy { PlaybackUsageDb(context) }
    private val preferences by lazy { context.getSharedPreferences("playback_meter", Context.MODE_PRIVATE) }
    private val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<() -> Unit>(128)
    private val active = CopyOnWriteArraySet<UsageVisit>()
    private val started = mutableSetOf<String>()
    val version = MutableStateFlow(0L)
    val enabled = MutableStateFlow(false)
    val unavailable = MutableStateFlow(false)
    private var timer: Job? = null
    private var base: UidSample? = null
    private var from = 0L
    val appInterval = MutableStateFlow<AppInterval?>(null)
    internal data class AppInterval(val start: Long, val end: Long, val rx: Long, val tx: Long)

    // Only show a single uninterrupted interval of this process. Never distribute UID deltas across titles.
    private fun observeApp() {
        val sample = runCatching {
            val uid = android.os.Process.myUid()
            val boot = android.provider.Settings.Global.getInt(context.contentResolver, "boot_count", -1)
            UidSample(boot, SystemClock.elapsedRealtime(),
                android.net.TrafficStats.getUidRxBytes(uid), android.net.TrafficStats.getUidTxBytes(uid))
        }.getOrNull()
        val now = System.currentTimeMillis()
        val old = base
        val delta = sample?.since(old)
        if (sample == null || old == null || delta == null ||
            kotlin.math.abs((now - from) - (sample.elapsed - old.elapsed)) > 2000) {
            base = sample
            from = now
            appInterval.value = null
        } else {
            appInterval.value = AppInterval(from, now, delta.first, delta.second)
        }
    }

    init {
        writer.launch {
            runCatching { enabled.value = BuildConfig.FLAVOR == "full" && preferences.getBoolean("enabled", true) }
                .onFailure { unavailable.value = true }
            for (action in queue) {
                runCatching(action).onFailure { unavailable.value = true }
                version.update { it + 1 }
            }
        }
    }

    private fun enqueue(action: () -> Unit) {
        if (!queue.trySend(action).isSuccess) unavailable.value = true
    }

    fun begin(owner: String, title: String): UsageVisit? {
        if (BuildConfig.FLAVOR != "full") return null
        val visit = UsageVisit(owner, title, System.currentTimeMillis())
        if (!enabled.value) visit.pause(true, SystemClock.elapsedRealtime())
        enqueue {
            active.add(visit)
            if (enabled.value) {
                visit.pause(false, SystemClock.elapsedRealtime())
                startTimer()
                save(visit, false)
            }
        }
        return visit
    }

    private fun startTimer() {
        if (timer != null) return
        observeApp()
        timer = writer.launch {
            while (isActive) {
                delay(30_000)
                enqueue {
                    if (enabled.value && active.isNotEmpty()) {
                        observeApp()
                        active.forEach { save(it, false) }
                    }
                }
            }
        }
    }

    private fun save(visit: UsageVisit, finish: Boolean) {
        if (visit !in active) return
        if (!enabled.value && visit.id !in started) {
            if (finish) forget(visit)
            return
        }
        val batch = visit.snapshot(SystemClock.elapsedRealtime(), finish)
        if (visit.id !in started) {
            db.start(batch)
            started.add(visit.id)
            if (finish) db.save(visit.snapshot(SystemClock.elapsedRealtime()), true)
        } else db.save(batch, finish)
        if (finish) forget(visit)
    }

    fun checkpoint(visit: UsageVisit, finish: Boolean = false) {
        if (finish) visit.snapshot(SystemClock.elapsedRealtime(), true)
        enqueue {
            try {
                save(visit, finish)
            } catch (e: Exception) {
                visit.gap()
                if (finish) try { save(visit, true) } finally { forget(visit) }
                throw e
            }
        }
    }

    private fun forget(visit: UsageVisit) {
        visit.snapshot(SystemClock.elapsedRealtime(), finish = true)
        active.remove(visit)
        started.remove(visit.id)
        if (active.isEmpty()) {
            if (enabled.value) observeApp()
            base = null
            timer?.cancel()
            timer = null
        }
    }

    fun setEnabled(value: Boolean) = enqueue {
        check(preferences.edit().putBoolean("enabled", value).commit())
        base = null
        appInterval.value = null
        enabled.value = value
        active.forEach { it.pause(!value, SystemClock.elapsedRealtime()) }
        if (value && active.isNotEmpty()) {
            startTimer()
            active.forEach { save(it, false) }
        } else if (!value) {
            timer?.cancel()
            timer = null
            db.gap()
            active.forEach { save(it, false) }
        }
    }

    fun clear(owner: String, titlesOnly: Boolean) = enqueue {
        active.filter { it.scope == owner }.forEach {
            if (titlesOnly) it.hide() else forget(it)
        }
        db.clear(owner, titlesOnly)
    }

    fun clearInterval() = enqueue {
        base = null
        appInterval.value = null
    }

    fun delete(profile: Int?) = enqueue {
        active.filter { profile == null || it.scope.startsWith("$profile:") }.forEach(::forget)
        base = null
        appInterval.value = null
        db.clearProfiles(profile)
    }

    suspend fun read(owner: String): UsageReport? = withContext(Dispatchers.IO) {
        runCatching { db.report(owner) }.getOrElse { unavailable.value = true; null }
    }
}
