@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.tv.ui.screens.player

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.R
import com.nuvio.tv.data.local.LibassRenderMode
import com.nuvio.tv.domain.model.Subtitle
import com.nuvio.tv.libass.media.AssHandler
import com.nuvio.tv.libass.media.widget.AssSubtitleSurfaceView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The bundled C49 libass already supports replacing a track by id. Present a single
 * local text selection only to that renderer. The media player never sees a new
 * source, item or synthetic track. Reusing the slot lets libass retire its previous
 * track on replacement, and its normal release path owns the final track.
 */
private const val EXTERNAL_SLOT = "nuvio.external.ass"
private val assFormat by lazy {
    Format.Builder().setId(EXTERNAL_SLOT).setSampleMimeType(MimeTypes.TEXT_SSA).build()
}
internal val externalAssTracks by lazy {
    Tracks(listOf(Tracks.Group(
        TrackGroup(assFormat), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)
    )))
}

internal fun supportsExternalAss(
    mime: String, hasHandler: Boolean, mode: LibassRenderMode, hasEffect: Boolean,
): Boolean = mime == MimeTypes.TEXT_SSA && hasHandler && (mode == LibassRenderMode.OVERLAY || hasEffect)

internal fun PlayerRuntimeController.canLoadExternalAss(subtitle: Subtitle) =
    (activePlayerUsesLibass || requestedUseLibassByUser) &&
        subtitle.url.toHttpUrlOrNull() != null &&
        supportsExternalAss(PlayerSubtitleUtils.mimeTypeFromUrl(subtitle.url),
            _exoPlayer?.getAssHandlerCompat() != null, _uiState.value.libassRenderMode,
            activeAssVideoEffect != null)

// A captive portal or a JSON error can be delivered with a 200 response.
internal fun hasAssDialogues(body: String): Boolean {
    var events = false
    for (line in body.lineSequence()) {
        val text = line.trimStart()
        if (text.startsWith("[Events]", ignoreCase = true)) events = true
        if (events && text.startsWith("Dialogue:", ignoreCase = true)) return true
    }
    return false
}

internal class ExternalAssSelection(
    val player: ExoPlayer, val handler: AssHandler, val subtitle: Subtitle,
) {
    var download: Job? = null
    var loaded = false
    @Volatile var retired = false

    // Native writes and release share the handler lock. After retirement a delayed
    // download must never touch that renderer, even for a newly selected equal URL.
    suspend fun install(body: String): Boolean = withContext(Dispatchers.Default) {
        if (retired || !hasAssDialogues(body)) return@withContext false
        val bytes = SubtitleMojibakeSanitizer.sanitize(body).toString().toByteArray(Charsets.UTF_8)
        synchronized(handler) {
            if (!isActive || retired || bytes.isEmpty()) return@synchronized false
            handler.replaceTrack(assFormat, bytes)
            true
        }
    }
}

internal fun PlayerRuntimeController.repaintAssOverlay() {
    val layer = exoPlayerView?.findViewById<android.widget.FrameLayout>(R.id.libass_overlay_container_gl) ?: return
    for (i in 0 until layer.childCount) {
        (layer.getChildAt(i) as? AssSubtitleSurfaceView)?.invalidateSubtitles()
    }
}

internal fun PlayerRuntimeController.refreshExternalAss() {
    val choice = externalAss ?: return
    if (!choice.loaded || choice.retired || choice.player !== _exoPlayer ||
        _uiState.value.selectedAddonSubtitle?.url != choice.subtitle.url) return
    synchronized(choice.handler) {
        choice.handler.onTracksChanged(externalAssTracks)
    }
    repaintAssOverlay()
}

internal fun PlayerRuntimeController.stopExternalAss() {
    val old = externalAss ?: return
    externalAss = null
    old.retired = true
    old.download?.cancel()
    exoSubtitleViewRef?.get()?.setTag(R.id.player_view_sidecar_generation_tag, null)
    if (old.player === _exoPlayer && old.handler === old.player.getAssHandlerCompat()) {
        synchronized(old.handler) { old.handler.onTracksChanged(old.player.currentTracks) }
        repaintAssOverlay()
    }
}

internal fun PlayerRuntimeController.rejectExternalAss(choice: ExternalAssSelection) {
    if (externalAss !== choice || choice.loaded) return
    stopExternalAss()
    if (choice.player !== _exoPlayer || _uiState.value.selectedAddonSubtitle?.url != choice.subtitle.url) return
    _uiState.update { it.copy(selectedAddonSubtitle = null, selectedSubtitleTrackIndex = -1) }
    android.widget.Toast.makeText(context, R.string.subtitle_timing_load_lines_failed, android.widget.Toast.LENGTH_SHORT).show()
}

internal fun PlayerRuntimeController.startExternalAss(subtitle: Subtitle, fetch: Boolean = true): ExternalAssSelection? {
    val player = _exoPlayer ?: return null
    val handler = player.getAssHandlerCompat() ?: return null
    if (!canLoadExternalAss(subtitle)) return null
    subtitleTimingRefreshJob?.cancel()
    disableSubtitles()
    pendingAddonSubtitleLanguage = null
    pendingAddonSubtitleTrackId = null
    pendingAudioSelectionAfterSubtitleRefresh = null
    val choice = ExternalAssSelection(player, handler, subtitle)
    externalAss = choice
    _uiState.update { it.copy(selectedAddonSubtitle = subtitle, selectedSubtitleTrackIndex = -1) }
    exoSubtitleViewRef?.get()?.setTag(R.id.player_view_sidecar_generation_tag, EXTERNAL_SLOT)
    if (fetch) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val body = downloadSubtitleBody(subtitle.url, subtitle.lang, subtitle.headers)
                if (externalAss !== choice) return@launch
                if (!choice.install(body)) {
                    rejectExternalAss(choice)
                    return@launch
                }
                if (externalAss !== choice) return@launch
                choice.loaded = true
                refreshExternalAss()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Preserve playback. Explicitly selecting again retries the subtitle alone.
                rejectExternalAss(choice)
                Log.w(PlayerRuntimeController.TAG, "External ASS load failed: ${e.javaClass.simpleName}")
            }
        }
        choice.download = job
        job.start()
    }
    return choice
}

internal fun PlayerRuntimeController.bindExternalAssStyle() {
    if (externalAss != null) exoSubtitleViewRef?.get()?.setTag(R.id.player_view_sidecar_generation_tag, EXTERNAL_SLOT)
}
