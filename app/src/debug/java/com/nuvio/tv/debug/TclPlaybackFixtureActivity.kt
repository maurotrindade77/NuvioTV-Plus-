package com.nuvio.tv.debug

import androidx.activity.ComponentActivity
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.DeviceLocalPlayerPreferences
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Hosts real player tests without the launcher, account flow, or idle screen. */
@AndroidEntryPoint
class TclPlaybackFixtureActivity : ComponentActivity() {
    @Inject lateinit var stores: com.nuvio.tv.data.local.ProfileDataStoreFactory
    @Inject lateinit var profileManager: ProfileManager
    @Inject lateinit var playerPreferences: DeviceLocalPlayerPreferences
}
