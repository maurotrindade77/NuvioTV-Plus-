package com.nuvio.tv.ui.screens.player

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.core.network.OriginProgress
import com.nuvio.tv.core.network.OriginStatus
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.stream.*
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

internal fun screenshotC32(name: String) {
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    SystemClock.sleep(250)
    val image = checkNotNull(automation.takeScreenshot())
    val (out, input) = automation.executeShellCommandRw("dd of=/data/local/tmp/c32-$name.png bs=65536")
    ParcelFileDescriptor.AutoCloseInputStream(out).use { result ->
        ParcelFileDescriptor.AutoCloseOutputStream(input).use {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        result.readBytes()
    }
    image.recycle()
}

internal fun sourcesC32(key: String, count: Int, addon: String = "Shared") = List(count) { row ->
    Stream("$key${row + 1} 720p", null, "Audio PT-BR", "https://example.invalid/$key/$row",
        null, null, null, null, null, addon, null, addonSourceKey = key, responseIndex = row)
}

// Same source compiled against both the C31 tag and the candidate. Synthetic data only.
@RunWith(AndroidJUnit4::class)
class C32HeaderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun visualControl() {
        val names = listOf("Sessão Fechada", "Meteor", "BestCine", "Torrentio TB com um nome muito longo")
        val keys = listOf("A", "B", "C", "D")
        val sizes = listOf(10, 1, 58, 57)
        val input = keys.flatMapIndexed { i, key -> sourcesC32(key, sizes[i], names[i]) }
        val statuses = MutableStateFlow(keys.mapIndexed { i, k -> OriginProgress(k, names[i], OriginStatus.READY) })
        var searching by mutableStateOf(true)
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.CenterEnd) {
                    Box(Modifier.width(520.dp).fillMaxHeight().background(NuvioTheme.colors.BackgroundElevated)
                        .padding(16.dp)) {
                        ManualSourceBrowser(SourceSurface.CURRENT, 32, input, 1, emptyList(), statuses,
                            searching, null, null, {}, {}, {}, { _, _ -> error("unexpected selection") },
                            onBack = {}, active = 69, summary = "Sessão Fechada · 720p HD · Dublado · PT")
                    }
                }
            }
        }
        val trial = InstrumentationRegistry.getArguments().getString("trial").orEmpty()
        val rawIndex = if (trial.endsWith("-A")) 69 else 0
        compose.onNodeWithTag("manual-card-$rawIndex").assertIsFocused().assertIsDisplayed()
        compose.onNodeWithTag("manual-origin-0").assertIsSelected()
        screenshotC32("search")
        compose.runOnIdle { searching = false }
        compose.onNodeWithTag("manual-card-$rawIndex").assertIsFocused()
        screenshotC32("ready")
    }
}
