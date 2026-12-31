package com.nuvio.tv.ui.screens.downloads

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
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

    @Test fun failedLocalPlaybackRefreshesTheVisibleShelf() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val dir = File(inst.targetContext.cacheDir, "missing-${System.nanoTime()}")
        val store = LocalVideos(dir, LiveScope(1, "fixture", "test", 0))
        val mounted = mutableStateOf(true)
        try {
            val bytes = ByteArray(2048).also { "ftyp".toByteArray().copyInto(it, 4) }
            val video = store.save("Teste ausente", bytes.size.toLong(), bytes.inputStream(), {}, { _, _ -> })
            video.remember(75_000L)
            rule.setContent { if (mounted.value) OfflineShelf(store, {}) }
            rule.waitUntil(10_000) { rule.onAllNodesWithText("Do início").fetchSemanticsNodes().isNotEmpty() }
            // Reproduce a file going away after the shelf snapshot but before opening.
            assertTrue(store.remove(video))
            val item = rule.onNodeWithText(video.title)
            item.performSemanticsAction(SemanticsActions.RequestFocus)
            item.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            rule.waitUntil(30_000) {
                rule.onAllNodesWithText("Não foi possível reproduzir este arquivo na TV.").fetchSemanticsNodes().isNotEmpty() &&
                    rule.onAllNodesWithText(video.title).fetchSemanticsNodes().isEmpty()
            }
            rule.onNodeWithText("Do início").assertDoesNotExist()
            rule.onNodeWithText("Fechar").assertIsFocused()
        } finally {
            mounted.value = false
            rule.waitForIdle()
            dir.deleteRecursively()
        }
    }

    @Test fun downloadControlsFilterAndSortWithoutChangingFiles() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val dir = File(inst.targetContext.cacheDir,"filter-${System.nanoTime()}")
        val store = LocalVideos(dir, LiveScope(1,"fixture","test",0))
        val mounted = mutableStateOf(true)
        fun click(label: String) {
            rule.waitUntil(10_000) { rule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
            val button = rule.onNodeWithText(label)
            button.performSemanticsAction(SemanticsActions.RequestFocus)
            button.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            rule.waitForIdle()
        }
        try {
            fun save(name: String, bytes: Int) = store.save(name, bytes.toLong(),
                ByteArray(bytes).also { "ftyp".toByteArray().copyInto(it, 4) }.inputStream(), {}, { _, _ -> })
            val first = save("Vídeo maior", 2048)
            first.remember(75_000L)
            val second = save("Vídeo novo", 1024)
            rule.setContent { if (mounted.value) OfflineShelf(store, {}) }
            click("Em andamento (1)")
            rule.onNodeWithText("Vídeo maior").assertExists()
            rule.onNodeWithText("Vídeo novo").assertDoesNotExist()
            click("Mostrar todos")
            click("Maiores primeiro")
            rule.onNodeWithText("Mais recentes").assertExists()
            rule.onNodeWithText("Vídeo maior").assertExists()
            assertEquals(setOf(first, second), store.list().toSet())
            assertEquals(75_000L, first.position())
        } finally {
            mounted.value = false
            rule.waitForIdle()
            dir.deleteRecursively()
        }
    }

    @Test fun savedVideoCanRestartFromTheBeginningUsingTheRemote() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val dir = File(inst.targetContext.cacheDir,"restart-${System.nanoTime()}")
        val store = LocalVideos(dir, LiveScope(1,"fixture","test",0))
        val mounted = mutableStateOf(true)
        val rendered = AtomicBoolean()
        try {
            val bytes = inst.context.assets.open("c17-vod.mp4").use { it.readBytes() }
            val video = store.save("Teste C53", bytes.size.toLong(), bytes.inputStream(), {}, { _, _ -> })
            video.remember(125_000)
            rule.setContent {
                if (mounted.value) OfflineShelf(store, {}, { rendered.set(true) })
            }
            rule.waitUntil(10_000) { rule.onAllNodesWithText("Do início").fetchSemanticsNodes().isNotEmpty() }
            val restart = rule.onNodeWithText("Do início")
            restart.performSemanticsAction(SemanticsActions.RequestFocus)
            restart.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            rule.waitUntil(30_000) { rendered.get() }
            rule.runOnIdle { mounted.value = false }
            rule.waitForIdle()
            rule.waitUntil(8_000) { video.position() in 0L..30_000L }
        } finally {
            mounted.value = false
            dir.deleteRecursively()
        }
    }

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
            // TV Material's button handles DPAD_CENTER. A touch injection need not activate it.
            val video = rule.onNodeWithText("Teste C52")
            video.performSemanticsAction(SemanticsActions.RequestFocus)
            video.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithText("Teste C52").fetchSemanticsNodes().isEmpty()
            }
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
