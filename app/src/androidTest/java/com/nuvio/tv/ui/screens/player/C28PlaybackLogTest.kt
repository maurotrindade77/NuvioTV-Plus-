package com.nuvio.tv.ui.screens.player

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test

class C28PlaybackLogTest {
    private val fixture = ProductionPlaybackRecoveryTest()
    @get:Rule val compose = fixture.compose

    @Test(timeout = 90_000)
    fun delayedHlsRetainsTheSameSessionAcrossBothReaders() = fixture.checkMediaDelay { controller ->
        val owner = controller.usageScope
        val tools = controller.playerSettingsDataStore.tvTools
        val session = controller.attemptDiagnostics.sessionId
        val record = runBlocking {
            withTimeout(8000) {
                var log = tools.readLogs(owner).find { it.id == session }
                while (log?.end == null) {
                    delay(50)
                    log = tools.readLogs(owner).find { it.id == session }
                }
                checkNotNull(log)
            }
        }
        check(record.end == "EXIT" && record.protocol == "HLS")
        check(record.kind == "LIVE" && record.preparations == 1 && record.reopens == 0)
        check(record.buffers >= 1 && record.waited > 0 && record.samples.isNotEmpty())
        check(record.facts.any { it.detail.startsWith("BUFFER ") && "windowMs=" in it.detail })
        check(record.facts.any { "waitMs=" in it.detail })
        check(record.facts.any { "inFlight=" in it.detail })
        check(record.attempts.single().id == recentPlaybackAttempts.read(controller.profileId).first().id)
        check("://" !in record.toString())
        android.util.Log.i("C18Lab", "log delayedHls=true buffers=${record.buffers} waitMs=${record.waited} samples=${record.samples.size}")
    }
}
