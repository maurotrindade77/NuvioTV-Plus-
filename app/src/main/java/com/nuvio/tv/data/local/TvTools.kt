package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable internal data class IncidentLine(val ms: Long, val fact: String, val attempt: Long)
@Serializable internal data class TvIncident(
    val id: String, val time: Long, val reason: String, val partial: Boolean, val lines: List<IncidentLine>, val versionCode: Int? = null
)
@Serializable internal enum class ToolStage { CATALOG, SOURCES, LINK, MEDIA, MANIFEST, PREVIEW, RETRY, CHANNEL_CARD, CHANNEL_META, CHANNEL_CACHE, CHANNEL_PICKER, FIRST_SOURCE }
@Serializable internal enum class ToolOutcome { OK, EMPTY, FAILURE, TIMEOUT, CANCEL }
@Serializable internal data class AddonObservation(
    val time: Long, val key: String, val stage: ToolStage, val outcome: ToolOutcome, val elapsed: Long,
    val exchanges: Int? = null, val paused: Boolean = false, val cache: Boolean = false,
    val conditional: Boolean = false, val versionCode: Int? = null
)

@Serializable internal data class ToolHistory(
    val incidents: List<TvIncident> = emptyList(),
    val addons: List<AddonObservation> = emptyList(),
) {
    fun prune(now: Long) = copy(
        incidents = incidents.filter { now-it.time in 0 until 86_400_000L }.takeLast(3),
        addons = addons.filter { now-it.time in 0 until 604_800_000L }.takeLast(160)
    )
    fun withIncident(entry: TvIncident, now: Long) =
        copy(incidents=incidents.filterNot { it.id==entry.id } + entry).prune(now)
    fun withAddon(entry: AddonObservation, now: Long) = copy(addons=addons+entry).prune(now)
}

/** Only scoped, typed observations. No request/response objects, file names or playback titles. */
internal class TvTools(private val factory: ProfileDataStoreFactory, private val context: android.content.Context) {
    private val io=CoroutineScope(Dispatchers.IO+SupervisorJob())
    private val json=Json { ignoreUnknownKeys=true }
    private val queue=Channel<suspend () -> Unit>(256)
    private val recordingWrites = Mutex()
    private val saving = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val disabled=java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val epoch=java.util.concurrent.atomic.AtomicLong()
    val revision get()=epoch.get()
    private fun current(owner: LiveScope) = !factory.isProfileDeleted(owner.profile) &&
        factory.liveSessions.state.value.scope(owner.profile)==owner
    private fun store(owner: LiveScope) = factory.get(owner.profile,"tv_tools")
    private fun key(owner: LiveScope) = stringPreferencesKey("journal_"+owner.binding)
    private fun decode(raw: String?) = raw?.takeIf { it.length<=131072 }?.let {
        runCatching { json.decodeFromString<ToolHistory>(it) }.getOrNull()
    } ?: ToolHistory()
    private fun enabledKey(owner: LiveScope) = androidx.datastore.preferences.core.booleanPreferencesKey("record_"+owner.binding)
    private val loaded=java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val loading=java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    init {
        io.launch {
            for (write in queue) try { write() } catch (e: CancellationException) { ensureActive() }
                catch (_: Exception) { /* A diagnostic must not interrupt playback. */ }
        }
    }
    fun allowed(owner: LiveScope): Boolean {
        if (!current(owner) || !factory.usageMeter.enabled.value) return false
        val k=owner.usageKey()
        if (k in saving) return false
        if (k !in loaded) {
            if (loading.add(k)) io.launch {
                try {
                    recordingWrites.withLock {
                        val prefs = store(owner).data.first()
                        if (current(owner) && k !in saving) {
                            if (prefs[enabledKey(owner)] == false) disabled.add(k) else disabled.remove(k)
                            loaded.add(k)
                        }
                    }
                    if (current(owner)) purge(owner)
                } catch (_: Exception) { } finally { loading.remove(k) }
            }
            return false
        }
        return k !in disabled
    }
    private fun optionKey(owner: LiveScope) = stringPreferencesKey("controls_"+owner.binding)
    fun options(owner: LiveScope) = store(owner).data.map { prefs ->
        val raw = prefs[optionKey(owner)]?.takeIf { current(owner) && it.length <= 2048 }
        raw?.let { runCatching { json.decodeFromString<PlayerToolsOptions>(it) }.getOrNull() }
            ?.takeIf { it.valid() } ?: PlayerToolsOptions()
    }.distinctUntilChanged().catch { emit(PlayerToolsOptions()) }

