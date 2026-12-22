package com.nuvio.tv.ui.screens.player

/** Visit log only. One instance per preparation, on the application thread.
 * A renderer size may outlive the input track. Never infer either one from the other. */
internal class PlaybackObservation {
    private var reading: String? = null
    private var readAt = 0L
    private var lastSize: String? = null
    private var lastAt = 0L
    private var missing = false

    fun video(now: Long, input: String?, detail: String, renderer: String?, tunnel: Boolean): String? {
        val state = buildString {
            append("Entrada ").append(input ?: "—")
            if (detail.isNotEmpty()) append(" · ").append(detail)
            append(" · Renderer ").append(renderer ?: "—")
            if (tunnel) append(" · TUNNEL?")
        }
        missing = input == null
        if (input != null) {
            lastSize = input
            lastAt = now
        }
        readAt = now
        if (state == reading) return null
        reading = state
        return summary(now)
    }

    fun summary(now: Long): String {
        val state = reading ?: return "—"
        val prior = if (missing && lastSize != null)
            " · Última entrada $lastSize há ${(now - lastAt).coerceAtLeast(0)} ms" else ""
        return "$state · Leitura há ${(now - readAt).coerceAtLeast(0)} ms$prior"
    }

    // A transfer completion does not imply that a newer playlist was applied.
    private var receivedAt: Long? = null
    private var changedAt: Long? = null
    private var first: Long? = null
    private var count = 0
    private var parts = 0
    private var duration = 0L

    fun received(now: Long) { receivedAt = now }

    fun applied(now: Long, sequence: Long, segments: Int, trailing: Int, durationUs: Long, variantChanged: Boolean) {
        if (variantChanged || sequence != first || segments != count || trailing != parts || durationUs != duration) {
            changedAt = now
            first = sequence
            count = segments
            parts = trailing
            duration = durationUs
        }
    }

    fun reserve(now: Long, position: Long, loading: Boolean): String? {
        val changed = changedAt ?: return null
        val remaining = (duration / 1000 - position).takeIf { position in 0..duration / 1000 }
        return "HLS loading=$loading windowLeftMs=${remaining ?: "—"}" +
            " manifestLoadAgeMs=${receivedAt?.let { (now - it).coerceAtLeast(0) } ?: "—"}" +
            " windowChangeAgeMs=${(now - changed).coerceAtLeast(0)}"
    }

    companion object {
        fun size(width: Int, height: Int): String? =
            if (width > 0 && height > 0) "${width}×$height" else null
    }
}
