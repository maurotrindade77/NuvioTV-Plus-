package com.nuvio.tv.ui.screens.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester

/** UI thread only. Keep requesters for composed cells, including lazy layout prefetch. */
internal class PosterFocusRegistry {
    private val attached = mutableMapOf<String, FocusRequester>()
    val size get() = attached.size
    operator fun get(key: String?) = attached[key]

    @Composable
    fun requester(key: String): FocusRequester {
        val requester = remember(this, key) { FocusRequester() }
        DisposableEffect(this, key, requester) {
            attached[key] = requester
            onDispose {
                if (attached[key] === requester) attached.remove(key)
            }
        }
        return requester
    }
}
