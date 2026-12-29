package com.nuvio.tv.domain.repository

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.Meta
import kotlinx.coroutines.flow.Flow

data class ChannelMeta(val meta: Meta? = null, val cached: Boolean = false, val error: Int? = null)

interface MetaRepository {
    // Native TV navigation only. Never alias "tv" to an episodic VOD identifier.
    suspend fun channelMeta(addon: com.nuvio.tv.domain.model.Addon, type: String, id: String,
                            scope: String, cachedOnly: Boolean = false): ChannelMeta = ChannelMeta()

    fun getMeta(
        addonBaseUrl: String,
        type: String,
        id: String
    ): Flow<NetworkResult<Meta>>
    
    fun getMetaFromAllAddons(
        type: String,
        id: String,
        sourceAddonBaseUrl: String? = null
    ): Flow<NetworkResult<Meta>>

    /** One ordered pass, including the catalog provider at most once. */
    fun getMetaForDetails(
        type: String,
        id: String,
        preferredAddonBaseUrl: String?
    ): Flow<NetworkResult<Meta>>

    fun getMetaFromPrimaryAddon(
        type: String,
        id: String
    ): Flow<NetworkResult<Meta>>

    /**
     * Returns cached meta if available (no network call). Useful for
     * reading backdrop URLs synchronously before navigation.
     */
    fun getCachedMeta(type: String, id: String): Meta?
    
    fun clearCache()
}
