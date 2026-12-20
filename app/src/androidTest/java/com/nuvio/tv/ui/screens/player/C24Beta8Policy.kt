package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.nuvio.tv.core.util.findCause
import java.net.SocketTimeoutException

// Android test only. NuvioMedia/NuvioTV e52632387e4f3895beaa46cecb34d7741fa301d8.
// PlayerMediaSourceFactory.kt and PlayerRuntimeControllerErrorRecovery.kt.
// Symbols renamed to isolate the official loader policy from the app under test.
internal class C24Beta8Policy : DefaultLoadErrorHandlingPolicy(6) {
    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo
    ): LoadErrorHandlingPolicy.FallbackSelection? {
        val responseCode = loadErrorInfo.exception
            .findCause<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
            ?.responseCode
        if (
            shouldPreferAlternativeBeta8(
                responseCode = responseCode,
                dataType = loadErrorInfo.mediaLoadData.dataType,
                alternativeTrackAvailable = fallbackOptions.isFallbackAvailable(
                    LoadErrorHandlingPolicy.FALLBACK_TYPE_TRACK
                )
            )
        ) {
            // A media-segment 404 belongs to the selected rendition. Exclude that
            // rendition first so HLS can continue with another compatible track.
            return LoadErrorHandlingPolicy.FallbackSelection(
                LoadErrorHandlingPolicy.FALLBACK_TYPE_TRACK,
                DefaultLoadErrorHandlingPolicy.DEFAULT_TRACK_EXCLUSION_MS
            )
        }
        return super.getFallbackSelectionFor(fallbackOptions, loadErrorInfo)
    }

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val httpException = loadErrorInfo.exception.findCause<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
        if (httpException != null) {
            val code = httpException.responseCode
            if (isPermanentBeta8(code)) {
                return androidx.media3.common.C.TIME_UNSET
            }
        }
        val timeout = loadErrorInfo.exception.findCause<SocketTimeoutException>() != null
        return if (timeout) {
            when (loadErrorInfo.errorCount) {
                1 -> 750L
                2 -> 1500L
                else -> 3000L
            }
        } else super.getRetryDelayMsFor(loadErrorInfo)
    }
}

private fun shouldPreferAlternativeBeta8(
    responseCode: Int?,
    dataType: Int,
    alternativeTrackAvailable: Boolean
): Boolean =
    responseCode == 404 &&
        dataType == C.DATA_TYPE_MEDIA &&
        alternativeTrackAvailable
private fun isPermanentBeta8(code: Int): Boolean =
    code == 400 || code == 401 || code == 403 || code == 404 || code == 410 || code == 426
