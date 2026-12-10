package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import com.nuvio.tv.core.network.MediaConnectionPhase
import com.nuvio.tv.core.network.MediaConnectionTrace

internal enum class AttemptEngine { MEDIA3, MPV }
internal enum class AttemptDns { SYSTEM, CLOUDFLARE, UNOBSERVED }

internal enum class AttemptEvent(val once: Boolean = false, val keep: Boolean = false) {
    OPEN(keep = true), DNS_START(true, true), DNS_END(true, true), CONNECT(true, true), TLS_START(true, true), TLS_END(true, true),
    FIRST_RESPONSE(keep = true), HTTP_RESPONSE, READY(true, true), FIRST_FRAME(true, true),
    FIRST_AUDIO_CLOCK(true, true), AUDIO_CLOCK, AUDIO_UNDERRUN, BUFFERING, LOADING, LOADED, PLAYING, PAUSE, SEEK,
    NETWORK_CHANGED, PLAYER_ERROR, RECOVERY, RELOAD_SOURCES, CONFIRM_SOURCE,
    REOPEN, SESSION_EXIT, MPV_START(true), MPV_PROGRESS(true), MPV_END, END_OF_MEDIA, TERMINAL(true, true), CLOSED(true, true)
}

internal data class AttemptTimelineEvent(val atMs: Long, val kind: AttemptEvent, val value: Long? = null)
internal data class AttemptTimeline(
    val id: Long,
    val engine: AttemptEngine,
    val dns: AttemptDns,
    val elapsedMs: Long,
    val expiresAtMs: Long?,
    val events: List<AttemptTimelineEvent>,
)

/** Process-local. Inputs contain only typed events, monotonic time and numeric codes/positions. */
internal class PlaybackAttemptHistory(private val clock: () -> Long) {
    private val profiles = mutableMapOf<Int, ArrayDeque<PlaybackAttemptRecord>>()
    private var nextId = 0L

    @Synchronized
    fun open(profileId: Int, engine: AttemptEngine, dns: AttemptDns): PlaybackAttemptRecord {
        val now = clock()
        evictExpired(now)
        val recent = profiles.getOrPut(profileId) { ArrayDeque() }
        if (recent.size == MAX_ATTEMPTS) recent.removeFirst().close()
        return PlaybackAttemptRecord(++nextId, engine, dns, now, clock).also(recent::addLast)
    }

    @Synchronized
    fun read(profileId: Int): List<AttemptTimeline> {
        val now = clock()
        evictExpired(now)
        return profiles[profileId]?.asReversed()?.map { it.snapshot(now) }.orEmpty()
    }

    private fun evictExpired(now: Long) {
        profiles.values.forEach { recent -> recent.removeAll { it.expired(now) } }
        profiles.values.removeAll { it.isEmpty() }
    }

    companion object {
        const val MAX_ATTEMPTS = 3
        const val MAX_EVENTS = 40
        const val TTL_MS = 15 * 60 * 1000L
    }
}

internal val recentPlaybackAttempts = PlaybackAttemptHistory(SystemClock::elapsedRealtime)

