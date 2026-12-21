package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.network.sourceRetryAfterMs
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import java.io.File
import org.junit.Test

class Prazo {
    private fun incident() = PlaybackRecoveryIncident(
        PlaybackHttpPolicy(PlaybackHttpMode.ALLOW), RenewalResume(null,false),
        "https://fixture.invalid/live.m3u8",
        PlaybackRecoveryFailure("test",RejectedMediaResource.SEGMENT,404,false,false,true)
    )

    // Times are elapsed milliseconds since the failed response. The fixed gaps
    // include observed delays between onLoadError and onPlayerError, rounded only
    // by the source log. The Retry-After values here are hypothetical.
    @Test fun testDeadlines() {
        val f=File("prazos.csv")
        f.writeText("atraso_fatal_ms,prazo_ms,sem_cabecalho_ms,repasse_ingenuo_ms,vencimento_ms,cedo_ms,excesso_ingenuo_ms\n")
        for (delay in listOf(0L,7L,7657L,7877L,15797L,32000L)) {
            for (header in listOf("1","8","30")) {
                val limit=checkNotNull(sourceRetryAfterMs(header))
                val missing=incident()
                val naive=incident().apply { deferForServer(delay,limit) }
                val timed=incident().apply { deferForServer(0,limit) }
                val early=delay+missing.delayMs(delay)
                val late=delay+naive.delayMs(delay)
                val exact=delay+timed.delayMs(delay)
                check(exact==maxOf(limit,delay+2000))
                check(exact in early..late)
                f.appendText("$delay,$limit,$early,$late,$exact,${exact-early},${late-exact}\n")
            }
        }
        // A smaller competing delay must not erase a later deadline.
        val c=incident()
        c.deferForServer(100,30000)
        c.deferForServer(9100,8000)
        check(c.delayMs(10100)==20000L)
        check(c.delayMs(30101)==2000L)
    }
}
