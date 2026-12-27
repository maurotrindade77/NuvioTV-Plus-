package com.nuvio.tv.ui.screens.player

/** Per attempt, application thread only. This gate controls the existing loading cover,
 * never playWhenReady, a decoder, the remote or the audio clock. */
internal class LiveFrameGate {
    private var seekAt = -1L
    private var frame = false
    private var decided = false
    var open = false
        private set

    fun decide(seekMs: Long?) {
        if (decided || open) return
        decided = true
        if (seekMs != null) {
            seekAt = seekMs
            frame = false
        }
    }

    fun rendered(at: Long): Boolean {
        if (at <= seekAt || open) return false
        frame = true
        return decided
    }

    fun release(playing: Boolean, abort: Boolean = false): Boolean {
        if (open || !abort && !(decided && frame && playing)) return false
        open = true
        return true
    }
}
