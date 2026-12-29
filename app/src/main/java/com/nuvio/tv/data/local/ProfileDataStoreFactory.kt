package com.nuvio.tv.data.local

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.nuvio.tv.domain.model.DiscoverLocation
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import java.io.File

private class ScopedDataStore(
    val store: DataStore<Preferences>,
    val scope: CoroutineScope,
    val job: Job
)

internal val discoverLocationMigration = object : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        legacySearchDiscoverEnabledKey in currentData

    override suspend fun migrate(currentData: Preferences): Preferences {
        val mutable = currentData.toMutablePreferences()
        val legacy = mutable[legacySearchDiscoverEnabledKey]
        if (legacy != null && mutable[discoverLocationKey] == null) {
            val rememberedLocation = mutable[lastNonOffDiscoverLocationKey]?.let {
                runCatching { DiscoverLocation.valueOf(it) }.getOrNull()
            }?.takeIf { it != DiscoverLocation.OFF }
            val resolved = if (legacy && rememberedLocation != null) {
                rememberedLocation
            } else {
                DiscoverLocation.fromLegacySearchDiscoverEnabled(legacy)
            }
            mutable[discoverLocationKey] = resolved.name
        }
        mutable.remove(legacySearchDiscoverEnabledKey)
        return mutable.toPreferences()
    }

    override suspend fun cleanUp() = Unit
}

