package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.exoplayer.analytics.AnalyticsListener

internal class OpeningAudioClock : AnalyticsListener {
    var start = 0L
    var firstMs = -1L
        private set

    override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
        if (firstMs < 0) firstMs = SystemClock.elapsedRealtime() - start
    }
}
