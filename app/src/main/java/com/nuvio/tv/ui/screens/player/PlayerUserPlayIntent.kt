package com.nuvio.tv.ui.screens.player

import androidx.media3.common.Player

/** Toggle the user's request even when buffering or waiting for the startup frame. */
internal fun hasExoUserPlayIntent(
    playWhenReady: Boolean,
    playbackState: Int?,
    failed: Boolean,
    awaitingAutoplay: Boolean,
): Boolean = !failed && playbackState != Player.STATE_ENDED && (playWhenReady || awaitingAutoplay)
