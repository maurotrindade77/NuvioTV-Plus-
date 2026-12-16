package com.nuvio.tv.ui.screens.settings

import android.graphics.Bitmap
import android.content.res.Configuration
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import java.util.Locale
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.data.local.*
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

@Composable
internal fun PortugueseFixture(content: @Composable () -> Unit) {
    val large = InstrumentationRegistry.getArguments().getString("trial").orEmpty().contains("large")
    val config = Configuration(LocalConfiguration.current).apply {
        setLocale(Locale.forLanguageTag("pt-BR"))
        fontScale = if (large) 1.25f else 1f
    }
    val context = LocalContext.current.createConfigurationContext(config)
    check(context.getString(com.nuvio.tv.R.string.usage_recent) == "Últimos 10 assistidos")
    CompositionLocalProvider(androidx.compose.ui.platform.LocalResources provides context.resources,
        LocalContext provides context, LocalConfiguration provides config,
        LocalDensity provides Density(LocalDensity.current.density,config.fontScale)) {
        NuvioTheme { content() }
    }
}

class C19UsagePanelTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun capture(name: String) {
        compose.waitForIdle()
        SystemClock.sleep(500)
        instrumentation.waitForIdleSync()
        val automation = instrumentation.uiAutomation
        val bitmap = checkNotNull(automation.takeScreenshot())
        val (out, input) = automation.executeShellCommandRw("dd of=/data/local/tmp/c19-$name.png bs=65536")
        ParcelFileDescriptor.AutoCloseInputStream(out).use { output ->
            ParcelFileDescriptor.AutoCloseOutputStream(input).use { stream ->
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
            output.readBytes()
        }
        bitmap.recycle()
    }

    @Test fun navigateHistoryDetailAndMonths() {
        val now = System.currentTimeMillis()
        val days = List(12) { UsageDay(LocalDate.now().minusMonths(it.toLong()), 920_000_000L / (it+1), 0, it==3) }
        val visits = List(10) {
            UsageItem("test-$it", now - it*900000L, "Canal de teste $it", "Laboratório",true,
                125000000L, 750000, 2, false,true, 800000L)
        }
        val report = UsageReport(now - 370L*86400000,days,visits,false)
        compose.setContent { PortugueseFixture { UsageContent(report,true,false,{}, {}, {}) } }
        fun key(code: Int) {
            compose.waitForIdle()
            instrumentation.sendKeyDownUpSync(code)
            SystemClock.sleep(240)
        }
        compose.onNodeWithText("Últimos 10 assistidos").assertIsDisplayed()
        capture("summary")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithText("Canal de teste 0").assertIsDisplayed()
        capture("history")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        capture("detail")
        key(KeyEvent.KEYCODE_BACK)
        key(KeyEvent.KEYCODE_BACK)
        repeat(10) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
        capture("months")
        val month = LocalDate.now().minusMonths(4).format(java.time.format.DateTimeFormatter.ofPattern("MM/yyyy"))
        compose.onNodeWithText("$month · ", substring = true).assertIsDisplayed()
    }
}
