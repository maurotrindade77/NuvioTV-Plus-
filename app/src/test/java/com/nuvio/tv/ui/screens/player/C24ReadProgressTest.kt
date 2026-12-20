package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

class C24ReadProgressTest {
    @Test fun deliveredPositionsDoNotCountPrefetchDuplicatesOrOtherResources() {
        val progress = VodReadProgress()
        val media = mockk<Uri>()
        val source = mockk<DataSource>()
        every { source.open(any()) } returns 1000L
        every { source.read(any(),any(),any()) } answers { thirdArg<Int>() }
        val factory = progress.wrap(DataSource.Factory { source }, media)
        val stream = factory.createDataSource()
        val other = factory.createDataSource()
        fun read(reader: DataSource, resource: Uri, offset: Long) {
            reader.open(DataSpec.Builder().setUri(resource).setPosition(offset).build())
            assertEquals(5, reader.read(ByteArray(5),0,5))
        }
        assertEquals(-1L, progress.edge)
        read(stream, media, 0L)
        assertEquals(5L, progress.edge)
        read(other, mockk(), 500)
        read(stream, media, 0L)
        assertEquals(5L, progress.edge)
        read(stream, media, 4)
        assertEquals(9L, progress.edge)
        read(other, media, 48)
        assertEquals(53L, progress.edge)
        assertEquals(-1L, VodReadProgress().edge)
    }
}
