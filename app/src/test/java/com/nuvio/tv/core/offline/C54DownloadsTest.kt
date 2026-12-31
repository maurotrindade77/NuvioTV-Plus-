package com.nuvio.tv.core.offline

import com.nuvio.tv.data.local.LiveScope
import java.io.ByteArrayInputStream
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class C54DownloadsTest {
    @get:Rule val temp = TemporaryFolder()
    private val owner = LiveScope(1, "owner", "test", 0)
    private val store by lazy { LocalVideos(temp.root, owner) { Long.MAX_VALUE } }
    private val chunk = 128 * 1024
    private fun sample(n: Int) = ByteArray(n) { (it * 7).toByte() }.also {
        "ftyp".toByteArray().copyInto(it, 4)
    }
    private fun video(name: String, length: Int) =
        store.save(name, length.toLong(), sample(length).inputStream(), {}, { _, _ -> })

    @Test fun shortReadsNeverChangeOutputOnBlockBoundaries() {
        for (n in listOf(12, 13, chunk - 1, chunk, chunk + 1, chunk * 3 + 9)) {
            val data = sample(n)
            val source = object : ByteArrayInputStream(data) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    check(len > 0)
                    return super.read(b, off, minOf(len, 277))
                }
            }
            val video = store.save("x", n.toLong(), source, {}, { _, _ -> })
            assertArrayEquals(data, video.file.readBytes())
        }
    }

    @Test fun cancelBeforeFirstFlushCleansPartial() {
        var cancelled = false
        val data = sample(3000)
        assertThrows(CancellationException::class.java) {
            store.save("cancel", data.size.toLong(), data.inputStream(), {
                if (cancelled) throw CancellationException()
            }, { _, _ -> cancelled = true })
        }
        assertTrue(cancelled)
        assertFalse(temp.root.walk().any { it.isFile || it.name.startsWith(".part-") })
    }

    @Test fun pendingBytesStillCountAgainstFreeSpace() {
        val data = sample(4096)
        var free = DISK_MARGIN + data.size
        val tight = LocalVideos(temp.root, owner) { free-- }
        val failure = assertThrows(SaveFailure::class.java) {
            tight.save("full", data.size.toLong(), data.inputStream(), {}, { _, _ -> })
        }
        assertEquals(SaveIssue.SPACE, failure.issue)
        assertTrue(store.list().isEmpty())
    }

    @Test fun sortingAndFilteringPreserveOriginalOrderAndAccount() {
        val big = video("big", 8192)
        val other = video("other", 2048)
        val recent = video("recent", 1024)
        big.remember(12_000)
        recent.remember(1_000)
        for ((index, v) in listOf(big,other,recent).withIndex()) {
            assertTrue(v.file.setLastModified(100_000L + index * 10_000L))
        }
        val shelf = store.shelf()
        assertEquals(2, shelf.started)
        assertEquals(11_264L, shelf.usedBytes)
        assertEquals(Long.MAX_VALUE, shelf.freeBytes)
        assertEquals(listOf(big, recent), shelf.visible(true, true).map { it.video })
        assertEquals(listOf(1_000L,12_000L), shelf.visible(true, false).map { it.positionMs })
        assertEquals(listOf(big,other,recent), shelf.visible(false, true).map { it.video })
        assertEquals(listOf(recent,other,big), shelf.visible(false, false).map { it.video })
        assertTrue(LocalVideos(temp.root, owner.copy(profile=2)).shelf().rows.isEmpty())
        assertTrue(LocalVideos(temp.root, owner.copy(account="alt")).shelf().rows.isEmpty())
    }

    @Test fun completedAndDeletedVideosLeaveContinueFilterAfterRefresh() {
        val first = video("same", 512)
        val second = video("same", 512)
        first.remember(1000)
        second.remember(1200)
        assertEquals(2, store.shelf().started)
        assertTrue(store.remove(first))
        second.remember(0)
        val snapshot = store.shelf()
        assertTrue(snapshot.visible(true, false).isEmpty())
        assertEquals(second, snapshot.rows.single().video)
    }

    @Test fun meterDropsPausedTimeEvenWhenBothSamplesArePausable() {
        val rate = DownloadRate()
        rate.update(0, 0)
        assertEquals(2048L, rate.update(1_000, 2048))
        assertEquals(0L, rate.update(120_000, 4096, 1))
        assertEquals(1024L, rate.update(121_000, 5120, 1))
    }
}
