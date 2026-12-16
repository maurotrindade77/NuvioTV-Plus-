package com.nuvio.tv.data.local

import android.content.Context
import android.os.SystemClock
import com.nuvio.tv.BuildConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update


/** No database, profile lookup or UI events on the Media3 read path. */
internal class PlaybackUsageMeter(private val context: Context,
    private val sessions: LiveSessions = LiveSessions(),
    private val databaseName: String = "playback_usage.db",
    private val preferencesName: String = "playback_meter",
    private val beforeWrite: () -> Unit = {},
) {
    @Volatile internal var fixtureHost: ((String) -> Boolean)? = null
    private val db by lazy { PlaybackUsageDb(context,databaseName) }
    private val preferences by lazy { context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE) }
    private val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private class Slot(val visit: UsageVisit, @Volatile var collected: Boolean) {
        var started = false
        var dirty = true
        var finish = false
        var queuedAt = SystemClock.elapsedRealtime()
    }
    // One pending cumulative snapshot per visit. Control commands cannot be crowded out by ticks.
    private val active = linkedMapOf<UsageVisit,Slot>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val commands = Channel<() -> Unit>(64)
    private var retry: Job? = null
    val ready = MutableStateFlow(false)
    @Volatile var transactions = 0L
        private set
    @Volatile var maxDelay = 0L
        private set
    private var reconcile = true
    @Volatile private var commandFailed = false
    private var preferenceLoaded = false
    private var pendingChange = 0L
    private var lastAccount = sessions.state.value.account
    val version = MutableStateFlow(0L)
    val enabled = MutableStateFlow(false)
    val unavailable = MutableStateFlow(false)
    private var timer: Job? = null
    private var base: UidSample? = null
    private var from = 0L
    val appInterval = MutableStateFlow<AppInterval?>(null)
    internal data class AppInterval(val start: Long, val end: Long, val rx: Long, val tx: Long, val account: String = "")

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
            appInterval.value = AppInterval(from, now, delta.first, delta.second, lastAccount)
        }
    }

    init {
        writer.launch {
            for (signal in wake) {
                var failed = false
                try {
                    if (!preferenceLoaded) {
                        val value = BuildConfig.FLAVOR == "full" && preferences.getBoolean("enabled", true)
                        pendingChange = preferences.getLong("changed", System.currentTimeMillis())
                        preferenceLoaded = true
                        applyMode(value)
                        ready.value = true
                    }
                    val session = sessions.state.value
                    if (lastAccount != session.account) {
                        resetInterval()
                        lastAccount = session.account
                    }
                    while (true) {
                        val command = commands.tryReceive().getOrNull() ?: break
                        try { command() } catch (_: Exception) {
                            commandFailed = true
                            failed = true
                        }
                    }
                    if (reconcile) {
                        db.reconcile(enabled.value, pendingChange)
                        reconcile = false
                    }
                    for (slot in slots()) {
                        val v = slot.visit
                        if (!v.valid()) {
                            v.snapshot(SystemClock.elapsedRealtime(),true)
                            synchronized(active) { slot.finish = true; slot.dirty = true }
                        }
                        val finishing = synchronized(active) {
                            if (!slot.dirty) null else {
                                slot.dirty = false
                                slot.finish
                            }
                        } ?: continue
                        try {
                            if (slot.started || (slot.collected && v.valid())) {
                                val elapsed = SystemClock.elapsedRealtime()
                                val batch = v.snapshot(elapsed,finishing)
                                beforeWrite()
                                if (slot.started) db.save(batch,finishing) else db.start(batch,finishing)
                                slot.started = true
                                transactions++
                                maxDelay = maxOf(maxDelay,SystemClock.elapsedRealtime()-slot.queuedAt)
                            }
                            if (finishing) synchronized(active) { active.remove(v) }
                        } catch (_: Exception) {
                            synchronized(active) { slot.dirty = true }
                            failed = true
                        }
                    }
                    val running = enabled.value && slots().isNotEmpty()
                    if (running && timer == null) {
                        observeApp()
                        timer = writer.launch {
                            while (isActive) {
                                delay(30_000)
                                command {
                                    if (enabled.value) {
                                        observeApp()
                                        slots().forEach { mark(it) }
                                    }
                                }
                            }
                        }
                    } else if (!running && timer != null) {
                        timer?.cancel()
                        timer = null
                        if (enabled.value) observeApp()
                        base = null
                    }
                } catch (_: Exception) { failed = true }
                if (failed) {
                    unavailable.value = true
                    if (retry?.isActive != true) retry = writer.launch { delay(3000); wake.trySend(Unit) }
                } else if (!commandFailed && unavailable.value) {
                    unavailable.value = false
                }
                version.update { it + 1 }
            }
        }
        writer.launch { sessions.state.collect { wake.trySend(Unit) } }
        wake.trySend(Unit)
    }

    private fun slots() = synchronized(active) { active.values.toList() }

    private fun command(block: () -> Unit) {
        if (!commands.trySend(block).isSuccess) {
            commandFailed = true
            unavailable.value = true
        }
        wake.trySend(Unit)
    }

    fun begin(owner: String, title: String, episode: Boolean = false, valid: () -> Boolean = { true }): UsageVisit? {
        if (BuildConfig.FLAVOR != "full" || !valid()) return null
        val elapsed = SystemClock.elapsedRealtime()
        val visit = UsageVisit(owner, title, System.currentTimeMillis(), elapsedStart = elapsed,
            episode = episode, valid = valid)
        synchronized(active) {
            if (active.size >= 128) {
                unavailable.value = true
                return null
            }
            if (!ready.value) visit.gap(UsageReason.STARTUP)
            if (!enabled.value) visit.pause(true,elapsed)
            active[visit] = Slot(visit, enabled.value)
        }
        wake.trySend(Unit)
        return visit
    }

    private fun mark(slot: Slot) = synchronized(active) {
        if (!slot.dirty) slot.queuedAt = SystemClock.elapsedRealtime()
        slot.dirty = true
    }

    fun checkpoint(visit: UsageVisit, finish: Boolean = false) {
        if (finish) visit.snapshot(SystemClock.elapsedRealtime(),true)
        synchronized(active) {
            val slot = active[visit] ?: return
            if (finish) slot.finish = true
            mark(slot)
        }
        wake.trySend(Unit)
    }

    private fun applyMode(value: Boolean) {
        synchronized(active) {
            val elapsed = SystemClock.elapsedRealtime()
            active.values.forEach {
                if (value && !it.finish) it.collected = true
                it.visit.pause(!value,elapsed)
                mark(it)
            }
            enabled.value = value
        }
    }

    fun setEnabled(value: Boolean, valid: () -> Boolean = { true }) = command {
        if (!valid()) return@command
        if (reconcile) db.reconcile(enabled.value,pendingChange)
        val changed = System.currentTimeMillis()
        val wasEnabled = enabled.value
        if (!value) applyMode(false)
        check(preferences.edit().putBoolean("enabled", value).putLong("changed",changed).commit())
        pendingChange = changed
        reconcile = true
        if (value && !wasEnabled) applyMode(true)
        resetInterval()
        db.reconcile(value,changed)
        reconcile = false
        commandFailed = false
    }

    fun clear(owner: String, titlesOnly: Boolean, valid: () -> Boolean = { true }) = command {
        if (!valid()) return@command
        val targets = slots().filter { it.visit.scope == owner }
        db.clear(owner,titlesOnly)
        commandFailed = false
        for (slot in targets) {
            if (titlesOnly) slot.visit.hide() else forget(slot)
        }
    }

    private fun forget(slot: Slot) {
        slot.visit.snapshot(SystemClock.elapsedRealtime(),true)
        synchronized(active) { active.remove(slot.visit) }
    }

    private fun resetInterval() {
        base = null
        appInterval.value = null
    }

    fun clearInterval(valid: () -> Boolean = { true }) = command { if (valid()) resetInterval() }

    fun delete(profile: Int?) = command {
        val targets = slots().filter { profile == null || it.visit.scope.startsWith("$profile:") }
        db.clearProfiles(profile)
        targets.forEach(::forget)
        resetInterval()
    }

    suspend fun read(owner: String): UsageReport? = withContext(Dispatchers.IO) {
        runCatching { db.report(owner) }.getOrElse { unavailable.value = true; null }
    }
}
