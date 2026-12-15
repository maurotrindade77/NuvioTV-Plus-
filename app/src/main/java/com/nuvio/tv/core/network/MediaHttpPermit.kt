package com.nuvio.tv.core.network

import okhttp3.Call

internal enum class MediaHttpPermitState { ABSENT, ACTIVE, POLICY_CHANGED, POLICY_REVOKED, ATTEMPT_ENDED }

internal enum class MediaConnectionPhase { DNS_START, DNS_END, CONNECT, TLS_START, TLS_END, HEADERS }

internal fun interface MediaConnectionTrace {
    fun network(phase: MediaConnectionPhase, status: Int?)
}

internal data class MediaHttpAccess(
    val permit: MediaHttpPermit? = null,
    val generation: Long? = null,
    val capturedMode: String? = null,
    val resource: String? = null,
    val usage: androidx.media3.datasource.TransferListener? = null,
    val transportOwner: MediaHttpPermit? = permit,
    val connectionTrace: (() -> MediaConnectionTrace?)? = null,
) {
    fun describe() = MediaHttpAccessSnapshot(generation, capturedMode, permit?.state ?: MediaHttpPermitState.ABSENT, resource)

    companion object {
        val STRICT = MediaHttpAccess()
    }
}

internal data class MediaHttpAccessSnapshot(
    val generation: Long?,
    val capturedMode: String?,
    val permitState: MediaHttpPermitState,
    val resource: String?,
) {
    fun safeDetails(): String = "factory=${generation ?: "?"} captured=${capturedMode ?: "?"} " +
        "permit=$permitState resource=${resource ?: "?"}"
}

/** One playback owns this grant and revokes the calls that captured it when the source changes. */
internal class MediaHttpPermit(private val policyIsCurrent: () -> Boolean = { true }) {
    @Volatile private var revocation: MediaHttpPermitState? = null
    private var ended = false
    private var usedHttp = false
    private val calls = mutableSetOf<Call>()

    val state: MediaHttpPermitState get() = revocation ?: if (policyIsCurrent()) {
        MediaHttpPermitState.ACTIVE
    } else {
        MediaHttpPermitState.POLICY_CHANGED
    }
    val active: Boolean get() = state == MediaHttpPermitState.ACTIVE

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
            revocation = if (all) MediaHttpPermitState.ATTEMPT_ENDED else revocation ?: MediaHttpPermitState.POLICY_REVOKED
            if (!all && !usedHttp) return false
            ended = true
            calls.toList().also { calls.clear() }
        }
        pending.forEach(Call::cancel)
        return true
    }
}
