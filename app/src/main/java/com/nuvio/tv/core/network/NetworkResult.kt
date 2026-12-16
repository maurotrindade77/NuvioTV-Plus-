package com.nuvio.tv.core.network

enum class OriginStatus { SEARCHING, EMPTY, READY, FAILED, TIMEOUT, UNKNOWN }
data class OriginProgress(val key: String, val name: String, val status: OriginStatus)
typealias SearchProgress = kotlinx.coroutines.flow.StateFlow<List<OriginProgress>>

sealed class NetworkResult<out T> {
    // Optional side channel. Never attached to the shared Loading singleton. Updating it
    // does not emit another playable batch to autoplay, fallback or prefetch consumers.
    var searchProgress: SearchProgress? = null
        internal set

    data class Success<T>(val data: T) : NetworkResult<T>()
    data class Error(val message: String, val code: Int? = null) : NetworkResult<Nothing>()
    data object Loading : NetworkResult<Nothing>()

    companion object {
        /**
         * Sentinel error code used by MetaRepository to signal that the requested
         * metadata is already available from the catalog source addon, so no
         * additional network request was made. Callers should treat the existing
         * catalog data as sufficient and mark the item as resolved.
         */
        const val SOURCE_SUFFICIENT_CODE = -9999

        /**
         * Sentinel error code used by MetaRepository when every addon answered and none of them
         * carries the requested item. The lookup did not fail, so callers should treat the result
         * as final and not retry it; a transport failure returns a plain Error instead.
         */
        const val META_NOT_FOUND_CODE = -9998

        /** A Cloudflare DNS lookup was rejected by its bounded admission queue. */
        internal const val DNS_BUSY_CODE = -9997
    }
}
