package com.nuvio.tv.ui.screens.downloads

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.core.offline.LocalVideos
import com.nuvio.tv.data.local.LiveScope
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class C52OfflineAndroidTest {
    @get:Rule val rule = createComposeRule()

    @Test fun privateCopySurvivesReopenAndRendersWithOnlyLocalData() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val dir = File(inst.targetContext.cacheDir,"offline-${System.nanoTime()}")
        val owner = LiveScope(2,"fixture","test",0)
        val mounted = mutableStateOf(true)
        val rendered = AtomicBoolean()
        try {
            val bytes = inst.context.assets.open("c17-vod.mp4").use { it.readBytes() }
            val saved = LocalVideos(dir,owner).save("Teste C52",bytes.size.toLong(),bytes.inputStream(),{},{_,_->})
            assertTrue(LocalVideos(dir,owner.copy(profile=1)).list().isEmpty())
            val reopened = LocalVideos(dir,owner.copy(generation=1))
            assertArrayEquals(bytes,reopened.list().single().file.readBytes())
            rule.setContent {
                if (mounted.value) OfflineShelf(reopened, {}, { rendered.set(true) })
            }
            rule.waitUntil(10_000) { rule.onAllNodesWithText("Teste C52").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Teste C52").performClick()
            rule.waitUntil(30_000) { rendered.get() }
            rule.runOnIdle { mounted.value = false }
            rule.waitForIdle()
            assertTrue(reopened.remove(saved))
            assertTrue(reopened.list().isEmpty())
        } finally {
            mounted.value = false
            dir.deleteRecursively()
        }
    }
}