    suspend fun update(owner: LiveScope, options: PlayerToolsOptions) {
        if (!current(owner) || !options.valid()) return
        store(owner).edit { prefs ->
            if (current(owner)) prefs[optionKey(owner)] = json.encodeToString(PlayerToolsOptions.serializer(),options)
        }
    }

    fun observe(owner: LiveScope) = store(owner).data.map { p ->
        if (current(owner)) (p[enabledKey(owner)]!=false) to decode(p[key(owner)]).prune(System.currentTimeMillis())
        else false to ToolHistory()
    }.catch { emit(false to ToolHistory()) }
    fun forget() {
        epoch.incrementAndGet()
        loaded.clear()
        disabled.clear()
    }
    // Stop accepting events immediately. A cold read must never undo a newer choice.
    // The store owns this write even when the dialog closes before acknowledgement.
    fun recording(owner: LiveScope, enabled: Boolean): Deferred<Boolean> {
        val k = owner.usageKey()
        if (!current(owner) || !saving.add(k)) return CompletableDeferred(false)
        epoch.incrementAndGet()
        return io.async {
            try {
                recordingWrites.withLock {
                    if (!current(owner)) return@withLock false
                    if (!enabled) disabled.add(k)
                    val saved = store(owner).edit { prefs ->
                        if (current(owner)) prefs[enabledKey(owner)] = enabled
                    }
                    if (!current(owner) || saved[enabledKey(owner)] != enabled) return@withLock false
                    if (enabled) disabled.remove(k)
                    loaded.add(k)
                    true
                }
            } catch (e: CancellationException) {
                ensureActive()
                false
            } catch (_: Exception) {
                false
            } finally {
                if (!current(owner)) loaded.remove(k)
                saving.remove(k)
            }
        }
    }
    private suspend fun change(owner: LiveScope, update: (ToolHistory)->ToolHistory): androidx.datastore.preferences.core.Preferences? {
        if (!current(owner)) return null
        return store(owner).edit { p ->
            if (!current(owner)) return@edit
            val k=key(owner)
            val data=update(decode(p[k])).prune(System.currentTimeMillis())
            if (data==ToolHistory()) p.remove(k)
            else {
                val text=json.encodeToString(ToolHistory.serializer(),data)
                if (text.toByteArray().size<=131072) p[k]=text
            }
        }
    }
    suspend fun purge(owner: LiveScope) {
        change(owner) { it }
        if (!current(owner)) return
        store(owner).edit { prefs ->
            if (!current(owner)) return@edit
            val k = logKey(owner)
            val raw = prefs[k] ?: return@edit
            val kept = PlaybackLogHistory.read(raw, System.currentTimeMillis())
            if (kept.isEmpty()) prefs.remove(k) else prefs[k] = json.encodeToString(kept)
        }
    }

    fun clear(owner: LiveScope, incidents: Boolean): Deferred<Boolean> {
        if (!current(owner)) return CompletableDeferred(false)
        epoch.incrementAndGet()
        return io.async {
            try {
                val saved = change(owner) {
                    if (incidents) it.copy(incidents = emptyList()) else it.copy(addons = emptyList())
                } ?: return@async false
                val history = decode(saved[key(owner)])
                current(owner) && (if (incidents) history.incidents.isEmpty() else history.addons.isEmpty())
            } catch (e: CancellationException) {
                ensureActive()
                false
            } catch (_: Exception) {
                false
            }
        }
    }
    // Separate budget and schema from incidents and add-on observations.
    private fun logKey(owner: LiveScope) = stringPreferencesKey("log_v1_" + owner.binding)
    private val logEpoch = java.util.concurrent.atomic.AtomicLong()
    val logRevision get() = logEpoch.get()
    private class PendingLog(var latest: PlaybackLog) {
        val receipt = CompletableDeferred<Boolean>()
    }
    private val pendingLogs = mutableMapOf<String, PendingLog>()

    suspend fun readLogs(owner: LiveScope): List<PlaybackLog> = withContext(Dispatchers.IO) {
        if (!current(owner)) return@withContext emptyList()
        val raw = store(owner).data.first()[logKey(owner)]
        if (current(owner)) PlaybackLogHistory.read(raw, System.currentTimeMillis()) else emptyList()
    }