internal class PlaybackAttemptRecord(
    private val id: Long,
    val engine: AttemptEngine,
    private val dns: AttemptDns,
    private val start: Long,
    private val clock: () -> Long,
) : MediaConnectionTrace {
    private val events = mutableListOf(AttemptTimelineEvent(0, AttemptEvent.OPEN))
    private val seen = mutableSetOf<AttemptEvent>()
    private var closedAt: Long? = null

    @Synchronized
    fun event(kind: AttemptEvent, value: Long? = null, now: Long = clock()) {
        if (closedAt != null || now < start) return
        val event = if (kind == AttemptEvent.AUDIO_CLOCK && AttemptEvent.FIRST_AUDIO_CLOCK !in seen) {
            AttemptEvent.FIRST_AUDIO_CLOCK
        } else kind
        if (event.once && !seen.add(event)) return
        append(AttemptTimelineEvent(now - start, event, value))
    }

    @Synchronized
    override fun network(phase: MediaConnectionPhase, status: Int?) {
        val kind = when (phase) {
            MediaConnectionPhase.DNS_START -> AttemptEvent.DNS_START
            MediaConnectionPhase.DNS_END -> AttemptEvent.DNS_END
            MediaConnectionPhase.CONNECT -> AttemptEvent.CONNECT
            MediaConnectionPhase.TLS_START -> AttemptEvent.TLS_START
            MediaConnectionPhase.TLS_END -> AttemptEvent.TLS_END
            MediaConnectionPhase.HEADERS -> {
                if (status == null || status !in 100..599 || closedAt != null) return
                if (seen.add(AttemptEvent.FIRST_RESPONSE)) AttemptEvent.FIRST_RESPONSE
                else {
                    // Keep redirects and changes of response status without drowning out player events.
                    if (events.lastOrNull { it.kind in RESPONSE_EVENTS }?.value == status.toLong()) return
                    AttemptEvent.HTTP_RESPONSE
                }
            }
        }
        event(kind, status?.toLong())
    }

    @Synchronized
    fun close(terminal: Boolean = false, code: Int? = null) {
        if (closedAt != null) return
        val now = clock()
        if (terminal) {
            val errorCode = code?.toLong() ?: events.lastOrNull { it.kind == AttemptEvent.PLAYER_ERROR }?.value
            event(AttemptEvent.TERMINAL, errorCode, now)
        }
        event(AttemptEvent.CLOSED, now = now)
        closedAt = now
    }

    @Synchronized
    fun expired(now: Long): Boolean = closedAt?.let { now - it >= PlaybackAttemptHistory.TTL_MS } == true

    @Synchronized
    fun snapshot(now: Long): AttemptTimeline = AttemptTimeline(
        id, engine, dns, (closedAt ?: now) - start, closedAt?.plus(PlaybackAttemptHistory.TTL_MS),
        events.sortedBy(AttemptTimelineEvent::atMs),
    )

    private fun append(event: AttemptTimelineEvent) {
        if (events.size == PlaybackAttemptHistory.MAX_EVENTS) {
            events.removeAt(events.indexOfFirst { !it.kind.keep })
        }
        events.add(event)
    }

    private companion object {
        val RESPONSE_EVENTS = setOf(AttemptEvent.FIRST_RESPONSE, AttemptEvent.HTTP_RESPONSE)
    }
}

/** The transport can survive a prepare() on the same player. Each Call captures one record. */
internal class PlaybackAttemptDiagnostics(private val profileId: Int) {
    private data class Active(val generation: Long, val record: PlaybackAttemptRecord)
    @Volatile private var active: Active? = null

    fun current(generation: Long) = active?.takeIf { it.generation == generation }?.record
    fun event(kind: AttemptEvent, value: Long? = null) { active?.record?.event(kind, value) }

    fun open(generation: Long, engine: AttemptEngine, dns: AttemptDns) {
        close()
        active = Active(generation, recentPlaybackAttempts.open(profileId, engine, dns))
    }

    fun close(terminal: Boolean = false, code: Int? = null) {
        active?.record?.close(terminal, code)
        active = null
    }
}

internal fun mediaAttemptDns(url: String): AttemptDns {
    if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
        return AttemptDns.UNOBSERVED
    }
    return if (com.nuvio.tv.core.network.AppDns.activeCloudflare) AttemptDns.CLOUDFLARE else AttemptDns.SYSTEM
}

internal fun PlayerRuntimeController.openExoRecoveryAttempt() {
    markPlaybackAttempt(AttemptEvent.REOPEN)
    val generation = playbackHttpConsent.generation
    attemptDiagnostics.open(generation, AttemptEngine.MEDIA3, mediaAttemptDns(currentStreamUrl))
    livePlaybackTrace.endAttempt(SystemClock.elapsedRealtime())
    _exoPlayer?.let { observeLiveAttempt(it, generation) }
}

internal fun PlayerRuntimeController.markPlaybackAttempt(kind: AttemptEvent) {
    attemptDiagnostics.event(kind)
    livePlaybackTrace.mark(SystemClock.elapsedRealtime(), kind)
}
