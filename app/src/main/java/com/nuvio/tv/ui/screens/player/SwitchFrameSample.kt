package com.nuvio.tv.ui.screens.player

import android.media.MediaFormat
import androidx.media3.common.Format
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import java.util.concurrent.atomic.AtomicLong

/** One scalar on the video thread. No allocation, logging or calls into the player.
 * PTS is period-relative. It is not the window position or proof of panel scanout. */
internal class SwitchFrameSample : VideoFrameMetadataListener {
    private val first = AtomicLong(EMPTY)
    private var since = 0L
    private var logged = false

    override fun onVideoFrameAboutToBeRendered(
        presentationTimeUs: Long, releaseTimeNs: Long, format: Format, mediaFormat: MediaFormat?
    ) {
        record(presentationTimeUs)
    }

    fun record(pts: Long) {
        if (first.get() == EMPTY) first.compareAndSet(EMPTY, pts)
    }

    fun reset(now: Long = android.os.SystemClock.elapsedRealtime()) {
        first.set(EMPTY)
        since = now
        logged = false
    }

    fun sample(position: Long, rendered: Long, now: Long, dropped: Int?): String? {
        if (logged || rendered < since || rendered > now) return null
        logged = true
        val pts = first.get().takeUnless { it == EMPTY }
        return "SCENE FRAME ptsUs=$pts eventPosMs=$position lagMs=${now-rendered} drops=$dropped aligned=${since != 0L}"
    }

    private companion object { const val EMPTY = Long.MIN_VALUE }
}
