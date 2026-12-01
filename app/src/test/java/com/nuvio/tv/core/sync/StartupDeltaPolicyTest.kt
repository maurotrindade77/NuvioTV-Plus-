package com.nuvio.tv.core.sync

import com.nuvio.tv.data.local.StartupSyncState
import com.nuvio.tv.data.local.canUseStartupDelta
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupDeltaPolicyTest {
    private val userId = "returning-user"
    private val lastSnapshotAt = 1_000L
    private val recentSnapshot = StartupSyncState(userId, lastSnapshotAt, true)

    @Test
    fun recentPersistedSnapshotAllowsDeltaOnAProcessRestart() {
        assertTrue(recentSnapshot.canUseStartupDelta(userId, lastSnapshotAt + 60_000, true, false))
    }

    @Test
    fun missingExpiredOrFutureSnapshotRequiresCompleteSync() {
        assertFalse(StartupSyncState(null, 0L, false).canUseStartupDelta(userId, lastSnapshotAt, true, false))
        assertFalse(recentSnapshot.canUseStartupDelta(userId, lastSnapshotAt + 6 * 60 * 60 * 1_000L, true, false))
        assertFalse(recentSnapshot.canUseStartupDelta(userId, lastSnapshotAt - 1, true, false))
    }

    @Test
    fun differentAccountOrForcedSyncRequiresCompleteSync() {
        assertFalse(recentSnapshot.canUseStartupDelta("new-user", lastSnapshotAt, true, false))
        assertFalse(recentSnapshot.canUseStartupDelta(userId, lastSnapshotAt, true, true))
    }

    @Test
    fun profileSettingsCoverageIsRequiredOnlyWhenRequested() {
        val snapshot = recentSnapshot.copy(lastFullPullIncludedProfileSettings = false)
        assertFalse(snapshot.canUseStartupDelta(userId, lastSnapshotAt, true, false))
        assertTrue(snapshot.canUseStartupDelta(userId, lastSnapshotAt, false, false))
    }
}
