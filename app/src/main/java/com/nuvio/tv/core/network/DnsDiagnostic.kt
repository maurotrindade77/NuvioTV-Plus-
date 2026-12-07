package com.nuvio.tv.core.network

// Adapted from Nuvio Native Legacy by Mauro Trindade (GPL-3.0), revision 8425838a2.

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class DnsDiagnostic(
    private val launch: (() -> Unit) -> Unit = { task -> launcher.execute(task) }
) {
    enum class Phase { IDLE, RUNNING, DONE, NETWORK_CHANGED }
    enum class Outcome { WORKING, ONE_WITHOUT_ADDRESS, ONE_WITHOUT_RESPONSE, PARTIAL, NO_ADDRESSES, NO_RESPONSE }

    data class Snapshot(
        val attempt: Int = 0,
        val phase: Phase = Phase.IDLE,
        val result: CloudflareDns.Probe = CloudflareDns.Probe()
    )

    private val state = MutableStateFlow(Snapshot())
    val snapshots = state.asStateFlow()

    fun start(probe: () -> CloudflareDns.Probe) {
        val pending = synchronized(this) {
            val previous = state.value
            if (previous.phase == Phase.RUNNING) return
            val attempt = if (previous.attempt == Int.MAX_VALUE) 1 else previous.attempt + 1
            Snapshot(attempt, Phase.RUNNING).also { state.value = it }
        }
        try {
            launch run@{
                if (state.value !== pending) return@run
                val result = try {
                    probe()
                } catch (_: Exception) {
                    CloudflareDns.Probe()
                }
                finish(pending, result)
            }
        } catch (_: Exception) {
            finish(pending, CloudflareDns.Probe())
        }
    }

    @Synchronized
    private fun finish(pending: Snapshot, result: CloudflareDns.Probe) {
        if (state.value === pending) state.value = pending.copy(phase = Phase.DONE, result = result)
    }

    @Synchronized
    fun networkChanged() {
        val attempt = state.value.attempt
        if (attempt != 0) state.value = Snapshot(attempt, Phase.NETWORK_CHANGED)
    }

    companion object {
        // A network change invalidates any pending probe. Retain at most the
        // latest queued probe while the previous generation shuts down.
        private val launcher by lazy {
            ThreadPoolExecutor(
                1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(1),
                { task -> Thread(task, "nuvio-doh-test").apply { isDaemon = true } },
                ThreadPoolExecutor.DiscardOldestPolicy()
            ).apply { allowCoreThreadTimeOut(true) }
        }

        fun outcome(result: CloudflareDns.Probe): Outcome {
            val a = result.a
            val aaaa = result.aaaa
            return when {
                a.state == CloudflareDns.QueryState.ADDRESSES &&
                    aaaa.state == CloudflareDns.QueryState.ADDRESSES -> Outcome.WORKING
                a.state == CloudflareDns.QueryState.NO_ADDRESSES &&
                    aaaa.state == CloudflareDns.QueryState.NO_ADDRESSES -> Outcome.NO_ADDRESSES
                !a.responded && !aaaa.responded -> Outcome.NO_RESPONSE
                a.state == CloudflareDns.QueryState.ADDRESSES || aaaa.state == CloudflareDns.QueryState.ADDRESSES ->
                    if (a.responded && aaaa.responded) Outcome.ONE_WITHOUT_ADDRESS else Outcome.ONE_WITHOUT_RESPONSE
                else -> Outcome.PARTIAL
            }
        }
    }
}
