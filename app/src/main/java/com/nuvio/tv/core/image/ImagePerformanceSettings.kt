package com.nuvio.tv.core.image

import android.content.Context
import coil3.SingletonImageLoader
import com.nuvio.tv.core.runtime.AppRestarter
import com.nuvio.tv.data.local.ImagePerformancePreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Owns accepted writes and their effects for the lifetime of the image loader. */
@Singleton
class ImagePerformanceSettings internal constructor(
    private val preferences: ImagePerformancePreferences,
    private val processScope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val restart: () -> Unit,
    private val clearMemoryCache: () -> Unit
) {
    @Inject
    constructor(
        preferences: ImagePerformancePreferences,
        restarter: AppRestarter,
        @ApplicationContext context: Context
    ) : this(
        preferences,
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        Dispatchers.IO,
        { restarter.restart() },
        { SingletonImageLoader.get(context).memoryCache?.clear() }
    )

    data class State(
        val savedRgb565Enabled: Boolean,
        val appliedRgb565Enabled: Boolean,
        val hardwareBitmapsEnabled: Boolean
    ) {
        val rgb565RestartPending: Boolean
            get() = savedRgb565Enabled != appliedRgb565Enabled
    }

    // Hilt creates this service during Application.onCreate. Read the preferences
    // when the loader or settings first use them, after SharedPreferences can pre-load.
    private val mutableState by lazy {
        val rgb565Enabled = preferences.rgb565Enabled
        MutableStateFlow(State(rgb565Enabled, rgb565Enabled, preferences.hardwareBitmapsEnabled))
    }
    val state by lazy { mutableState.asStateFlow() }
    private val writeLock = Mutex()

    fun setRgb565Enabled(enabled: Boolean, canRestart: () -> Boolean) = processScope.launch {
        writeLock.withLock {
            val previous = mutableState.value
            if (previous.savedRgb565Enabled == enabled) return@withLock
            if (!withContext(io) { preferences.setRgb565Enabled(enabled) }) return@withLock
            val saved = previous.copy(savedRgb565Enabled = enabled)
            mutableState.value = saved
            // The loader reads RGB565 at construction. A detached screen leaves the saved
            // setting pending for the next process instead of restarting a different screen.
            if (saved.rgb565RestartPending && canRestart()) restart()
        }
    }

    fun setHardwareBitmapsEnabled(enabled: Boolean) = processScope.launch {
        writeLock.withLock {
            val previous = mutableState.value
            if (previous.hardwareBitmapsEnabled == enabled) return@withLock
            if (!withContext(io) { preferences.setHardwareBitmapsEnabled(enabled) }) return@withLock
            mutableState.value = previous.copy(hardwareBitmapsEnabled = enabled)
            clearMemoryCache()
        }
    }
}
