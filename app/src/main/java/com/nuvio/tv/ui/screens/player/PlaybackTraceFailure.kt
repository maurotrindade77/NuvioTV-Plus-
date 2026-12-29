package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import com.nuvio.tv.core.util.findCause
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal enum class TraceResource {
    MANIFEST, MEDIA, SEGMENT, INITIALIZATION, KEY, UNKNOWN;

    companion object {
        fun fromLoad(type: Int, adaptive: Boolean) = when (type) {
            C.DATA_TYPE_MANIFEST -> MANIFEST
            C.DATA_TYPE_MEDIA -> if (adaptive) SEGMENT else MEDIA
            C.DATA_TYPE_MEDIA_INITIALIZATION -> INITIALIZATION
            C.DATA_TYPE_DRM -> KEY
            else -> UNKNOWN
        }
    }
}

internal enum class TraceCause {
    PLAYLIST_STUCK, PLAYLIST_RESET, BEHIND_WINDOW, TLS, TIMEOUT, CONNECTION, HTTP, SEGMENT_LOAD, UNKNOWN,
    DNS, REDIRECT_POLICY, NETWORK_POLICY, CONTENT_TYPE, MANIFEST_PARSE, MEDIA_PARSE, DECODER, AUDIO_OUTPUT, DRM, EARLY_EOF, RANGE, IO_OPEN, IO_READ, IO_CLOSE
}

internal data class TraceLoad(val id: Long, val resource: TraceResource)

internal data class TraceHlsPlaylist(
    val variant: Int,
    val sequence: Long,
    val discontinuity: Int,
    val segments: Int,
    val windowMs: Long? = null,
) {
    fun describe() = "variant=$variant sequence=$sequence discontinuity=$discontinuity segments=$segments windowMs=${windowMs ?: "unknown"}"
}

internal data class TraceLivePoint(val position: Long, val ahead: Long, val offset: Long?, val playlist: TraceHlsPlaylist?,
                                  val transfer: String? = null) {
    fun describe() = "posMs=${position.takeIf { it >= 0 } ?: "unknown"} aheadMs=${ahead.takeIf { it >= 0 } ?: "unknown"} " +
        "liveOffsetMs=${offset ?: "unknown"} applied=${playlist?.describe() ?: "unknown"}" + transfer?.let { " $it" }.orEmpty()
}

/** No exception text, request data, or stable identifier of an origin leaves this boundary. */
internal data class PlaybackTraceFailure(
    val cause: TraceCause,
    val resource: TraceResource,
    val http: Int?,
    val loadId: Long?,
) {
    fun describe(): String = "cause=${cause.name.lowercase()} resource=${resource.name.lowercase()} " +
        "http=${http ?: "unknown"} load=${loadId ?: "unknown"}"

    companion object {
        fun classify(error: Throwable, load: TraceLoad? = null): PlaybackTraceFailure {
            val status = error.findCause<InvalidResponseCodeException>()?.responseCode?.takeIf { it in 100..599 }
            val code = (error as? PlaybackException)?.errorCode
            val cause = when {
                error.findCause<HlsPlaylistTracker.PlaylistStuckException>() != null -> TraceCause.PLAYLIST_STUCK
                error.findCause<HlsPlaylistTracker.PlaylistResetException>() != null -> TraceCause.PLAYLIST_RESET
                (error as? PlaybackException)?.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> TraceCause.BEHIND_WINDOW
                error.findCause<SSLException>() != null -> TraceCause.TLS
                error.findCause<SocketTimeoutException>() != null -> TraceCause.TIMEOUT
                error.findCause<UnknownHostException>() != null -> TraceCause.DNS
                error.findCause<com.nuvio.tv.core.network.MediaRedirectFailure>() != null -> TraceCause.REDIRECT_POLICY
                status != null -> TraceCause.HTTP
                code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> TraceCause.TIMEOUT
                code == PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED ||
                    code == PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> TraceCause.NETWORK_POLICY
                code == PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE -> TraceCause.CONTENT_TYPE
                code == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
                    code == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> TraceCause.MANIFEST_PARSE
                code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                    code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> TraceCause.MEDIA_PARSE
                code != null && code in 4000..4999 -> TraceCause.DECODER
                code != null && code in 5000..5999 -> TraceCause.AUDIO_OUTPUT
                code != null && code in 6000..6999 -> TraceCause.DRM
                code == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ||
                    error.findCause<androidx.media3.datasource.DataSourceException>()?.reason ==
                    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE -> TraceCause.RANGE
                error.findCause<java.io.EOFException>() != null -> TraceCause.EARLY_EOF
                code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.findCause<SocketException>() != null -> TraceCause.CONNECTION
                error.findCause<androidx.media3.datasource.HttpDataSource.HttpDataSourceException>() != null ->
                    when (error.findCause<androidx.media3.datasource.HttpDataSource.HttpDataSourceException>()?.type) {
                        androidx.media3.datasource.HttpDataSource.HttpDataSourceException.TYPE_OPEN -> TraceCause.IO_OPEN
                        androidx.media3.datasource.HttpDataSource.HttpDataSourceException.TYPE_READ -> TraceCause.IO_READ
                        androidx.media3.datasource.HttpDataSource.HttpDataSourceException.TYPE_CLOSE -> TraceCause.IO_CLOSE
                        else -> TraceCause.UNKNOWN
                    }
                load?.resource == TraceResource.SEGMENT -> TraceCause.SEGMENT_LOAD
                else -> TraceCause.UNKNOWN
            }
            val resource = load?.resource ?: when (cause) {
                TraceCause.PLAYLIST_STUCK, TraceCause.PLAYLIST_RESET, TraceCause.MANIFEST_PARSE -> TraceResource.MANIFEST
                else -> TraceResource.UNKNOWN
            }
            return PlaybackTraceFailure(cause, resource, status, load?.id)
        }
    }
}

internal enum class TraceRecoveryAction(val label: String) {
    WINDOW_FAST("window_fast"),
    GENERIC_RETRY("generic_retry"),
    WAITING("waiting"),
    REOPEN("reopen"),
    RENEWED("renewed"),
    FALLBACK("fallback"),
    TERMINAL("terminal"),
    STABLE_PROGRESS("stable_progress");

    companion object {
        fun fromLabel(value: String) = entries.firstOrNull { it.label == value }
    }
}
