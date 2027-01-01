package com.nuvio.tv.ui.screens.downloads

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.core.offline.LocalVideos
import com.nuvio.tv.core.offline.SaveFailure
import com.nuvio.tv.core.offline.SaveIssue
import com.nuvio.tv.core.offline.VideoTransfer
import com.nuvio.tv.core.offline.hasOfflineMedia
import com.nuvio.tv.data.local.LiveScope
import com.nuvio.tv.domain.model.Stream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class C54MediaAndroidTest {
    @get:Rule val rule = createComposeRule()
    private val assets get() = InstrumentationRegistry.getInstrumentation().context.assets

    private fun withFile(block: (File) -> Unit) {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val file = File.createTempFile("offline-test-", "", cache)
        try {
            block(file)
        } finally {
            file.delete()
        }
    }

    @Test fun acceptsVideoWithoutExtensionAndRejectsItsHeaderAlone() = withFile { file ->
        assets.open("c17-vod.mp4").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        assertTrue(hasOfflineMedia(file))
        RandomAccessFile(file, "rw").use { it.setLength(100) }
        assertFalse(hasOfflineMedia(file))
    }

    @Test fun recognizesAudioOnlyPcmWithoutAFileSuffix() = withFile { file ->
        // One second of silent mono, 8 kHz, 16-bit PCM.
        val samples = 16_000
        val wav = ByteBuffer.allocate(44 + samples).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + samples).put("WAVEfmt ".toByteArray())
            putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
            put("data".toByteArray()).putInt(samples)
        }
        file.writeBytes(wav.array())
        assertTrue(hasOfflineMedia(file))
    }

    @Test fun rejectsErrorResponsesAndPlaylistsAsStandaloneMedia() = withFile { file ->
        for (content in listOf("", "<html>login</html>", """{"error":"expired"}""",
            "#EXTM3U\n#EXTINF:1,\none.ts", "<MPD><Period/></MPD>")) {
            file.writeText(content)
            assertFalse(hasOfflineMedia(file))
        }
    }

    @Test fun chunkedHttpVideoRendersAfterSourceShutdown() {
        val requests = downloadAndRender("opaque") { path ->
            if (path == "opaque") MockResponse().setHeader("Content-Type", "application/octet-stream")
                .setChunkedBody(asset("c17-vod.mp4"), 16 * 1024) else null
        }
        assertTrue(requests.contains("opaque"))
    }

    @Test fun finiteHlsRendersAfterSourceShutdown() {
        val requests = downloadAndRender("movie.m3u8") { path ->
            when (path) {
                "movie.m3u8" -> MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl")
                    .setBody("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:9\n" +
                        "#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:9.0,\nlow.ts\n#EXT-X-ENDLIST\n")
                "low.ts" -> MockResponse().setHeader("Content-Type", "video/mp2t").setBody(asset("c17-low.ts"))
                else -> null
            }
        }
        assertTrue(requests.containsAll(listOf("movie.m3u8", "low.ts")))
    }

    @Test fun hlsMasterChoosesHighestBandwidthAndRendersOffline() {
        val requests = downloadAndRender("master.m3u8") { path ->
            when (path) {
                "master.m3u8" -> hls("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=120000\nsmall.m3u8\n" +
                    "#EXT-X-STREAM-INF:BANDWIDTH=400000\nselected.m3u8\n")
                "selected.m3u8" -> hls("#EXTM3U\n#EXT-X-TARGETDURATION:9\n#EXTINF:9,\nclip.ts\n#EXT-X-ENDLIST\n")
                "clip.ts" -> MockResponse().setHeader("Content-Type", "video/mp2t").setBody(asset("c17-low.ts"))
                else -> null
            }
        }
        assertEquals(listOf("master.m3u8", "selected.m3u8", "clip.ts"), requests)
    }

    @Test fun rejectsOngoingAndEncryptedPlaylistsAndRemovesPartialPackages() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val dir = File(cache, "reject-media-${System.nanoTime()}")
        val store = LocalVideos(dir, LiveScope(1, "fixture", "test", 0))
        val requests = ConcurrentLinkedQueue<String>()
        val open = "#EXTM3U\n#EXT-X-TARGETDURATION:9\n#EXTINF:9,\nclip.ts\n"
        try {
            MockWebServer().use { server ->
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val path = request.requestUrl!!.pathSegments.last()
                        requests.add(path)
                        return when (path) {
                            "live.m3u8" -> hls(open)
                            "encrypted.m3u8" -> hls(open + "#EXT-X-KEY:METHOD=AES-128,URI=\"key\"\n" +
                                "#EXTINF:9,\nsecret.ts\n#EXT-X-ENDLIST\n")
                            "clip.ts" -> MockResponse().setBody(asset("c17-low.ts"))
                            "live.mpd" -> MockResponse().setHeader("Content-Type", "application/dash+xml")
                                .setBody(asset("c20/test.mpd").readUtf8().replace("type=\"static\"", "type=\"dynamic\""))
                            else -> MockResponse().setResponseCode(404)
                        }
                    }
                }
                for ((name, expected) in listOf("live.m3u8" to SaveIssue.LIVE,
                    "live.mpd" to SaveIssue.LIVE, "encrypted.m3u8" to SaveIssue.PROTECTED)) {
                    val issue = try {
                        download(server.url("/$name").toString(), store, name)
                        error("Unexpected download: $name")
                    } catch (failure: SaveFailure) {
                        failure.issue
                    }
                    assertEquals(name, expected, issue)
                    // Inspect before list() has a chance to clean abandoned temporary directories.
                    assertFalse(dir.walk().any { it.isFile || it.name.startsWith(".part-") })
                    assertTrue(store.list().isEmpty())
                }
            }
            assertTrue(requests.all { it in setOf("live.m3u8", "live.mpd", "encrypted.m3u8", "clip.ts") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun staticDashRendersAfterSourceShutdown() {
        val files = checkNotNull(assets.list("c20")).filter { it.endsWith(".m4s") || it.endsWith(".mpd") }
        val requests = downloadAndRender("test.mpd") { path ->
            if (path in files) MockResponse()
                .setHeader("Content-Type", if (path.endsWith(".mpd")) "application/dash+xml" else "video/mp4")
                .setBody(asset("c20/$path")) else null
        }
        assertTrue(requests.containsAll(files))
    }

    private fun asset(path: String) = assets.open(path).use { Buffer().readFrom(it) }
    private fun hls(text: String) = MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl")
        .setBody(text)

    private fun download(url: String, store: LocalVideos, title: String) = runBlocking {
        val stream = Stream(null, null, null, url, null, null, null, null, null, "test", null)
        VideoTransfer(allowHttp = { true }).download(store, title, stream, { true }) { _, _ -> }
    }

    private fun downloadAndRender(name: String, serve: (String) -> MockResponse?): List<String> {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val dir = File(cache, "offline-media-${System.nanoTime()}")
        val owner = LiveScope(1, "fixture", "test", 0)
        val mounted = mutableStateOf(true)
        val rendered = AtomicBoolean()
        val requests = ConcurrentLinkedQueue<String>()
        val title = "Teste C54"
        try {
            val saved = MockWebServer().use { server ->
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val path = request.requestUrl!!.pathSegments.last()
                        requests.add(path)
                        return serve(path) ?: MockResponse().setResponseCode(404)
                    }
                }
                download(server.url("/$name").toString(), LocalVideos(dir, owner), title)
            }
            // The server is already closed. Re-open from disk, without in-memory source metadata.
            assertTrue(LocalVideos(dir, owner.copy(profile = 2)).list().isEmpty())
            val reopened = LocalVideos(dir, owner.copy(generation = 1))
            assertTrue(reopened.list().single().file == saved.file)
            rule.setContent { if (mounted.value) OfflineShelf(reopened, {}, { rendered.set(true) }) }
            rule.waitUntil(10_000) { rule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
            val button = rule.onNodeWithText(title)
            button.performSemanticsAction(SemanticsActions.RequestFocus)
            button.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            rule.waitUntil(30_000) { rendered.get() }
            rule.runOnIdle { mounted.value = false }
            rule.waitForIdle()
            assertTrue(reopened.remove(saved))
            assertTrue(reopened.list().isEmpty())
            return requests.toList()
        } finally {
            mounted.value = false
            rule.waitForIdle()
            dir.deleteRecursively()
        }
    }
}
