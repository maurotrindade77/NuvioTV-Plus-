package com.nuvio.tv.core.network

import okhttp3.Call

/** One playback owns this grant and revokes the calls that captured it when the source changes. */
internal class MediaHttpPermit(private val policyIsCurrent: () -> Boolean = { true }) {
    @Volatile private var httpEnabled = true
    private var ended = false
    private var usedHttp = false
    private val calls = mutableSetOf<Call>()

    val active: Boolean get() = httpEnabled && policyIsCurrent()

    fun authorizeHttp(): Boolean = synchronized(calls) {
        if (!active) return false
        usedHttp = true
        true
    }

    fun start(call: Call) {
        val cancel = synchronized(calls) {
            if (ended) true else {
                calls.add(call)
                false
            }
        }
        if (cancel) call.cancel()
    }

    fun finish(call: Call) {
        synchronized(calls) { calls.remove(call) }
    }

    fun revoke() {
        stopCalls(all = true)
    }

    /** A policy change can leave healthy HTTPS loads alone if this grant never admitted HTTP. */
    fun revokeHttpAccess(): Boolean = stopCalls(all = false)

    private fun stopCalls(all: Boolean): Boolean {
        val pending = synchronized(calls) {
            httpEnabled = false
            if (!all && !usedHttp) return false
            ended = true
            calls.toList().also { calls.clear() }
        }
        pending.forEach(Call::cancel)
        return true
    }
}
