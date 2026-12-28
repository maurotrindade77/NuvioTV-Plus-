package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.domain.repository.AddonSourceRenewal
import com.nuvio.tv.domain.repository.RejectedAddonSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/** One recovery session only. No result cache and no sharing across installations or policies. */
internal class PlaybackRenewals {
    private data class Key(val request: RejectedAddonSource, val generation: Long,
                           val command: Long, val policy: Any, val network: Any?)
    private class Pending(val work: Deferred<AddonSourceRenewal>) { var users = 0 }
    private val work = mutableMapOf<Key, Pending>()

    suspend fun run(scope: CoroutineScope, request: RejectedAddonSource, generation: Long,
                    command: Long, policy: Any, network: Any?,
                    lookup: suspend () -> AddonSourceRenewal): AddonSourceRenewal {
        val key = Key(request, generation, command, policy, network)
        val pending = synchronized(work) {
            val previous = work[key]?.takeUnless { it.work.isCompleted }
            (previous ?: Pending(scope.async(start = CoroutineStart.LAZY) { lookup() })
                .also { work[key] = it }).also { it.users++ }
        }
        return try {
            pending.work.await()
        } finally {
            synchronized(work) {
                if (--pending.users == 0 && work[key] === pending) {
                    work.remove(key)
                    pending.work.cancel()
                }
            }
        }
    }
}

internal suspend fun PlayerRuntimeController.renewSelectedAddon(request: RejectedAddonSource): AddonSourceRenewal {
    val mode = deviceLocalPlayerPreferences.playbackHttpMode
    val policy = mode.state.value.policy ?: return streamRepository.renewRejectedSource(request)
    val attempt = playbackHttpConsent.generation
    val serial = commandSerial
    val network = currentPlaybackNetwork(context)
    fun current() = serial == commandSerial && attempt == playbackHttpConsent.generation &&
        mode.state.value.policy === policy && currentPlaybackNetwork(context) == network &&
        currentStreamUrl == request.url && profileId == request.profileId &&
        currentAddonSourceKey == request.addonSourceKey
    val result = playbackRecoverySession.renewals.run(scope, request, attempt, serial, policy, network) {
        if (current()) streamRepository.renewRejectedSource(request) else AddonSourceRenewal()
    }
    return if (current()) result else AddonSourceRenewal()
}
