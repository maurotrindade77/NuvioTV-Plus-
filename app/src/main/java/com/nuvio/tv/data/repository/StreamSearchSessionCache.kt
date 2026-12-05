package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.local.PlaybackHttpModeState
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.CancellationException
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
)

/**
 * Keeps a small set of source searches alive independently of UI collectors.
 * Completed results are memory-only and short-lived because addon URLs may expire.
 */
internal class StreamSearchSessionCache(
    private val policyState: StateFlow<PlaybackHttpModeState>,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val completedTtlMs: Long = DEFAULT_COMPLETED_TTL_MS,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES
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
        val rejected = mutableSetOf<RejectedStreamLink>()
    }

    private data class RejectedStreamLink(val addonKey: String, val url: String) {
        fun matches(stream: Stream): Boolean = stream.addonSourceKey == addonKey &&
            stream.getStreamUrl()?.toHttpUrlOrNull()?.newBuilder()?.username("")?.password("")?.build()?.toString() == url
    }

    private val mutex = Mutex()
    private val sessions = LinkedHashMap<StreamSearchRequestKey, Session>(16, 0.75f, true)

    fun observe(
        key: StreamSearchRequestKey,
        forceRefresh: Boolean,
        producer: () -> Flow<NetworkResult<List<AddonStreams>>>
    ): Flow<NetworkResult<List<AddonStreams>>> = flow {
        var next = acquireSession(key, forceRefresh, producer)
        while (next != null) {
            val session = next
            var emittedVersion = -1L
            emitAll(
                session.state.transformWhile { snapshot ->
                    if (!isCurrent(key) || session.replacement != null) return@transformWhile false
                    if (snapshot.version != emittedVersion) {
                        emittedVersion = snapshot.version
                        emit(snapshot.result)
                    }
                    !snapshot.isComplete
                }
            )
            next = session.replacement
        }
    }

    /** Completed entries containing the rejected URL are evicted. An active shared search keeps its other results. */
    suspend fun rejectLink(key: StreamSearchRequestKey, addonKey: String, url: String) = mutex.withLock {
        if (!isCurrent(key)) return@withLock
        val rejection = RejectedStreamLink(addonKey, url)
        val iterator = sessions.iterator()
        while (iterator.hasNext()) {
            val (cachedKey, session) = iterator.next()
            if (!cachedKey.matchesCachedRequest(key) || cachedKey.httpPolicy !== key.httpPolicy) continue
            val containsLink = snapshotData(session).orEmpty().any { group -> group.streams.any(rejection::matches) }
            if (session.state.value.isComplete) {
                if (containsLink) iterator.remove()
            } else {
                session.rejected += rejection
                val current = session.state.value
                val sanitized = sanitize(session, current.result)
                session.lastSuccessfulResult = (session.lastSuccessfulResult?.let { sanitize(session, it) } as? NetworkResult.Success)
                    ?.takeIf { it.data.isNotEmpty() }
                if (sanitized != current.result) session.state.value = current.copy(result = sanitized, version = current.version + 1)
            }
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
        val matches = sessions.filterKeys { isCurrent(it) && it.matchesCachedRequest(key) }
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
        producer: () -> Flow<NetworkResult<List<AddonStreams>>>
    ): Session? {
        var created: Session? = null
        val selected = mutex.withLock {
            if (!isCurrent(key)) return@withLock null
            removeExpiredLocked()
            removeObsoleteSessionsLocked(key)

            val superseded = if (forceRefresh) {
                sessions[key]?.takeIf { it.refreshing && !it.state.value.isComplete }?.let { return@withLock it }
                sessions.remove(key)
            } else {
                sessions[key]?.let { return@withLock it }
                null
            }

            createSession(key, forceRefresh, producer).also { session ->
                sessions[key] = session
                superseded?.let { previous ->
                    if (!previous.state.value.isComplete) previous.replacement = session
                    previous.cancelAndComplete()
                }
                trimToSizeLocked()
                created = session
            }
        }
        withContext(NonCancellable) {
            created?.job?.start()
        }
        return selected
    }

    private fun createSession(
        key: StreamSearchRequestKey,
        forceRefresh: Boolean,
        producer: () -> Flow<NetworkResult<List<AddonStreams>>>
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
                    val watcher = key.httpPolicy?.let { policy ->
                        launch(start = CoroutineStart.UNDISPATCHED) {
                            policyState.first { it.policy !== policy }
                            search.cancel()
                        }
                    }
                    try {
                        if (isCurrent(key)) producer().collect { result ->
                            if (isCurrent(key) && !session.invalidated) {
                                publish(key, session, result)
                            }
                        }
                    } finally {
                        watcher?.cancel()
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
        if (current.isComplete || !isCurrent(key)) return@withLock
        val accepted = sanitize(session, result)
        if (accepted is NetworkResult.Success && accepted.data.isNotEmpty()) session.lastSuccessfulResult = accepted
        session.state.value = Snapshot(accepted, current.version + 1, isComplete = false)
    }

    private fun sanitize(session: Session, result: NetworkResult<List<AddonStreams>>): NetworkResult<List<AddonStreams>> {
        if (session.rejected.isEmpty() || result !is NetworkResult.Success) return result
        return NetworkResult.Success(result.data.mapNotNull { group ->
            val usable = group.streams.filterNot { stream -> session.rejected.any { it.matches(stream) } }
            group.copy(streams = usable).takeIf { usable.isNotEmpty() }
        })
    }

    private suspend fun completeSession(key: StreamSearchRequestKey, session: Session) {
        mutex.withLock {
            if (session.invalidated || sessions[key] !== session) return@withLock
            session.state.update { current ->
                val lastSuccess = session.lastSuccessfulResult
                if (isCurrent(key) && lastSuccess != null && current.result !is NetworkResult.Success) {
                    Snapshot(result = lastSuccess, version = current.version + 1, isComplete = true)
                } else {
                    current.copy(isComplete = true)
                }
            }
            if (isCurrent(key) && session.lastSuccessfulResult != null && session.rejected.isEmpty()) {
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
            ?: session.lastSuccessfulResult?.data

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
        key.httpPolicy == null || policyState.value.policy === key.httpPolicy

    private companion object {
        const val DEFAULT_COMPLETED_TTL_MS = 15 * 60 * 1_000L
        const val DEFAULT_MAX_ENTRIES = 12
    }
}
