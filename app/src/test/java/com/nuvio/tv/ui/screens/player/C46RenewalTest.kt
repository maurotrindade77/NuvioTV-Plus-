package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.domain.repository.AddonSourceRenewal
import com.nuvio.tv.domain.repository.RejectedAddonSource
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class C46RenewalTest {
    @Test fun identicalRenewalsShareOnlyActiveWorkAndSurviveOneCancelledReader() = runTest {
        val flights = PlaybackRenewals()
        val input = RejectedAddonSource(1, "movie", "fixture", null, null, "Lab", "A", "example")
        val policy = Any()
        var calls = 0
        suspend fun fetch(source: RejectedAddonSource = input, attempt: Long = 1, mode: Any = policy) =
            flights.run(this, source, attempt, 0, mode, null) {
                ++calls
                delay(200)
                AddonSourceRenewal(httpStatus = 200)
            }
        val readers = List(3) { async { fetch() } }
        runCurrent()
        readers.first().cancel()
        val separate = listOf(async { fetch(input.copy(profileId = 2)) },
            async { fetch(input.copy(addonSourceKey = "B")) }, async { fetch(attempt = 2) },
            async { fetch(mode = Any()) }, async { fetch(input.copy(videoId = "other")) })
        assertTrue((readers.drop(1) + separate).awaitAll().all { it.httpStatus == 200 })
        assertEquals(6, calls)
        fetch()
        assertEquals(7, calls)
    }
}
