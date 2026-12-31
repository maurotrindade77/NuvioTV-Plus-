package com.nuvio.tv.core.offline

import com.nuvio.tv.data.local.LiveScope
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class C53BookmarkTest {
    @get:Rule val temp = TemporaryFolder()
    private val owner = LiveScope(1, "account", "binding", 0)
    private fun shelf() = LocalVideos(temp.root, owner) { Long.MAX_VALUE }
    private fun video(): LocalVideo {
        val bytes = ByteArray(48).also { "ftyp".toByteArray().copyInto(it, 4) }
        return shelf().save("Local", bytes.size.toLong(), bytes.inputStream(), {}, { _, _ -> })
    }

    @Test fun readsC52AndIgnoresTornOrMalformedRecords() {
        val item = video()
        val record = File(item.folder, "position")
        record.writeText("51111")
        File(item.folder, "position.tmp").writeText("45")
        assertEquals(51_111L, item.position())
        for (bad in listOf("", "-1", "xyz", "9".repeat(50))) {
            record.writeText(bad)
            assertEquals(0L, item.position())
        }
    }

    @Test fun checkpointAndPauseWriteOffPlayerThreadAndAreVisibleImmediately() = runTest {
        assertEquals(15_000L, LocalBookmark.INTERVAL_MS)
        val item = video()
        val marker = File(item.folder, "position")
        val session = LocalBookmark(item, this)
        session.checkpoint(15_123)
        assertFalse(marker.exists())
        assertEquals(15_123L, shelf().list().single().position())
        yield()
        assertEquals("15123", marker.readText())
        session.pause(19_000)
        assertEquals("15123", marker.readText())
        yield()
        assertEquals("19000", marker.readText())
        assertFalse(File(item.folder, "position.tmp").exists())
    }

    @Test fun rapidSeekBackWinsOverEarlierHighPositionAndLateCallbacks() = runTest {
        val item = video()
        val session = LocalBookmark(item, this)
        session.checkpoint(45_000)
        session.pause(49_500)
        session.close(3_000)
        session.pause(60_000)
        assertEquals(3_000L, item.position())
        yield()
        assertEquals("3000", File(item.folder, "position").readText())
    }

    @Test fun finishCannotBeOverwrittenByDisposalOrPause() = runTest {
        val item = video()
        item.remember(77_000)
        val first = LocalBookmark(item, this)
        first.finish()
        first.pause(55_000)
        first.close(85_000)
        yield()
        assertEquals(0L, item.position())
        item.remember(123)
        LocalBookmark(item, this).close(98_000, ended = true)
        yield()
        assertEquals(0L, item.position())
    }

    @Test fun multiplePlayersForSameFileOnlyNewestCanAdvancePosition() = runTest {
        val item = video()
        val old = LocalBookmark(item, this)
        old.checkpoint(15_000)
        val copy = shelf().list().single()
        assertNotSame(item.file, copy.file)
        val active = LocalBookmark(copy, this)
        active.pause(28_123)
        old.finish()
        yield()
        assertEquals("28123", File(item.folder, "position").readText())
        active.close(28_999)
        old.close(70_000)
        yield()
        assertEquals("28999", File(item.folder, "position").readText())
    }

    @Test fun removedFilesAndProfilesStayRemovedWithQueuedWrites() = runTest {
        val first = video()
        val second = video()
        LocalBookmark(first, this).checkpoint(15_000)
        LocalBookmark(second, this).close(28_000)
        assertTrue(shelf().remove(first))
        clearLocalVideos(temp.root, owner.profile)
        yield()
        first.remember(1_000)
        assertFalse(first.folder.exists())
        assertFalse(second.folder.exists())
        assertTrue(shelf().list().isEmpty())
    }

    @Test fun failureToWritePreservesPreviousBookmark() {
        val item = video()
        item.remember(171)
        assertTrue(File(item.folder, "position.tmp").mkdir())
        item.remember(250)
        assertEquals(171L, item.position())
        item.remember(350)
        assertEquals(350L, item.position())
    }
}
