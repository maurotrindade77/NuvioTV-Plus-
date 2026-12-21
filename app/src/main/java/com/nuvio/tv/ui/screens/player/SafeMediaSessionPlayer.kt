package com.nuvio.tv.ui.screens.player

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player

/**
 * Wraps a [Player] so that [getBufferedPercentage] never throws when
 * Media3 [MediaSession] internals call [androidx.media3.common.util.Util.percentInt].
 */
internal class SafeMediaSessionPlayer(player: Player, private val liveSeek: (Long) -> Unit) : ForwardingPlayer(player) {
    override fun seekTo(positionMs: Long) {
        liveSeek(positionMs)
        super.seekTo(positionMs)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (mediaItemIndex == currentMediaItemIndex) liveSeek(positionMs)
        super.seekTo(mediaItemIndex, positionMs)
    }

    override fun seekBack() {
        liveSeek((currentPosition - seekBackIncrement).coerceAtLeast(0))
        super.seekBack()
    }

    override fun seekForward() {
        liveSeek(currentPosition + seekForwardIncrement)
        super.seekForward()
    }

    override fun seekToDefaultPosition() {
        liveSeek(androidx.media3.common.C.TIME_UNSET)
        super.seekToDefaultPosition()
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        if (mediaItemIndex == currentMediaItemIndex) liveSeek(androidx.media3.common.C.TIME_UNSET)
        super.seekToDefaultPosition(mediaItemIndex)
    }


    override fun getBufferedPercentage(): Int {
        return try {
            super.getBufferedPercentage().coerceIn(0, 100)
        } catch (_: IllegalArgumentException) {
            // Util.percentInt overflow — live stream with huge bufferedPosition
            100
        }
    }
}
