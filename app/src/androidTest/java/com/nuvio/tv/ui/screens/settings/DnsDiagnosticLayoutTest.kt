package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.R
import com.nuvio.tv.core.network.CloudflareDns
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DnsDiagnosticLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun moreAddressesCanBeRevealedAndCollapsedWithoutRepeatingProbe() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val ips = listOf("192.0.2.1", "192.0.2.2", "192.0.2.3")
        val row = CloudflareDns.QueryProbe(CloudflareDns.QueryState.ADDRESSES, "1.1.1.1", 60, ips)
        compose.setContent { NuvioTheme { Column(Modifier.width(480.dp)) { DnsQueryResult("A", row) } } }
        val third = context.getString(R.string.dns_query_resolved_address, ips.last())
        fun pressRemote(label: Int) {
            val button = compose.onNodeWithText(context.getString(label))
            button.assertIsDisplayed().performSemanticsAction(SemanticsActions.RequestFocus)
            button.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.waitForIdle()
        }
        for (address in ips.take(2)) {
            compose.onNodeWithText(context.getString(R.string.dns_query_resolved_address, address)).assertIsDisplayed()
        }
        compose.onNodeWithText(third).assertDoesNotExist()
        pressRemote(R.string.dns_show_all)
        compose.onNodeWithText(third).assertIsDisplayed()
        pressRemote(R.string.dns_show_less)
        compose.onNodeWithText(third).assertDoesNotExist()
    }

    @Test fun longIpv6RouteDurationAndResolvedAddressFitTheDiagnostic() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val ipv6 = "2001:0db8:abcd:1234:abcd:1234:abcd:1234"
        val route = "2606:4700:4700::1111"
        val label = context.getString(R.string.dns_test_ipv6)
        val row = CloudflareDns.QueryProbe(CloudflareDns.QueryState.ADDRESSES, route, 1234, listOf(ipv6))
        val formattedRoute = context.getString(R.string.dns_query_alternate_route, route)
        val query = context.getString(R.string.dns_query_addresses, label, formattedRoute)
        val routeAndTime = context.getString(R.string.dns_query_duration, query, 1234)
        val address = context.getString(R.string.dns_query_resolved_address, ipv6)
        compose.setContent {
            NuvioTheme { Column(Modifier.width(480.dp)) { DnsQueryResult(label, row) } }
        }
        for (text in listOf(routeAndTime, address)) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertFalse(layouts.single().hasVisualOverflow)
        }
    }
}
