package com.nuvio.tv.data.repository

import com.nuvio.tv.data.local.ToolOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import retrofit2.Response
import java.net.SocketTimeoutException

/** Classify the transport response before mapping, deduplication or filtering. */
internal suspend fun <T: Any> observeResponse(
    finish: ((ToolOutcome) -> Unit)?,
    empty: (T) -> Boolean,
    request: suspend () -> Response<T>
): Response<T> {
    if (finish == null) return request()
    val result = try {
        request()
    } catch (error: Exception) {
        finish(when (error) {
            is TimeoutCancellationException, is SocketTimeoutException -> ToolOutcome.TIMEOUT
            is CancellationException -> ToolOutcome.CANCEL
            else -> ToolOutcome.FAILURE
        })
        throw error
    }
    finish(when {
        result.code() == 408 || result.code() == 504 -> ToolOutcome.TIMEOUT
        !result.isSuccessful -> ToolOutcome.FAILURE
        result.body()?.let(empty) != false -> ToolOutcome.EMPTY
        else -> ToolOutcome.OK
    })
    return result
}
