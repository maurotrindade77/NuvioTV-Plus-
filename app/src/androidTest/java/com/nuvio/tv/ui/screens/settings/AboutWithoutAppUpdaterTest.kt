package com.nuvio.tv.ui.screens.settings

import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.R
import com.nuvio.tv.core.build.AppFeaturePolicy
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class AboutWithoutAppUpdaterTest {
    @get:Rule val compose = createComposeRule()

    @Test fun aboutKeepsTheVersionAndDpadReachesCredits() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val first = FocusRequester()
        var opened = ""
        compose.setContent {
            NuvioTheme {
                AboutSettingsContent(
                    initialFocusRequester = first,
                    onNavigateToSupportersContributors = { opened = "contributors" },
                    onNavigateToLicensesAttributions = { opened = "licenses" }
                )
            }
        }

        compose.onNodeWithText(context.getString(R.string.about_version, BuildConfig.VERSION_NAME)).assertExists()
        compose.onAllNodes(hasClickAction()).assertCountEquals(if (AppFeaturePolicy.supportNuvioEnabled) 3 else 2)
        compose.runOnIdle { first.requestFocus() }
        compose.onNodeWithText(context.getString(R.string.about_privacy_policy))
            .assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        if (AppFeaturePolicy.supportNuvioEnabled) {
            val contributors = compose.onNodeWithText(context.getString(R.string.support_nuvio_name))
            contributors.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.runOnIdle { assertEquals("contributors", opened) }
            contributors.performKeyInput { pressKey(Key.DirectionDown) }
        }
        compose.onNodeWithText(context.getString(R.string.about_licenses_attributions))
            .assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals("licenses", opened) }
    }

    @Suppress("DEPRECATION")
    @Test fun legacyCallbacksCannotResolveButChannelSyncAndExternalSubtitlesRemainAvailable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = context.packageManager
        val flags = PackageManager.MATCH_DISABLED_COMPONENTS
        for (receiver in listOf("UpdateInstallResultReceiver", "UpdateRelaunchReceiver")) {
            val component = ComponentName(context.packageName, "com.nuvio.tv.updater.$receiver")
            assertThrows(PackageManager.NameNotFoundException::class.java) { manager.getReceiverInfo(component, flags) }
        }
        val job = ComponentName(context.packageName, "com.nuvio.tv.updater.UpdateJobService")
        assertThrows(PackageManager.NameNotFoundException::class.java) { manager.getServiceInfo(job, flags) }

        val permissions = manager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty().toSet()
        assertFalse("android.permission.REQUEST_INSTALL_PACKAGES" in permissions)
        assertFalse("android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION" in permissions)
        assertTrue("android.permission.RECEIVE_BOOT_COMPLETED" in permissions)
        val syncReceiver = ComponentName(context.packageName, "com.nuvio.tv.core.sync.androidtv.TvChannelBootReceiver")
        assertTrue(manager.getReceiverInfo(syncReceiver, flags).enabled)
        assertTrue(manager.resolveContentProvider("${context.packageName}.fileprovider", 0)?.enabled == true)
    }
}
