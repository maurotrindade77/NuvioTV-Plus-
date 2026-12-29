package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.local.PlaybackHttpModeState
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.withContext

internal data class StreamSearchRequestKey(
    val profileId: Int,
    val type: String,
    val videoId: String,
    val season: Int?,
    val episode: Int?,
    val sourceConfiguration: String,
    val searchMode: String = "",
    val priorityBingeGroup: String = "",
    // A search with no typed add-on request is independent of the playback HTTP setting.
    val httpPolicy: PlaybackHttpPolicy? = null,
    val onlyOrigin: String? = null,
)

/**
 * Shares source searches while at least one collector still needs them.
 * Completed results are memory-only and short-lived because addon URLs may expire.
 */
internal class StreamSearchSessionCache(
    private val policyState: StateFlow<PlaybackHttpModeState>,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val completedTtlMs: Long = DEFAULT_COMPLETED_TTL_MS,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val activeProfile: StateFlow<Int>? = null,
) {
    private data class Snapshot(
        val result: NetworkResult<List<AddonStreams>>,
        val version: Long,
        val isComplete: Boolean
    )

    private class Session(
        val state: MutableStateFlow<Snapshot>,
        val refreshing: Boolean,
    ) {
        lateinit var job: Job
        @Volatile var invalidated: Boolean = false
        @Volatile var replacement: Session? = null
        var completedAtMs: Long? = null
        var lastSuccessfulResult: NetworkResult.Success<List<AddonStreams>>? = null
        var observers = 0
        val addonJobs = AddonJobs()
        val renewals = mutableMapOf<String, AddonRenewal>()
    }

    internal class AddonJobs {
        private val jobs = mutableMapOf<String, Job>()
        private val superseded = mutableSetOf<String>()

        @Synchronized fun register(key: String, job: Job): Boolean {
            if (key in superseded) return false
            jobs[key] = job
            return true
        }

        @Synchronized fun unregister(key: String, job: Job) {
            if (jobs[key] === job) jobs.remove(key)
        }

        fun supersede(key: String) {
            synchronized(this) {
                superseded += key
                jobs.remove(key)
            }?.cancel()
        }
    }

    internal data class Renewal(val key: StreamSearchRequestKey, val addonKey: String, val generation: Long)
    private class AddonRenewal {
        var generation = 0L
        val rejectedUrls = linkedSetOf<String>()
        var replacement: AddonStreams? = null
        var finished = CompletableDeferred<Unit>()
    }

    private fun Stream.httpUrl(): String? = getStreamUrl()?.toHttpUrlOrNull()?.newBuilder()
        ?.username("")?.password("")?.build()?.toString()

    private val mutex = Mutex()
    private val sessions = LinkedHashMap<StreamSearchRequestKey, Session>(16, 0.75f, true)
    private var renewalGeneration = 0L

    fun observe(
        key: StreamSearchRequestKey,
        forceRefresh: Boolean,
        producer: (AddonJobs) -> Flow<NetworkResult<List<AddonStreams>>>
    ): Flow<NetworkResult<List<AddonStreams>>> = flow {
        val initial = acquireSession(key, forceRefresh, producer) ?: return@flow
        try {
            var next: Session? = initial
            while (next != null) {
                val session = next
                var emittedVersion = -1L
                emitAll(
                    session.state.transformWhile { snapshot ->
                        if (!isCurrent(key) || session.replacement != null || session.invalidated) return@transformWhile false
                        if (snapshot.version != emittedVersion) {
                            emittedVersion = snapshot.version
                            emit(snapshot.result)
                        }
                        !snapshot.isComplete
                    }
                )
                next = session.replacement
            }
        } finally {
            withContext(NonCancellable) { releaseSession(key, initial) }
        }
    }

    suspend fun rejectLink(
        key: StreamSearchRequestKey, addonKey: String, url: String, refreshing: Boolean = true,
    ): Renewal = mutex.withLock {
        removeExpiredLocked()
        val renewal = Renewal(key, addonKey, ++renewalGeneration)
        if (!isCurrent(key)) return@withLock renewal
        for ((cachedKey, session) in sessions) {
            if ((cachedKey.onlyOrigin != null && cachedKey.onlyOrigin != addonKey) ||
                !cachedKey.matchesCachedRequest(key) || cachedKey.httpPolicy !== key.httpPolicy) continue
            val current = snapshotData(session).orEmpty().flatMap { it.streams }.filter { it.addonSourceKey == addonKey }
            val previous = session.renewals[addonKey]
            // A late failure for A must not erase a more recent snapshot that already contains B.
            if (current.none { it.httpUrl() == url } &&
                (current.isNotEmpty() || session.state.value.isComplete && previous?.rejectedUrls?.contains(url) != true)) continue
            val entry = session.renewals.getOrPut(addonKey, ::AddonRenewal)
            if (refreshing) {
                entry.finished.complete(Unit)
                entry.finished = CompletableDeferred()
                entry.generation = renewal.generation
                session.addonJobs.supersede(addonKey)
            } else if (entry.generation == 0L) {
                entry.finished.complete(Unit)
            }
            entry.rejectedUrls += url
            if (entry.rejectedUrls.size > MAX_REJECTED_URLS) entry.rejectedUrls.remove(entry.rejectedUrls.first())
            updateRenewedSnapshot(session)
        }
        renewal
    }

    suspend fun publishRenewedAddon(renewal: Renewal, group: AddonStreams) = mutex.withLock {
        removeExpiredLocked()
        if (!isCurrent(renewal.key)) return@withLock
        for ((key, session) in sessions) {
            if (!key.matchesCachedRequest(renewal.key) || key.httpPolicy !== renewal.key.httpPolicy) continue
            val entry = session.renewals[renewal.addonKey] ?: continue
            if (entry.generation != renewal.generation) continue
            entry.replacement = group
            updateRenewedSnapshot(session)
        }
    }

    suspend fun finishRenewal(renewal: Renewal) = mutex.withLock {
        for ((key, session) in sessions) {
            if (!key.matchesCachedRequest(renewal.key) || key.httpPolicy !== renewal.key.httpPolicy) continue
            val entry = session.renewals[renewal.addonKey] ?: continue
            if (entry.generation == renewal.generation) entry.finished.complete(Unit)
        }
    }

    private suspend fun waitForRenewals(session: Session) {
        while (true) {
            val pending = mutex.withLock { session.renewals.values.firstOrNull { !it.finished.isCompleted }?.finished }
                ?: return
            pending.await()
        }
    }

    private fun updateRenewedSnapshot(session: Session) {
        val snapshot = session.state.value
        val raw = session.lastSuccessfulResult ?: NetworkResult.Success(emptyList())
        val result = applyRenewals(session, raw)
        if (result != snapshot.result && (snapshot.result is NetworkResult.Success || result.data.isNotEmpty())) {
            session.state.value = snapshot.copy(result = result, version = snapshot.version + 1)
        }
    }

    /**
     * Streams already held for this episode, without starting a search.
     * The addon, plugin, and debrid setup must match. A different search mode for the
     * same preferred plugin is still visible. When the caller names a plugin priority,
     * another plugin's cache is not returned. When the caller does not, a single
     * cached priority is used; several competing priorities are left unresolved.
     */
    suspend fun peek(key: StreamSearchRequestKey): List<AddonStreams>? = mutex.withLock {
        if (!isCurrent(key)) return@withLock null
        removeExpiredLocked()
        val matches = sessions.filterKeys { isCurrent(it) && it.onlyOrigin == key.onlyOrigin && it.matchesCachedRequest(key) }
        if (matches.isEmpty()) return@withLock null
        val samePriority = matches.filterKeys { it.priorityBingeGroup == key.priorityBingeGroup }
        val candidates = when {
            samePriority.isNotEmpty() -> samePriority
            key.priorityBingeGroup.isNotEmpty() -> return@withLock null
            matches.keys.map { it.priorityBingeGroup }.distinct().size == 1 -> matches
            else -> return@withLock null
        }
        val ordered = candidates.entries.sortedWith(
            compareByDescending<Map.Entry<StreamSearchRequestKey, Session>> { it.key == key }
                .thenByDescending { it.key.searchMode.isEmpty() }
        )
        val current = ordered.filter { isCurrent(it.key) }
        current.firstNotNullOfOrNull { snapshotData(it.value)?.takeIf { streams -> streams.isNotEmpty() } }
            ?: current.firstNotNullOfOrNull { snapshotData(it.value) }
    }

    private suspend fun acquireSession(
        key: StreamSearchRequestKey,
        forceRefresh: Boolean,
        producer: (AddonJobs) -> Flow<NetworkResult<List<AddonStreams>>>
    ): Session? {
        var created: Session? = null
        val selected = mutex.withLock {
            if (!isCurrent(key)) return@withLock null
            removeExpiredLocked()
            removeObsoleteSessionsLocked(key)

            val superseded = if (forceRefresh) {
                sessions[key]?.takeIf { it.refreshing && !it.state.value.isComplete }?.let {
                    it.observers++
                    return@withLock it
                }
                sessions.remove(key)
            } else {
                sessions[key]?.let {
                    it.observers++
                    return@withLock it
                }
                null
            }

            createSession(key, forceRefresh, producer).also { session ->
                sessions[key] = session
                session.observers = 1
                superseded?.let { previous ->
                    if (!previous.state.value.isComplete) {
                        session.observers += previous.observers
                        previous.replacement = session
                    }
                    previous.cancelAndComplete()
                }
                trimToSizeLocked()
                created = session
            }
        }
        created?.job?.start()
        return selected
    }

    private suspend fun releaseSession(key: StreamSearchRequestKey, initial: Session) = mutex.withLock {
        var owner = initial
        while (true) owner = owner.replacement ?: break
        owner.observers--
        if (owner.observers == 0 && !owner.state.value.isComplete && sessions[key] === owner) {
            sessions.remove(key)
            owner.cancelAndComplete()
        }
    }

    private fun createSession(
        key: StreamSearchRequestKey,
        forceRefresh: Boolean,
        producer: (AddonJobs) -> Flow<NetworkResult<List<AddonStreams>>>
    ): Session {
        val session = Session(
            MutableStateFlow(
                Snapshot(
                    result = NetworkResult.Loading,
                    version = 0L,
                    isComplete = false
                )
            ),
            refreshing = forceRefresh,
        )
        session.job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                coroutineScope {
                    val search = coroutineContext.job
                    val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                        if (activeProfile == null) policyState.first { !isCurrent(key) }
                        else combine(policyState, activeProfile) { _, _ -> isCurrent(key) }.first { !it }
                        search.cancel()
                    }
                    try {
                        if (isCurrent(key)) producer(session.addonJobs).collect { result ->
                            if (isCurrent(key) && !session.invalidated) {
                                publish(key, session, result)
                            }
                        }
                        waitForRenewals(session)
                    } finally {
                        watcher.cancel()
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                publish(key, session, NetworkResult.Error(error.message ?: "Failed to fetch streams"))
            } finally {
                withContext(NonCancellable) { completeSession(key, session) }
            }
        }
        return session
    }

    private suspend fun publish(key: StreamSearchRequestKey, session: Session, result: NetworkResult<List<AddonStreams>>) = mutex.withLock {
        val current = session.state.value
        if (current.isComplete || !isCurrent(key) || sessions[key] !== session) return@withLock
        if (result is NetworkResult.Error && session.renewals.values.any { !it.finished.isCompleted }) return@withLock
        if (result is NetworkResult.Success && result.data.isNotEmpty()) session.lastSuccessfulResult = result
        val accepted = if (result is NetworkResult.Success) applyRenewals(session, result) else result
        session.state.value = Snapshot(accepted, current.version + 1, isComplete = false)
    }

    private fun applyRenewals(
        session: Session,
        result: NetworkResult.Success<List<AddonStreams>>,
    ): NetworkResult.Success<List<AddonStreams>> {
        if (session.renewals.isEmpty()) return result
        val groups = result.data.toMutableList()
        for ((addonKey, renewal) in session.renewals) {
            val replacement = renewal.replacement
            val index = groups.indexOfFirst { group -> group.streams.any { it.addonSourceKey == addonKey } }
                .takeIf { it >= 0 } ?: groups.indexOfFirst { it.addonName == replacement?.addonName }
            if (index >= 0) {
                val group = groups[index]
                val updated = if (replacement == null) group.streams
                    else group.streams.filterNot { it.addonSourceKey == addonKey } + replacement.streams
                groups[index] = group.copy(streams = updated.filterNot { it.addonSourceKey == addonKey && it.httpUrl() in renewal.rejectedUrls })
            } else if (replacement != null) {
                groups += replacement.copy(streams = replacement.streams.filterNot { it.httpUrl() in renewal.rejectedUrls })
            }
        }
        return NetworkResult.Success(groups.filter { it.streams.isNotEmpty() }).also { it.searchProgress = result.searchProgress }
    }

    private suspend fun completeSession(key: StreamSearchRequestKey, session: Session) {
        mutex.withLock {
            if (session.invalidated || sessions[key] !== session) return@withLock
            session.state.update { current ->
                if (isCurrent(key) && current.result !is NetworkResult.Success &&
                    (session.lastSuccessfulResult != null || session.renewals.isNotEmpty())) {
                    val lastSuccess = session.lastSuccessfulResult ?: NetworkResult.Success(emptyList())
                    Snapshot(result = applyRenewals(session, lastSuccess), version = current.version + 1, isComplete = true)
                } else {
                    current.copy(isComplete = true)
                }
            }
            if (isCurrent(key) && (snapshotData(session)?.isNotEmpty() == true || session.renewals.isNotEmpty())) {
                session.completedAtMs = nowMs()
            } else {
                sessions.remove(key)
            }
        }
    }

    private fun removeObsoleteSessionsLocked(requestedKey: StreamSearchRequestKey) {
        val iterator = sessions.entries.iterator()
        while (iterator.hasNext()) {
            val (existingKey, session) = iterator.next()
            val belongsToAnotherProfile = existingKey.profileId != requestedKey.profileId
            // Search mode and the preferred plugin are different sessions for the same
            // episode, not a new addon setup. Replacing one must not abort the other.
            val sourceConfigurationChanged = existingKey.matchesMediaRequest(requestedKey) &&
                existingKey.sourceConfiguration != requestedKey.sourceConfiguration
            if (belongsToAnotherProfile || sourceConfigurationChanged || !isCurrent(existingKey)) {
                iterator.remove()
                session.cancelAndComplete()
            }
        }
    }

    private fun removeExpiredLocked() {
        val now = nowMs()
        val iterator = sessions.entries.iterator()
        while (iterator.hasNext()) {
            val session = iterator.next().value
            val completedAt = session.completedAtMs ?: continue
            if (now - completedAt >= completedTtlMs) {
                iterator.remove()
                session.cancelAndComplete()
            }
        }
    }

    private fun trimToSizeLocked() {
        while (sessions.size > maxEntries) {
            val iterator = sessions.entries.iterator()
            if (!iterator.hasNext()) return
            val session = iterator.next().value
            iterator.remove()
            session.cancelAndComplete()
        }
    }

    private fun Session.cancelAndComplete() {
        invalidated = true
        state.update { current -> current.copy(isComplete = true) }
        job.cancel()
    }

    private fun snapshotData(session: Session): List<AddonStreams>? =
        (session.state.value.result as? NetworkResult.Success)?.data
            ?: session.lastSuccessfulResult?.let { applyRenewals(session, it).data }

    private fun StreamSearchRequestKey.matchesMediaRequest(other: StreamSearchRequestKey): Boolean =
        profileId == other.profileId &&
            type == other.type &&
            videoId == other.videoId &&
            season == other.season &&
            episode == other.episode

    private fun StreamSearchRequestKey.matchesCachedRequest(other: StreamSearchRequestKey): Boolean =
        matchesMediaRequest(other) && sourceConfiguration == other.sourceConfiguration &&
            (httpPolicy == null || httpPolicy === other.httpPolicy)

    private fun isCurrent(key: StreamSearchRequestKey): Boolean =
        (activeProfile == null || activeProfile.value == key.profileId) &&
            (key.httpPolicy == null || policyState.value.policy === key.httpPolicy)

    private companion object {
        const val DEFAULT_COMPLETED_TTL_MS = 15 * 60 * 1_000L
        const val DEFAULT_MAX_ENTRIES = 12
        const val MAX_REJECTED_URLS = 32
    }
}
