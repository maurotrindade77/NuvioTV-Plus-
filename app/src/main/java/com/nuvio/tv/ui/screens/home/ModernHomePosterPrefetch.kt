package com.nuvio.tv.ui.screens.home

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

/** The current target becomes null as soon as scrolling starts or its row loses focus. */
internal suspend fun <T : Any> Flow<T?>.collectSettledPosterPrefetch(
    settleMillis: Long,
    prefetch: suspend (T) -> Unit
) = collectLatest { target ->
    if (target != null) {
        delay(settleMillis)
        prefetch(target)
    }
}
