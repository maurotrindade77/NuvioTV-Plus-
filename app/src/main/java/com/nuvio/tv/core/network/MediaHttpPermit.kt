package com.nuvio.tv.core.network

import okhttp3.Call

/** One playback owns this grant and revokes the calls that captured it when the source changes. */
internal class MediaHttpPermit {
    @Volatile var active = true
        private set
    private val calls = mutableSetOf<Call>()

    fun start(call: Call) {
        val registered = synchronized(calls) { active && calls.add(call) }
        if (!registered && !active) call.cancel()
    }

    fun finish(call: Call) {
        synchronized(calls) { calls.remove(call) }
    }

    fun revoke() {
        val pending = synchronized(calls) {
            active = false
            calls.toList().also { calls.clear() }
        }
        pending.forEach(Call::cancel)
    }
}
