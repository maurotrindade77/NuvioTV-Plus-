package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import com.nuvio.tv.R
import kotlinx.coroutines.delay

private fun Int?.positive() = this?.takeIf { it > 0 }?.toString() ?: "—"

@Composable
internal fun AdvancedPlaybackStats(controller: PlayerRuntimeController, modifier: Modifier) {
    val labels = stringResource(R.string.plus_stats_labels).split('|')
    val text by produceState("",controller,labels) {
        var last = -1L
        var bytes = 0L
        var attempt: Long? = null
        while (true) {
            val ui = controller.uiState.value
            val player = controller._exoPlayer?.takeUnless { controller.isUsingMpvEngine() }
            val video = player?.videoFormat
            val audio = player?.audioFormat
            val now = SystemClock.elapsedRealtime()
            val total = controller.playbackAnalyticsDiagnostics.completedBytes
            val id = controller.attemptDiagnostics.current(controller.playbackHttpConsent.generation)?.id
            val rate = if (last >= 0 && now > last && id != null && attempt == id && total >= bytes && player != null)
                "${(total-bytes)*8/(now-last)} kb/s" else "—"
            attempt = id
            bytes = total
            last = now
            val transfer = when (video?.colorInfo?.colorTransfer) {
                C.COLOR_TRANSFER_HLG -> "HLG"
                C.COLOR_TRANSFER_ST2084 -> "PQ"
                C.COLOR_TRANSFER_SDR -> "SDR"
                else -> "—"
            }
            val format = controller.currentStreamUrl.substringBefore('?').substringBefore('#').lowercase()
            val protocol = when {
                format.startsWith("rtsp:") -> "RTSP"
                format.endsWith(".mpd") -> "DASH"
                format.endsWith(".m3u8") -> "HLS"
                format.startsWith("https:") -> "HTTPS"
                format.startsWith("http:") -> "HTTP"
                else -> "—"
            }
            val tunnel = player?.isTunnelingEnabled == true
            val counters = player?.videoDecoderCounters?.takeUnless { tunnel }
            counters?.ensureUpdated()
            val drop = counters?.droppedBufferCount ?: "—"
            val track = ui.subtitleTracks.firstOrNull { it.isSelected || it.index == ui.selectedSubtitleTrackIndex }
            val subtitle = track?.language ?: track?.codec ?: "—"
            val fps = video?.frameRate?.takeIf { it > 0 } ?: "—"
            val output = if (tunnel) "Tunnel ?" else counters?.renderedOutputBufferCount?.toString() ?: "—"
            value = listOf(
                "${ui.internalPlayerEngine} · $protocol",
                "${video?.width.positive()} × ${video?.height.positive()} · $fps fps",
                "${video?.sampleMimeType ?: "—"} · $transfer",
                video?.bitrate?.takeIf { it > 0 }?.let { "${it/1000} kb/s" } ?: "—",
                rate,
                "${player?.totalBufferedDuration ?: "—"} ms · $drop",
                "${controller.rebufferCount} · ${controller.rebufferTotalMs} ms",
                "${audio?.language ?: "—"} · ${audio?.sampleMimeType ?: "—"} · ${audio?.channelCount.positive()} ch",
                "$subtitle · ${ui.subtitleDelayMs} ms",
                "$output · ${controller.incidents.lastAction?.name ?: "—"}"
            ).mapIndexed { i,v -> labels[i]+"   "+v }.joinToString("\n")
            delay(1500L)
        }
    }
    Text(text,modifier.background(Color(0xEC101820)).padding(14.dp),color=Color.White,
        fontSize=14.sp,lineHeight=19.sp)
}
