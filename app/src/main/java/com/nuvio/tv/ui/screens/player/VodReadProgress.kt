package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.util.concurrent.atomic.AtomicLong

/**
 * One monotonic frontier per progressive media resource. Sample only what the
 * extractor reads, above both the cache and parallel workers. This is a veto
 * against intervention, never proof of a decoded frame or network throughput.
 */
internal class VodReadProgress {
    // Scoped to the current HTTP attempt. PREPARE can reuse it, rebuilding cannot.
    @Volatile private var rewindUntil = 0L

    fun markRewind(active: Boolean, now: Long) {
        rewindUntil = if (active) now + 30_000L else 0L
    }

    fun rewindPending(now: Long) = now < rewindUntil

    private val frontier = AtomicLong(-1L)
    val edge: Long get() = frontier.get()
    fun reset() { frontier.set(-1L) }

    fun wrap(factory: DataSource.Factory, media: Uri) = DataSource.Factory {
        val upstream = factory.createDataSource()
        object : DataSource by upstream {
            private var cursor = -1L
            override fun open(dataSpec: DataSpec): Long {
                cursor = -1L
                val length = upstream.open(dataSpec)
                if (dataSpec.uri == media && dataSpec.position >= 0) cursor = dataSpec.position
                return length
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val count = upstream.read(buffer, offset, length)
                if (count > 0 && cursor >= 0) {
                    if (cursor > Long.MAX_VALUE - count) cursor = -1L
                    else {
                        cursor += count
                        var previous = frontier.get()
                        while (cursor > previous && !frontier.compareAndSet(previous, cursor)) previous = frontier.get()
                    }
                }
                return count
            }
        }
    }
}
