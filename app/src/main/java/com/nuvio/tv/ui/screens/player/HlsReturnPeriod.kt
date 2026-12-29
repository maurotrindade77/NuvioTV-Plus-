package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.trackselection.ExoTrackSelection

/** All positions passed to MediaPeriod use period time, including after a live window slide. */
internal class HlsReturnWindow(val playlist: HlsMediaPlaylist?, val offsetUs: Long, val defaultUs: Long) {
    companion object {
        fun read(w: Timeline.Window): HlsReturnWindow? {
            if (w.isPlaceholder || !w.isDynamic || !w.isLive || !w.isSeekable ||
                w.positionInFirstPeriodUs < 0 || w.defaultPositionUs !in 0 until w.durationUs) return null
            val m = w.manifest as? HlsManifest
            val playlist = m?.mediaPlaylist?.takeIf {
                m.multivariantPlaylist.variants.size == 1 && HlsSceneAudit.selected(m) &&
                    it.durationUs == w.durationUs
            }
            return HlsReturnWindow(playlist, w.positionInFirstPeriodUs, w.defaultPositionUs)
        }
    }
}

/**
 * Only the first period of a manual switch with a unique group. Keep Media3's timeline and its
 * live default untouched. Load normally from the first part of the group but withhold
 * samples at the renderer boundary. readDiscontinuity runs on the playback thread
 * before renderer reads, including during buffering. Resolve once, before any output.
 */
internal class HlsReturnPeriod(
    val child: MediaPeriod,
    private val reverse: HlsReverseOverlap,
    private val startUs: Long,
    private var window: HlsReturnWindow,
    private val guard: CheckedOpening? = null
) : MediaPeriod by child {
    private var pending = true
    private var selected = false
    private var invalid = false

    fun refresh(next: HlsReturnWindow?) {
        if (!pending) return
        if (next == null || next.playlist == null ||
            next.offsetUs < window.offsetUs || !reverse.retains(next.playlist, next.offsetUs - window.offsetUs)) {
            invalid = true
            guard?.reject("WINDOW_CHANGED")
        }
        if (next != null) window = next
    }

    override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) {
        child.prepare(object : MediaPeriod.Callback {
            override fun onPrepared(mediaPeriod: MediaPeriod) = callback.onPrepared(this@HlsReturnPeriod)
            override fun onContinueLoadingRequested(source: MediaPeriod) =
                callback.onContinueLoadingRequested(this@HlsReturnPeriod)
        }, startUs)
    }

    private inner class Held(val stream: SampleStream) : SampleStream by stream {
        override fun isReady() = !pending && stream.isReady
        override fun skipData(positionUs: Long) = if (pending) 0 else stream.skipData(positionUs)
        override fun readData(holder: FormatHolder, buffer: DecoderInputBuffer, readFlags: Int) =
            if (pending) C.RESULT_NOTHING_READ else stream.readData(holder,buffer,readFlags)
    }

    override fun selectTracks(selections: Array<out ExoTrackSelection?>, mayRetainStreamFlags: BooleanArray,
                              streams: Array<out SampleStream?>, streamResetFlags: BooleanArray,
                              positionUs: Long): Long {
        val delegates = Array(streams.size) { (streams[it] as? Held)?.stream ?: streams[it] }
        val requested = if (!selected && pending) startUs else positionUs
        selected = true
        val result = child.selectTracks(selections,mayRetainStreamFlags,delegates,streamResetFlags,requested)
        @Suppress("UNCHECKED_CAST")
        val output = streams as Array<SampleStream?>
        for (i in delegates.indices) {
            val old = output[i] as? Held
            if (old?.stream !== delegates[i]) output[i] = delegates[i]?.let { Held(it) }
        }
        return result
    }

    override fun readDiscontinuity(): Long {
        if (pending && guard != null && !guard.pending()) return C.TIME_UNSET
        val change = child.readDiscontinuity()
        if (!pending) return change
        if (change != C.TIME_UNSET) invalid = true
        val target = reverse.resolveUs(window.playlist.takeUnless { invalid }, window.defaultUs)
            ?: return C.TIME_UNSET
        val requested = window.offsetUs + target
        if (guard != null && reverse.admission != "CONFIRMED") {
            guard.reject("UNPROVEN")
            return C.TIME_UNSET
        }
        val actual = child.seekToUs(requested)
        if (guard != null && !guard.confirm(reverse.admission == "CONFIRMED", requested, actual))
            return C.TIME_UNSET
        pending = false
        return actual
    }

    // A user seek supersedes the provisional read. No future callback can seek back.
    override fun seekToUs(positionUs: Long): Long {
        if (pending && guard != null) {
            guard.reject("SEEK")
            reverse.interrupt()
            return positionUs
        }
        if (pending) reverse.interrupt()
        pending = false
        return child.seekToUs(positionUs)
    }
}
