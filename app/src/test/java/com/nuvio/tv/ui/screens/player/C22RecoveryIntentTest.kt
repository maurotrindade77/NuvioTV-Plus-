package com.nuvio.tv.ui.screens.player

import org.junit.Assert.*
import org.junit.Test

class C22RecoveryIntentTest {
    @Test fun lateResolutionAfterCommandsOrOriginalFrameIsRejected() {
        for (position in listOf(91000, 151000)) {
            val serial = 1
            val afterSeek = serial + 1
            assertFalse(canContinueRecovery(afterSeek == serial, position > 120000, false, false))
        }
        assertFalse(canContinueRecovery(true, false, true, true))
        assertFalse(canContinueRecovery(true, true, false, false))
        assertTrue(canContinueRecovery(true, false, false, true))
    }
    @Test fun compareWithCheckpointInsteadOfLastPoll() {
        for (ms in -1L..1L) assertFalse(usefulProgress(120000+ms,128000-ms,120000,128000))
        assertTrue(usefulProgress(120000,128250,120000,128000))
        assertTrue(usefulProgress(120250,128000,120000,128000))
    }
}
