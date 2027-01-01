package com.nuvio.tv.core.offline

import com.nuvio.tv.data.local.LiveScope
import com.nuvio.tv.domain.model.ProxyHeaders
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class C54HttpDownloadTest {
    @get:Rule val folder = TemporaryFolder()
    private val owner = LiveScope(2, "local", "fixture", 0)
    private val body = ByteArray(260_987) { (it % 127).toByte() }.also { "ftyp".toByteArray().copyInto(it,4) }
    private fun source(url: String) = Stream(null,null,null,url,null,null,null,null,
        StreamBehaviorHints(null,null,null, ProxyHeaders(mapOf("Authorization" to "test",
            "X-Provider" to "private", "User-Agent" to "Offline-Test"),null)), "test",null)
    private fun store() = LocalVideos(folder.root,owner) { Long.MAX_VALUE }
    private fun transfer(http: Boolean = true) = VideoTransfer({ http }) { it.readBytes().contentEquals(body) }

    @Test fun initialHttpRequiresApprovalBeforeContactingServer() {
        MockWebServer().use { server ->
            val raw = source(server.url("/file").toString())
            server.enqueue(MockResponse().setBody(Buffer().write(body)))
            val issue = assertThrows(SaveFailure::class.java) {
                runBlocking { transfer(false).download(store(),"test",raw,{true}) {_,_->} }
            }
            assertEquals(SaveIssue.CONSENT, issue.issue)
            assertEquals(0, server.requestCount)
            val saved = runBlocking { transfer().download(store(),"test",raw,{true}) {_,_->} }
            assertArrayEquals(body, saved.file.readBytes())
            val request = server.takeRequest()
            assertNull(request.getHeader("Authorization"))
            assertNull(request.getHeader("X-Provider"))
            assertEquals("Offline-Test", request.getHeader("User-Agent"))
            assertEquals(1,server.requestCount)
        }
    }

    @Test fun unknownLengthAndExtensionlessRedirectUseActualSizeAndNoPrivateHeaders() {
        MockWebServer().use { first -> MockWebServer().use { second ->
            first.enqueue(MockResponse().setResponseCode(307).setHeader("Location",second.url("/opaque")))
            second.enqueue(MockResponse().setHeader("Content-Type","text/plain").setChunkedBody(Buffer().write(body),12345))
            val raw = source(first.url("/redirect").toString())
            var size = 0L
            val saved = runBlocking { transfer().download(store(),"test",raw,{true}) {_,total -> size = total} }
            assertEquals(-1L, size)
            assertEquals(body.size.toLong(),saved.bytes)
            assertEquals(saved, store().list().single())
            assertArrayEquals(body,saved.file.readBytes())
            assertEquals(1,first.requestCount)
            assertEquals(1,second.requestCount)
            assertNull(second.takeRequest().getHeader("Authorization"))
        } }
    }

    @Test fun invalidMediaErrorAndRevocationNeverLeavePartialFile() {
        MockWebServer().use { server ->
            val raw = source(server.url("/x").toString())
            for (message in listOf("<html>login</html>", "not a playable video", "{\"error\":true}")) {
                server.enqueue(MockResponse().setBody(message))
                val error = assertThrows(SaveFailure::class.java) {
                    runBlocking { transfer().download(store(),"test",raw,{true}) {_,_->} }
                }
                assertEquals(SaveIssue.FORMAT,error.issue)
            }
            server.enqueue(MockResponse().setChunkedBody(Buffer().write(body),8192))
            var active = true
            assertThrows(java.util.concurrent.CancellationException::class.java) {
                runBlocking { transfer().download(store(),"test",raw,{active}) {_,_-> active=false} }
            }
            assertFalse(folder.root.walk().any { it.isFile || it.name.startsWith(".part-") })
        }
    }

    @Test fun unsizedMediaStillHonorsStorageReserve() {
        var space = DISK_MARGIN + 128 * 1024
        val storage = LocalVideos(folder.root,owner) { space-- }
        val e = assertThrows(SaveFailure::class.java) {
            storage.save("test",-1,body.inputStream(),{},{_,_->},{true})
        }
        assertEquals(SaveIssue.SPACE,e.issue)
        assertTrue(storage.list().isEmpty())
    }

    @Test fun staticPackageUsesTotalBytesAndEntryLengthForLocalProgress() {
        val item = store().saveAdaptive("test",{}) { tmp,_ ->
            tmp.resolve("p.ts").writeBytes(body)
            tmp.resolve("video.m3u8").also { it.writeText("#EXTM3U\n") }
        }
        assertEquals(body.size + item.file.length(),item.bytes)
        item.remember(125_000)
        val reopened = store().list().single()
        assertEquals(item,reopened)
        assertEquals(125_000L,reopened.position())
        assertTrue(store().remove(reopened))
        assertFalse(folder.root.walk().any { it.isFile })
    }

    @Test fun continuationReusesValidatorOnlyForTheVerifiedCdnUrl() {
        MockWebServer().use { entry -> MockWebServer().use { cdn ->
            entry.enqueue(MockResponse().setResponseCode(307).setHeader("Location",cdn.url("/opaque")))
            val split = 98_304
            fun slice(start: Int, end: Int) = MockResponse().setResponseCode(206)
                .setHeader("Content-Range","bytes $start-${end-1}/${body.size}")
                .setHeader("ETag","\"asset\"")
                .setBody(Buffer().write(body,start,end-start))
            cdn.enqueue(slice(0,split))
            cdn.enqueue(slice(split,body.size))
            val raw = source(entry.url("/file").toString())
            val item = runBlocking { transfer().download(store(),"test",raw,{true}) {_,_->} }
            assertArrayEquals(body,item.file.readBytes())
            assertEquals(1,entry.requestCount)
            assertEquals(2,cdn.requestCount)
            assertNull(cdn.takeRequest().getHeader("If-Range"))
            val next = cdn.takeRequest()
            assertEquals("bytes=$split-",next.getHeader("Range"))
            assertEquals("\"asset\"",next.getHeader("If-Range"))
            assertNull(next.getHeader("X-Provider"))
            assertNull(next.getHeader("Authorization"))
        } }
    }

    @Test fun aTextErrorReturnedAsASuccessfulSegmentCannotPublishAVideo() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type","video/mp2t").setBody("Access denied"))
            val http = okhttp3.OkHttpClient()
            val error = assertThrows(SaveFailure::class.java) {
                store().saveAdaptive("video",{}) { tmp, room ->
                    val pack = OfflinePackage(tmp, { http.newCall(it).execute() }, {}, room, {_,_->})
                    val name = pack.part(server.url("/item.ts").toString(),0,-1,"ts")
                    tmp.resolve("video.m3u8").also { it.writeText("#EXTM3U\n#EXTINF:8,\n$name\n#EXT-X-ENDLIST\n") }
                }
            }
            assertEquals(SaveIssue.FORMAT,error.issue)
            assertFalse(folder.root.walk().any { it.isFile || it.name.startsWith(".part-") })
        }
    }
}
