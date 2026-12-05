package com.nuvio.tv.core.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The latest playback's device-side selections. Deliberately excludes source and account data. */
internal object LocalPlaybackCapabilities {
    enum class Path { EXO_DEFAULT, EXO_CUSTOM, EXO_NATIVE, MPV }

    data class Snapshot(val path: Path, val videoDecoder: String? = null)

    private val current = MutableStateFlow<Snapshot?>(null)
    val latest = current.asStateFlow()
    private var owner: Any? = null

    @Synchronized
    fun record(attempt: Any, path: Path) {
        owner = attempt
        current.value = Snapshot(path)
    }

    @Synchronized
    fun recordDecoder(attempt: Any, name: String) {
        if (owner === attempt) current.value = current.value?.copy(videoDecoder = name)
    }
}
