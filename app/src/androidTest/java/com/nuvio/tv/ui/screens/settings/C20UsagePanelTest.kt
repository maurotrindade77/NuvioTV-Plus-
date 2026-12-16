package com.nuvio.tv.ui.screens.settings

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.data.local.*
import com.nuvio.tv.ui.screens.player.AttemptDns
import com.nuvio.tv.ui.screens.player.AttemptEngine
import com.nuvio.tv.ui.screens.player.recentPlaybackAttempts
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class C20UsagePanelTest {
    @get:Rule val compose = createComposeRule()
    private fun key(code: Int) {
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
        SystemClock.sleep(280)
        compose.waitForIdle()
    }
    private fun row(label: String) {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
        compose.onNodeWithText(label).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    @Test fun confirmationsAndScope() {
        val interval = PlaybackUsageMeter.AppInterval(1,2,40,5,"A")
        val a = LiveScope(1,"A","a",0)
        assertNull(visibleInterval(a.copy(account="B"),interval))
        assertNull(visibleInterval(a.copy(profile=2),interval))
        assertEquals(interval,visibleInterval(a,interval))
        val actions = mutableListOf<String>()
        var scope by mutableStateOf(a)
        compose.setContent {
            PortugueseFixture {
                key(scope) {
                    UsageContent(UsageReport(null,emptyList(),emptyList(),false),true,false,
                        {}, { actions.add(if (it) "titles" else "profile") },{},
                        visibleInterval(scope,interval), { actions.add("interval") })
                }
            }
        }
        row("Aplicativo nesta TV · Último intervalo observado")
        compose.onNodeWithText("Recebidos 40 B",substring=true).assertExists()
        key(KeyEvent.KEYCODE_BACK)
        for ((label,action) in listOf("Limpar títulos e manter os totais" to "titles",
            "Apagar consumo deste perfil" to "profile", "Limpar intervalo observado do app" to "interval")) {
            val before = actions.size
            row(label)
            compose.onNodeWithText("Voltar").performSemanticsAction(SemanticsActions.OnClick)
            assertEquals(before,actions.size)
            row(label)
            compose.onNodeWithText("Confirmar exclusão").performSemanticsAction(SemanticsActions.OnClick)
            assertEquals(action, actions.last())
        }
        row("Apagar consumo deste perfil")
        compose.runOnIdle { scope = a.copy(account="B",generation=1) }
        compose.onNodeWithText("Confirmar exclusão").assertDoesNotExist()
        assertEquals(3,actions.size)
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(20)
        compose.onAllNodesWithText("Aplicativo nesta TV",substring=true).assertCountEquals(0)
    }

    @Test fun c21LocalCorrelationAndMissingTitle() {
        val since = System.currentTimeMillis()
        val record = recentPlaybackAttempts.open(8033,AttemptEngine.MEDIA3,AttemptDns.SYSTEM,"a21bcdefg")
        record.bindVisit("synthetic")
        record.close()
        val item = UsageItem("synthetic",since,"—","Origem",true,879728297L,2369000L,2,false,true,2373368L)
        compose.setContent {
            PortugueseFixture {
                UsageContent(UsageReport(since,emptyList(),listOf(item),false),true,false,{}, {}, {},profile=8033)
            }
        }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithText("Título indisponível").assertIsDisplayed()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithText("Sessão a21bcdef",substring=true).assertExists()
        compose.onNodeWithText("2,97 Mbps",substring=true).assertExists()
        compose.onAllNodesWithText("Medido · Medido",substring=true).assertCountEquals(0)
        key(KeyEvent.KEYCODE_BACK)
    }

    @Test fun emptyAndOneAndTenDetails() {
        val today = LocalDate.now()
        val since = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        var count by mutableIntStateOf(0)
        compose.setContent {
            PortugueseFixture {
                val visits = List(count) { UsageItem("i$it",since,"Teste $it","Origem",false,
                    12_000_000,8000,1,false,true,12000) }
                UsageContent(UsageReport(since,emptyList(),visits,false),true,false,{}, {}, {})
            }
        }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithText("Voltar").assertIsDisplayed()
        key(KeyEvent.KEYCODE_BACK)
        for (n in listOf(1,10)) {
            compose.runOnIdle { count=n }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.onNodeWithText("Teste 0").assertIsDisplayed()
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.onNodeWithText("8,00 Mbps",substring=true).assertExists()
            key(KeyEvent.KEYCODE_BACK)
            compose.onNodeWithText("Teste 0").assertIsDisplayed()
            key(KeyEvent.KEYCODE_BACK)
        }
        val month = today.minusMonths(1).format(java.time.format.DateTimeFormatter.ofPattern("MM/yyyy"))
        row("$month · Sem dados")
        compose.onAllNodesWithText("0 bytes recebidos",substring=true).assertCountEquals(0)
    }
}
