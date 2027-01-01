package com.nuvio.tv.core.offline

import com.nuvio.tv.data.local.LiveScope
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.EOFException
import java.util.concurrent.CancellationException

class C52DownloadsTest {
    @get:Rule val temp = TemporaryFolder()
    private val owner = LiveScope(1,"account","binding",0)
    private val bytes = ByteArray(340_000).also { "ftyp".toByteArray().copyInto(it,4) }
    private fun video(url: String) = Stream(null,null,null,url,null,null,null,null,null,"test",null)
    private fun local(profile: LiveScope = owner) = LocalVideos(temp.root,profile) { DISK_MARGIN + 2L * bytes.size }
    private fun save(data: ByteArray = bytes, length: Long = bytes.size.toLong()) =
        local().save("../../Title",length,data.inputStream(),{},{_,_->})

    @Test fun recognizesHttpAndHttpsCandidatesWithoutTrustingTheSuffix() {
        assertNotNull(video("https://media.invalid/file?expires=123").downloadAddress())
        for (url in listOf("http://media.invalid/test", "https://media.invalid/video.M3U8?key=3",
            "https://media.invalid/a.mpd", "https://media.invalid/a.ts")) {
            assertNotNull(video(url).downloadAddress())
        }
        for (url in listOf("file:///test.mp4", "https://a:b@media.invalid/test", "magnet:?v=1",
            "https://media.invalid/input.torrent", "content://other/file.mp4")) {
            assertNull(video(url).downloadAddress())
        }
        val stream = video("https://media.invalid/movie.mp4")
        assertNull(stream.copy(behaviorHints = StreamBehaviorHints(null,null,null,null,clearKeys = "protected")).downloadAddress())
        assertNotNull(stream.copy(declaredType = "HLS").downloadAddress())
    }
    @Test fun storageNeverUsesTheTitleAsAPathAndResumeIsLocal() {
        val video = save()
        assertEquals("../../Title",video.title)
        assertArrayEquals(bytes,video.file.readBytes())
        assertFalse(video.file.path.contains("Title"))
        assertEquals(0L,video.position())
        video.remember(55_123)
        assertEquals(55_123L,local(owner.copy(generation=2)).list().single().position())
        assertTrue(local().remove(video))
        assertTrue(local().list().isEmpty())
    }
    @Test fun isolatesProfilesAccountsAndBindings() {
        val item = save()
        for (other in listOf(owner.copy(profile=2),owner.copy(binding="new"),owner.copy(account="other"))) {
            assertTrue(local(other).list().isEmpty())
            assertFalse(local(other).remove(item))
        }
        local(owner.copy(profile=2)).save("Other",bytes.size.toLong(),bytes.inputStream(),{},{_,_->})
        clearLocalVideos(temp.root,1)
        assertTrue(local().list().isEmpty())
        assertEquals("Other",local(owner.copy(profile=2)).list().single().title)
    }
    @Test fun shortOverflowAndUnknownLengthsNeverCommit() {
        for (n in listOf(-1L,bytes.size+1L,bytes.size-1L)) {
            assertEquals(SaveIssue.LENGTH,assertThrows(SaveFailure::class.java) { save(length=n) }.issue)
        }
        assertThrows(EOFException::class.java) { save(bytes.take(2).toByteArray()) }
        assertTrue(local().list().isEmpty())
        assertFalse(temp.root.walk().any { it.name.startsWith(".part") })
    }
    @Test fun rejectsHtmlAndPlaylistsEvenWithVideoFilename() {
        for (text in listOf("<html>error</html>", "#EXTM3U\n#EXT-X-TARGETDURATION:10")) {
            assertEquals(SaveIssue.FORMAT,assertThrows(SaveFailure::class.java) { save(text.toByteArray()) }.issue)
        }
        assertTrue(local().list().isEmpty())
    }
    @Test fun preventsDiskExhaustionEvenDuringTransfer() {
        var calls = 0
        val shelf = LocalVideos(temp.root,owner) { if (++calls == 1) Long.MAX_VALUE else DISK_MARGIN }
        val failure = assertThrows(SaveFailure::class.java) {
            shelf.save("Huge",bytes.size.toLong(),bytes.inputStream(),{},{_,_->})
        }
        assertEquals(SaveIssue.SPACE,failure.issue)
        assertFalse(temp.root.walk().any { it.isFile })
    }
    @Test fun cancelCleansPartialAndKeepsEarlierFiles() {
        val original = save()
        var n = 0
        assertThrows(CancellationException::class.java) {
            local().save("Interrupted",bytes.size.toLong(),bytes.inputStream(),{
                if (++n == 3) throw CancellationException()
            },{_,_->})
        }
        assertEquals(original,local().list().single())
        assertFalse(temp.root.walk().any { it.name.startsWith(".part") })
    }
    @Test fun concurrentWriterIsBlockedAndTruncatedVideoIsNotListed() {
        val first = local().save("One",bytes.size.toLong(),bytes.inputStream(),{}, {_,_->
            assertEquals(SaveIssue.BUSY,assertThrows(SaveFailure::class.java) { save() }.issue)
            assertTrue(local().list().isEmpty())
        })
        first.file.writeBytes(byteArrayOf(1))
        assertTrue(local().list().isEmpty())
    }
}
