package com.nuvio.tv.core.network

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.core.util.findCause
import kotlinx.coroutines.CancellationException
import retrofit2.Response

suspend fun <T> safeApiCall(
    context: Context,
    apiCall: suspend () -> Response<T>
): NetworkResult<T> {
    return try {
        val response = apiCall()
        if (response.isSuccessful) {
            response.body()?.let {
                NetworkResult.Success(it)
            } ?: NetworkResult.Error(context.getString(R.string.network_error_empty_response_body))
        } else {
            NetworkResult.Error(response.message(), response.code())
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val dnsFailure = e.findCause<CloudflareDns.LookupFailure>()
        val message = if (dnsFailure != null) {
            context.getString(R.string.dns_resolution_error)
        } else {
            e.message ?: context.getString(R.string.network_error_unknown)
        }
        val code = if (dnsFailure is CloudflareDns.Busy) NetworkResult.DNS_BUSY_CODE else null
        NetworkResult.Error(message, code)
    }
}