    // Invalidate callbacks captured before the reset. Both keys share one
    // DataStore transaction. Keep the recording flag and shortcut preferences.
    suspend fun clearDiagnostics(owner: LiveScope, active: () -> Boolean): Boolean {
        if (!current(owner) || !active()) return false
        epoch.incrementAndGet()
        logEpoch.incrementAndGet()
        var cleared = false
        store(owner).edit { prefs ->
            if (current(owner) && active()) {
                prefs.remove(key(owner))
                prefs.remove(logKey(owner))
                cleared = true
            }
        }
        return cleared && current(owner) && active()
    }

    fun clearLogs(owner: LiveScope): Deferred<Boolean> {
        if (!current(owner)) return CompletableDeferred(false)
        logEpoch.incrementAndGet()
        return io.async {
            try {
                val saved = store(owner).edit { if (current(owner)) it.remove(logKey(owner)) }
                current(owner) && saved[logKey(owner)] == null
            } catch (_: java.io.IOException) { false }
        }
    }

    private fun resourceSnapshot(): String {
        val rt = Runtime.getRuntime()
        val heap = (rt.totalMemory() - rt.freeMemory()) shr 20
        val native = android.os.Debug.getNativeHeapAllocatedSize() shr 20
        val am = context.getSystemService(android.app.ActivityManager::class.java)
        val mem = android.app.ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mem)
        val pressure = if (am == null) "?" else if (mem.lowMemory) "LOW" else "OK"
        val thermal = if (android.os.Build.VERSION.SDK_INT >= 29)
            context.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus else null
        return "heap $heap MiB · native $native MiB · RAM $pressure · thermal " + (thermal ?: "—")
    }

    // Only the newest cumulative snapshot needs writing. A bounded queue and a single
    // pending snapshot per active session keep a slow disk off the player thread.
    fun saveLog(owner: LiveScope, log: PlaybackLog, version: Long, generation: Long): Deferred<Boolean>? {
        fun valid() = revision == version && logRevision == generation && allowed(owner)
        if (!valid()) return null
        val token = "$generation-$version-" + log.id
        synchronized(pendingLogs) {
            pendingLogs[token]?.let {
                it.latest = log
                return it.receipt
            }
            val pending = PendingLog(log)
            pendingLogs[token] = pending
            val sent = queue.trySend {
                var committed = false
                try {
                    val record = synchronized(pendingLogs) {
                        pendingLogs.remove(token)
                        pending.latest
                    }
                    if (valid()) {
                        val usage = runCatching { resourceSnapshot() }.getOrDefault("—")
                        val enriched = record.copy(resources = record.resources + " · " + usage)
                        val key = logKey(owner)
                        var written: String? = null
                        val saved = store(owner).edit { prefs ->
                            if (valid()) PlaybackLogHistory.updated(prefs[key], enriched, System.currentTimeMillis())
                                ?.let { if (valid()) { prefs[key] = it; written = it } }
                        }
                        committed = written != null && saved[key] == written && valid()
                    }
                } finally {
                    pending.receipt.complete(committed)
                }
            }
            if (sent.isSuccess) return pending.receipt
            pendingLogs.remove(token)
            return null
        }
    }

    fun save(owner: LiveScope, incident: TvIncident, version: Long) {
        if (version!=revision || !allowed(owner)) return
        queue.trySend {
            change(owner) { if (version==revision && allowed(owner)) it.withIncident(incident,System.currentTimeMillis()) else it }
        }
    }
    fun start(owner: LiveScope, origin: String?, stage: ToolStage,
              dispatch: com.nuvio.tv.core.network.ManifestDispatch? = null, startedAt: Long = 0): ((ToolOutcome)->Unit)? {
        if (origin.isNullOrBlank() || !allowed(owner)) return null
        val id=liveOrigin(owner.binding+"|"+origin).take(16)
        val now = android.os.SystemClock.elapsedRealtime()
        val start = startedAt.takeIf { it > 0 && now - it in 0..60000L } ?: now
        val version=revision
        val completed=java.util.concurrent.atomic.AtomicBoolean()
        return { result ->
            if (completed.compareAndSet(false,true) && version==revision && allowed(owner)) {
                val row=AddonObservation(System.currentTimeMillis(),id,stage,result,android.os.SystemClock.elapsedRealtime()-start,
                    dispatch?.exchanges, dispatch?.paused == true, dispatch?.cache == true, dispatch?.conditional == true, com.nuvio.tv.BuildConfig.VERSION_CODE)
                queue.trySend {
                    change(owner) { if (version==revision && allowed(owner)) it.withAddon(row,System.currentTimeMillis()) else it }
                }
            }
        }
    }
}
