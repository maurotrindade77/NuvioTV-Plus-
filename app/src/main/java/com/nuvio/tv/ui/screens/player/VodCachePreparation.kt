package com.nuvio.tv.ui.screens.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/** The process owns initialization. Canceling an awaiter only abandons its own wait. */
internal class VodCachePreparation<T>(private val scope: CoroutineScope) {
    private var pending: Deferred<T>? = null

    suspend fun await(open: () -> T): T {
        val task = synchronized(this) {
            pending ?: scope.async { open() }.also { next ->
                pending = next
                next.invokeOnCompletion {
                    synchronized(this) { if (pending === next) pending = null }
                }
            }
        }
        return task.await()
    }
}

internal fun <T> openVodCacheWithRecovery(open: () -> T?, resetDirectory: () -> Boolean): T? {
    val initial = open()
    if (initial != null || !resetDirectory()) return initial
    return open()
}
