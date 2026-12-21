package com.nuvio.tv.ui.screens.settings

import android.os.SystemClock
import android.os.ParcelFileDescriptor
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.data.local.*
import org.junit.Rule
import org.junit.Test

internal fun syntheticLog() = PlaybackLog(
    id="01234567", visit="a", version="C28", device="Fixture", started=System.currentTimeMillis(),
    duration=150000, kind="LIVE", protocol="HLS", end=null, attempts=emptyList(), preparations=1,
    facts=listOf(LogFact(60000,1,"USER MARK")),
    samples=(30..90).map { LogSample(it*1000L,1,"PLAY",1000L*it,5000,12,13,4096) },
    omitted=0, buffers=2, waited=5232, marks=1, recovered=0, format="—", decoder="—",
    audio="—", subtitle="—", dropped=null, underruns=null, loads="", resources="",
    contextPending=true, sequence=1,
)

class C28LogReaderTest {
    @get:Rule val compose = createComposeRule()
    private fun press(code: Int) {
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
        SystemClock.sleep(240)
        compose.waitForIdle()
    }
    private fun waitFor(text: String) {
        compose.waitUntil(8000) {
            compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }
    private fun click(text: String) {
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun capture(name: String) {
        compose.waitForIdle()
        SystemClock.sleep(500)
        instrumentation.waitForIdleSync()
        val automation = instrumentation.uiAutomation
        val bitmap = checkNotNull(automation.takeScreenshot())
        val (out, input) = automation.executeShellCommandRw("dd of=/data/local/tmp/c28-$name.png bs=65536")
        ParcelFileDescriptor.AutoCloseInputStream(out).use { output ->
            ParcelFileDescriptor.AutoCloseOutputStream(input).use { stream ->
                check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream))
            }
            output.readBytes()
        }
        bitmap.recycle()
    }

    @Test fun photoPagesAndNamesAreScopedToSelectedSession() {
        val first = syntheticLog()
        val second = first.copy(id="89abcdef", visit="b", version="C27", end="EXIT")
        val item = UsageItem("a",first.started,"Título local","Teste",true,512,60,1,false,true)
        var cleared = false
        compose.setContent {
            PortugueseFixture { PlaybackLogSheet(listOf(first, second), listOf(item), false, {}, { cleared=true }) }
        }
        waitFor("5,232 s")
        compose.onNodeWithText("Título local",substring=true).assertDoesNotExist()
        capture("summary")
        compose.onNodeWithText("Fechar").assertIsFocused()
        repeat(3) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        compose.onNodeWithText("Seguinte").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor("USER MARK")
        capture("marks")
        click("Ajuda")
        press(KeyEvent.KEYCODE_BACK)
        waitFor("USER MARK")
        click("Mostrar nomes")
        waitFor("Título local")
        click("Próxima sessão")
        waitFor("89abcdef")
        compose.onNodeWithText("Título local",substring=true).assertDoesNotExist()
        compose.onNodeWithText("Mostrar nomes").assertExists()
        click("Limpar")
        press(KeyEvent.KEYCODE_BACK)
        compose.runOnIdle { check(!cleared) }
        click("Limpar")
        click("Confirmar exclusão")
        compose.runOnIdle { check(cleared) }
    }
}