@Singleton
class ProfileDataStoreFactory @Inject constructor(
    @ApplicationContext private val context: Context
) {
    internal val tvTools by lazy { TvTools(this, context) }
    internal val liveSessions = LiveSessions()
    internal val usageMeter by lazy { PlaybackUsageMeter(context,liveSessions) }
    private val liveWrites = kotlinx.coroutines.sync.Mutex()

    // Serialize stars with visit writes. A legacy acknowledgement and its favorite
    // must survive or fail together, including after process death.
    internal suspend fun editReview(scope: LiveScope, original: String, previous: String?,
                                    target: LiveChannel?, active: () -> Boolean): Boolean = liveWrites.withLock {
        fun current() = active() && !isProfileDeleted(scope.profile) &&
            liveSessions.state.value.scope(scope.profile) == scope
        if (!current()) return@withLock false
        var saved = false
        get(scope.profile, LiveTvLists.FEATURE).edit { prefs ->
            if (current()) saved = updateReview(prefs, scope, original, previous, target, liveTime())
        }
        saved && current()
    }

    internal suspend fun editChannel(scope: LiveScope, item: LiveChannel, desired: Boolean,
                                     link: String?, active: () -> Boolean): Boolean = liveWrites.withLock {
        fun current() = active() && !isProfileDeleted(scope.profile) &&
            liveSessions.state.value.scope(scope.profile) == scope
        if (!current() || !item.safeToSave()) return@withLock false
        var saved = false
        get(scope.profile, LiveTvLists.FEATURE).edit { data ->
            if (!current()) return@edit
            val links = data[scope.links].orEmpty()
            if (link != null && (link in links || links.size >= 5000)) return@edit
            saved = LiveLocal.edit(data, scope, liveTime()) { it.withFavorite(item, desired) }
            if (saved && link != null) data[scope.links] = links + link
        }
        saved && current()
    }

    internal suspend fun editLive(scope: LiveScope, claim: Boolean = false, change: (LiveTvLists) -> LiveTvLists): Boolean =
        liveWrites.withLock {
            fun current() = !isProfileDeleted(scope.profile) && liveSessions.state.value.scope(scope.profile) == scope
            if (!current()) return@withLock false
            var saved = false
            get(scope.profile, LiveTvLists.FEATURE).edit {
                if (current()) saved = LiveLocal.edit(it, scope, liveTime(), claim, change)
            }
            saved && current()
        }

    private val cache = ConcurrentHashMap<String, ScopedDataStore>()
    private val deletedProfileIds = ConcurrentHashMap.newKeySet<Int>()
    private val lock = Any()
    private val retainedStandaloneDataStoreNames = setOf(
        "app_onboarding",
        "auth_session_notice_store",
        "debug_settings",
        "device_local_player_prefs",
        "profile_lock_state",
        "profile_settings",
        "sentry_settings",
        "torrent_settings",
        "tv_channel_prefs"
    )

    /** Set of DataStore file names that were reset due to corruption during this session. */
    val corruptedFileNames: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun get(profileId: Int, featureName: String): DataStore<Preferences> {
        val fileName = if (profileId == 1) featureName else "${featureName}_p$profileId"
        synchronized(lock) {
            cache[fileName]?.let { return it.store }
            return createAndCache(fileName).store
        }
    }

    suspend fun clearProfile(profileId: Int) {
        if (profileId == 1) return
        liveSessions.invalidate(profileId)
        tvTools.forget()
        usageMeter.delete(profileId)
        deletedProfileIds.add(profileId)
        liveWrites.withLock { /* Drain an edit accepted before invalidation. */ }
        val suffix = "_p$profileId"
        val keysToRemove = synchronized(lock) {
            cache.keys.filter { it.endsWith(suffix) }
        }
        for (key in keysToRemove) {
            val scoped = synchronized(lock) { cache.remove(key) } ?: continue
            runCatching { scoped.store.edit { it.clear() } }
            // Cancel the scope so DataStore releases the file from its active-files
            // registry. Wait for completion before any subsequent get() can create
            // a fresh DataStore for the same path.
            scoped.job.cancel()
            scoped.job.join()
        }
        withContext(Dispatchers.IO) {
            val live = "live_tv_p$profileId.preferences_pb"
            File(context.filesDir, "datastore").listFiles()?.filter {
                it.name == live || it.name.startsWith("$live.") ||
                    it.name == "tv_tools_p$profileId.preferences_pb" ||
                    it.name.startsWith("tv_tools_p$profileId.preferences_pb.")
            }?.forEach { it.delete() }
        }
    }

    suspend fun clearProfileScopedData() = withContext(Dispatchers.IO) {
        liveSessions.invalidate()
        tvTools.forget()
        usageMeter.delete(null)
        liveWrites.withLock {
            val live = synchronized(lock) {
                cache.filterKeys { it == "live_tv" || it.startsWith("live_tv_p") }.also { stores ->
                    stores.keys.forEach { cache.remove(it) }
                }
            }
            live.values.forEach { it.job.cancel(); it.job.join() }
            File(context.filesDir, "datastore").listFiles()?.filter {
                it.name.matches(Regex("""live_tv(_p[0-9]+)?\.preferences_pb(\..*)?"""))
            }?.forEach { it.delete() }
        }
        val cachedStores = synchronized(lock) { cache.toMap() }
        cachedStores.values.forEach { scoped ->
            runCatching { scoped.store.edit { it.clear() } }
        }
        deletedProfileIds.clear()
        corruptedFileNames.clear()

        val cachedFileNames = cachedStores.keys.mapTo(mutableSetOf()) { "$it.preferences_pb" }
        val dataStoreDir = File(context.filesDir, "datastore")
        if (!dataStoreDir.exists()) return@withContext
        dataStoreDir.listFiles()?.forEach { file ->
            if (file.name !in cachedFileNames && isProfileScopedDataStoreFile(file.name)) {
                file.delete()
            }
        }
    }

    fun isProfileDeleted(profileId: Int): Boolean = profileId in deletedProfileIds

    fun markProfileCreated(profileId: Int) {
        deletedProfileIds.remove(profileId)
    }

    private fun isProfileScopedDataStoreFile(fileName: String): Boolean {
        if (!fileName.endsWith(".preferences_pb")) return false
        val dataStoreName = fileName.removeSuffix(".preferences_pb")
        return dataStoreName !in retainedStandaloneDataStoreNames
    }

    private fun createAndCache(fileName: String): ScopedDataStore {
        val job = SupervisorJob()
        val scope = CoroutineScope(Dispatchers.IO + job)
        val migrations = if (fileName == "layout_settings" || fileName.startsWith("layout_settings_p")) {
            listOf(discoverLocationMigration)
        } else {
            emptyList()
        }
        // Ensure the datastore directory exists — prevents ENOENT on first read
        // when a profile-scoped file hasn't been created yet.
        val dataStoreDir = File(context.filesDir, "datastore")
        if (!dataStoreDir.exists()) {
            dataStoreDir.mkdirs()
        }
        // DataStore 1.1.x (okio-based) can throw FileNotFoundException if the file
        // doesn't exist yet and a race condition occurs. Pre-create an empty file
        // to avoid this edge case (DataStore will overwrite on first write).
        val targetFile = File(dataStoreDir, "$fileName.preferences_pb")
        if (!targetFile.exists()) {
            try { targetFile.createNewFile() } catch (_: Exception) { }
        }
        val store = PreferenceDataStoreFactory.create(
            corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { ex ->
                Log.e("ProfileDataStoreFactory", "DataStore corrupted ($fileName): ${ex.message} — attempting shadow copy recovery")
                if (fileName == "live_tv" || fileName.startsWith("live_tv_p")) {
                    val damaged = context.preferencesDataStoreFile(fileName)
                    if (damaged.exists()) {
                        val archive = File.createTempFile(damaged.name + ".damaged", ".pb", damaged.parentFile)
                        damaged.copyTo(archive, overwrite = true)
                    }
                }
                val recovered = recoverFromShadowCopy(fileName)
                if (recovered != null) {
                    Log.i("ProfileDataStoreFactory", "DataStore recovered from shadow copy ($fileName)")
                    if (fileName == "live_tv" || fileName.startsWith("live_tv_p")) {
                        LiveLocal.recovered(recovered)
                    } else recovered
                } else {
                    Log.e("ProfileDataStoreFactory", "DataStore shadow copy unavailable ($fileName) — resetting to empty preferences")
                    corruptedFileNames.add(fileName)
                    if (fileName == "live_tv" || fileName.startsWith("live_tv_p")) {
                        LiveLocal.recovered(null)
                    } else emptyPreferences()
                }
            },
            scope = scope,
            migrations = migrations,
            produceFile = { context.preferencesDataStoreFile(fileName) }
        )

        // Wrap store to persist a shadow copy after each successful read.
        // The shadow copy is written once on first data emission (app start),
        // ensuring a consistent backup exists before any corruption can occur.
        val wrappedStore = if (fileName == "tv_tools" || fileName.startsWith("tv_tools_p")) store
            else ShadowCopyDataStore(store, fileName, scope, this)

        val scoped = ScopedDataStore(wrappedStore, scope, job)
        cache[fileName] = scoped
        return scoped
    }

    internal fun writeShadowCopy(fileName: String, preferences: Preferences) {
        val sourceFile = File(File(context.filesDir, "datastore"), "$fileName.preferences_pb")
        val backupFile = File(File(context.filesDir, "datastore"), "$fileName.preferences_pb.bak")
        try {
            if (fileName == "live_tv" || fileName.startsWith("live_tv_p")) {
                synchronized(lock) {
                    if (cache[fileName]?.job?.isActive != true || !sourceFile.exists()) return
                    val temp = File(backupFile.path + ".tmp")
                    sourceFile.copyTo(temp, overwrite = true)
                    check(temp.renameTo(backupFile))
                }
                return
            }
            if (sourceFile.exists() && sourceFile.length() > 0) {
                sourceFile.copyTo(backupFile, overwrite = true)
            }
        } catch (e: Exception) {
            Log.w("ProfileDataStoreFactory", "Failed to write shadow copy for $fileName: ${e.message}")
        }
    }

    private fun recoverFromShadowCopy(fileName: String): Preferences? {
        val backupFile = File(File(context.filesDir, "datastore"), "$fileName.preferences_pb.bak")
        if (!backupFile.exists() || backupFile.length() == 0L) return null
        return try {
            val source = backupFile.inputStream().use { input ->
                okio.Buffer().apply { readFrom(input) }
            }
            val preferences = kotlinx.coroutines.runBlocking {
                androidx.datastore.preferences.core.PreferencesSerializer.readFrom(source)
            }
            Log.i("ProfileDataStoreFactory", "Parsed shadow copy for $fileName (${preferences.asMap().size} keys)")
            preferences
        } catch (e: Exception) {
            Log.w("ProfileDataStoreFactory", "Shadow copy recovery failed for $fileName: ${e.message}")
            null
        }
    }
}


/**
 * Thin wrapper around a DataStore that writes a shadow copy of the underlying
 * preferences file after the first successful read and after each edit.
 * This ensures a known-good backup exists for corruption recovery.
 */
private class ShadowCopyDataStore(
    private val delegate: DataStore<Preferences>,
    private val fileName: String,
    private val scope: CoroutineScope,
    private val factory: ProfileDataStoreFactory
) : DataStore<Preferences> {

    @Volatile
    private var shadowWritten = false

    override val data: kotlinx.coroutines.flow.Flow<Preferences>
        get() = delegate.data.also {
            if (!shadowWritten) {
                scope.launch(Dispatchers.IO) {
                    try {
                        val prefs = delegate.data.first()
                        if (prefs != emptyPreferences()) {
                            factory.writeShadowCopy(fileName, prefs)
                            shadowWritten = true
                        }
                    } catch (_: Exception) { }
                }
            }
        }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        val result = delegate.updateData(transform)
        scope.launch(Dispatchers.IO) {
            try {
                factory.writeShadowCopy(fileName, result)
                shadowWritten = true
            } catch (_: Exception) { }
        }
        return result
    }
}
