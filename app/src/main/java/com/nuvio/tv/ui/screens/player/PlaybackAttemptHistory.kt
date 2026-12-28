package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import com.nuvio.tv.core.network.MediaConnectionPhase
import com.nuvio.tv.core.network.MediaConnectionTrace
import java.util.UUID
import java.util.WeakHashMap

internal enum class SeekOrigin { CHAPTER, INTERVAL, STEP, PREVIEW, ABSOLUTE }
internal enum class SeekSync { EXACT, PREVIOUS, NEXT, CLOSEST }
internal enum class SeekOutcome { READY, PAUSED_READY, ADVANCED, ABANDONED }
internal enum class AttemptEngine { MEDIA3, MPV }
internal enum class AttemptDns { SYSTEM, CLOUDFLARE, UNOBSERVED }

internal enum class AttemptEvent(val once: Boolean = false, val keep: Boolean = false) {
    OPEN(keep = true), DNS_START(true, true), DNS_END(true, true), CONNECT(true, true), TLS_START(true, true), TLS_END(true, true),
    FIRST_RESPONSE(keep = true), HTTP_RESPONSE, READY(true, true), FIRST_FRAME(true, true),
    FIRST_AUDIO_CLOCK(true, true), AUDIO_CLOCK, AUDIO_UNDERRUN, BUFFERING, LOADING, LOADED, PLAYING, PAUSE, SEEK,
    NETWORK_CHANGED, PLAYER_ERROR, LOAD_ERROR, LOAD_CANCELED, RECOVERY, RELOAD_SOURCES, CONFIRM_SOURCE,
    REOPEN, SESSION_EXIT, MPV_START(true), MPV_PROGRESS(true), MPV_END, END_OF_MEDIA, TERMINAL(true, true), CLOSED(true, true)
}

internal data class AttemptTimelineEvent(
    val atMs: Long,
    val kind: AttemptEvent,
    val value: Long? = null,
    val failure: PlaybackTraceFailure? = null,
    val recovery: TraceRecoveryAction? = null,
    val livePoint: TraceLivePoint? = null,
    val metrics: String? = null,
)
internal data class AttemptTimeline(
    val id: Long,
    val engine: AttemptEngine,
    val dns: AttemptDns,
    val elapsedMs: Long,
    val expiresAtMs: Long?,
    val events: List<AttemptTimelineEvent>,
    val sessionId: String?,
    val startedAtElapsedMs: Long,
    val lastAppliedPlaylist: TraceHlsPlaylist?,
    val dnsSummary: PlaybackDnsSummary? = null,
    val summary: AttemptSummary? = null,
    val lastHlsMiss: String? = null,
    val mediaDetails: List<String> = emptyList(),
)

/** Process-local. Inputs contain only typed events, monotonic time and numeric codes/positions. */
internal class PlaybackAttemptHistory(private val clock: () -> Long) {
    private val profiles = mutableMapOf<Int, ArrayDeque<PlaybackAttemptRecord>>()
    private var nextId = 0L

    @Synchronized
    fun open(profileId: Int, engine: AttemptEngine, dns: AttemptDns, sessionId: String? = null, preparation: Int = 1): PlaybackAttemptRecord {
        val now = clock()
        evictExpired(now)
        val recent = profiles.getOrPut(profileId) { ArrayDeque() }
        if (recent.size == MAX_ATTEMPTS) recent.removeFirst().close()
        return PlaybackAttemptRecord(++nextId, engine, dns, now, clock, sessionId, preparation).also(recent::addLast)
    }

    @Synchronized
    fun read(profileId: Int): List<AttemptTimeline> {
        val now = clock()
        evictExpired(now)
        return profiles[profileId]?.asReversed()?.map { it.snapshot(now) }.orEmpty()
    }

    @Synchronized
    fun clear(profileId: Int) {
        // Detach the records. A late event can only update the detached instance.
        profiles.remove(profileId)
    }

    /** Only the transient attempt index knows which local row belongs to a session. */
    @Synchronized
    fun correlation(profileId: Int, item: String): Pair<String,Long?>? {
        val now = clock()
        evictExpired(now)
        val record = profiles[profileId]?.lastOrNull { it.belongsTo(item) } ?: return null
        val timeline = record.snapshot(now)
        return timeline.sessionId?.take(8)?.let { it to timeline.expiresAtMs }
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

/** Identity is local to one preparation. Two attempts may have the same ordinal. */
internal class AttemptCommand(val ordinal: Int)

internal class PlaybackAttemptRecord(
    val id: Long,
    val engine: AttemptEngine,
    private val dns: AttemptDns,
    private val start: Long,
    private val clock: () -> Long,
    private val sessionId: String?,
    private val preparation: Int = 1,
) : MediaConnectionTrace {
    private val aggregate = AttemptAccumulator().apply { add(AttemptTimelineEvent(0, AttemptEvent.OPEN)) }
    private var usageRow: String? = null

    @Synchronized fun bindVisit(item: String) { if (closedAt == null) usageRow = item }
    @Synchronized fun belongsTo(item: String) = item == usageRow
    @Synchronized fun firstBodyByte() { if (closedAt == null) aggregate.body(clock()-start) }

    private val events = mutableListOf(AttemptTimelineEvent(0, AttemptEvent.OPEN))
    val dnsEvidence = PlaybackDnsEvidence(start, dns)
    private val seen = mutableSetOf<AttemptEvent>()
    private var closedAt: Long? = null
    private val loads = WeakHashMap<Throwable, TraceLoad>()
    private var playlist: TraceHlsPlaylist? = null

    private val recentErrors = linkedMapOf<Long, Pair<Int, Long>>()
    private var firstFailure: AttemptTimelineEvent? = null
    private class RangeState {
        var firstHeader = true
        var firstCheck = true
        var afterFailure = false

        fun failed() {
            firstHeader = true
            firstCheck = true
            afterFailure = true
        }
    }

    private var ranges = RangeState()
    private var unbound = RangeState()
    private var command = AttemptCommand(0)

    // Capture when creating the Call. Never infer the command at response time.
    @Synchronized fun captureCommand(): AttemptCommand? = command.takeIf { closedAt == null }

    @Synchronized
    fun generation(value: Long) {
        if (closedAt == null) events[0] = events[0].copy(metrics = "generation=$value")
    }

    @Synchronized
    fun requestSeek(origin: SeekOrigin, from: Long, target: Long, sync: SeekSync, paused: Boolean): AttemptCommand? {
        if (closedAt != null) return null
        ranges = RangeState()
        unbound = RangeState()
        command = AttemptCommand(command.ordinal + 1)
        val at = clock() - start
        aggregate.seek(SeekSummary(command.ordinal, origin, at, from, target))
        append(AttemptTimelineEvent(at, AttemptEvent.SEEK, target,
            metrics = "cmd=${command.ordinal} $origin fromMs=$from $sync paused=$paused pending"))
        return command
    }

    @Synchronized
    fun seekResult(position: Long, outcome: SeekOutcome, source: AttemptCommand? = captureCommand(), aheadMs: Long? = null) {
        if (closedAt != null || command.ordinal == 0 || source !== command) return
        val event = AttemptTimelineEvent(clock() - start, AttemptEvent.SEEK, position,
            metrics = "cmd=${command.ordinal} $outcome" + (aheadMs?.let { " aheadMs=$it" } ?: ""))
        aggregate.result(command.ordinal, outcome, event)
        append(event)
    }

    @Synchronized
    fun heldSeek(source: AttemptCommand?, position: Long, aheadMs: Long, checkpoint: Long?) {
        if (closedAt != null || command.ordinal == 0 || source !== command) return
        val event = AttemptTimelineEvent(clock() - start, AttemptEvent.SEEK, position,
            metrics = "cmd=${command.ordinal} READY heldMs=${checkpoint ?: "?"} aheadMs=$aheadMs pending")
        aggregate.held(command.ordinal, event)
        append(event)
    }

    // Header receipt alone says nothing about the representation, body or playback.
    @Synchronized
    fun range(status: Int, requested: String?, served: String?, source: AttemptCommand? = null) {
        val state = rangeState(source) ?: return
        if (status !in 400..599 && (status != 200 && status != 206 || !state.firstHeader)) return
        val detail = rangeDetail(status, requested, served) ?: return
        if (status >= 400) state.failed() else state.firstHeader = false
        append(AttemptTimelineEvent(clock() - start, AttemptEvent.HTTP_RESPONSE, status.toLong(),
            metrics = "cmd=${source?.ordinal ?: "?"} headers $detail"))
    }

    // Only the progressive interceptor has checked length, identity and the requested offset.
    @Synchronized
    fun checkedRange(source: AttemptCommand?, status: Int, requested: String?, served: String?, issue: IntervalIssue?) {
        val state = rangeState(source) ?: return
        if (issue != null) {
            intervalIssue(issue)
            state.failed()
        }
        if (!state.firstCheck || status != 200 && status != 206) return
        val detail = rangeDetail(status, requested, served) ?: return
        val result = when {
            issue != null -> "rejected=$issue"
            status == 200 -> "checked=full"
            else -> "checked=partial"
        }
        val event = AttemptTimelineEvent(clock() - start, AttemptEvent.HTTP_RESPONSE, status.toLong(),
            metrics = "cmd=${source?.ordinal ?: "?"} $result $detail")
        if (issue == null) {
            if (source != null && state.afterFailure) aggregate.recoveredRange(source.ordinal, event)
            state.firstCheck = false
            state.afterFailure = false
        }
        append(event)
    }

    private fun rangeState(source: AttemptCommand?): RangeState? = when {
        closedAt != null -> null
        source == null -> unbound
        source === command -> ranges
        else -> null
    }

    // Only numeric byte intervals survive parsing. Never keep response or request headers.
    private fun rangeDetail(status: Int, requested: String?, served: String?): String? {
        val ask = requested?.takeIf { it.length <= 48 }?.let { REQUEST.matchEntire(it) } ?: return null
        val begin = ask.groupValues[1].toLongOrNull() ?: return null
        val end = ask.groupValues[2].toLongOrNull()
        if (ask.groupValues[2].isNotEmpty() && (end == null || end < begin)) return null
        val response = if (status == 206 && served != null && served.length <= 72) CONTENT.matchEntire(served) else null
        val lo = response?.groupValues?.get(1)?.toLongOrNull()
        val hi = response?.groupValues?.get(2)?.toLongOrNull()
        val actual = if (lo != null && hi != null && hi >= lo) "$lo-$hi" else "?"
        return "Range=$begin-${end ?: ""} Content-Range=$actual"
    }

    fun startedBefore(timeMs: Long) = start <= timeMs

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
    fun loadFault(now: Long, resource: TraceResource, id: Long, error: Throwable?, point: TraceLivePoint? = null,
        bytes: Long? = null, durationMs: Long? = null): PlaybackTraceFailure? {
        if (closedAt != null || now < start) return null
        if (error != null) dnsEvidence.failed(now, error, resource)
        val load = TraceLoad(id, resource)
        if (error != null) {
            if (loads.size >= 32) loads.clear()
            loads[error] = load
        }
        val evidence = if (error != null) PlaybackTraceFailure.classify(error, load)
            else PlaybackTraceFailure(TraceCause.UNKNOWN, load.resource, null, load.id)
        val previous = recentErrors.remove(id)
        val count = (previous?.first ?: 0) + if (error != null) 1 else 0
        if (error != null) {
            if (recentErrors.size >= 16) recentErrors.remove(recentErrors.keys.first())
            recentErrors[id] = count to now
        }
        val interval = previous?.let { " sinceErrorMs=${now-it.second}" }.orEmpty()
        append(AttemptTimelineEvent(now - start, if (error == null) AttemptEvent.LOAD_CANCELED else AttemptEvent.LOAD_ERROR,
            failure = evidence, livePoint = point,
            metrics = "taskErrors=$count$interval bytes=${bytes ?: "?"} elapsedMs=${durationMs ?: "?"}"))
        return evidence
    }

    @Synchronized
    fun playerFault(now: Long, code: Int, error: Throwable, point: TraceLivePoint? = null): PlaybackTraceFailure? {
        if (closedAt != null || now < start) return null
        val load = generateSequence(error, Throwable::cause).take(16).firstNotNullOfOrNull { loads[it] }
        if (engine == AttemptEngine.MEDIA3) dnsEvidence.failed(now, error, load?.resource ?: TraceResource.UNKNOWN)
        val evidence = PlaybackTraceFailure.classify(error, load)
        append(AttemptTimelineEvent(now - start, AttemptEvent.PLAYER_ERROR, code.toLong(), evidence, livePoint = point))
        return evidence
    }

    @Synchronized
    fun recovery(action: TraceRecoveryAction, waitMs: Long?) {
        if (closedAt == null) append(AttemptTimelineEvent(clock() - start, AttemptEvent.RECOVERY, waitMs, recovery = action))
    }

    @Synchronized
    fun appliedPlaylist(value: TraceHlsPlaylist) {
        if (closedAt == null) playlist = value
    }

    private var lastHlsMiss: String? = null
    private var lastRoute: String? = null
    private var interval: String? = null
    private var vodProbes = 0
    private var vodInit = 0

    @Synchronized fun intervalIssue(issue: IntervalIssue) {
        if (closedAt == null) interval = when (issue) {
            IntervalIssue.ETAG -> "ETag forte mudou"
            IntervalIssue.SIZE -> "tamanho mudou"
            IntervalIssue.RANGE -> "intervalo inconsistente"
        }
    }

    @Synchronized fun vodInspection(probe: Boolean) {
        if (closedAt == null) {
            if (probe) vodProbes++ else vodInit++
        }
    }

    enum class Resource(val label: String) {
        ENTRY("entrada"), LIST("lista provável"), SEGMENT("segmento provável"),
        KEY("chave provável"), UNKNOWN("recurso não identificado")
    }

    @Synchronized fun route(hls: Boolean, resource: Resource, status: Int, changed: Boolean, supplied: Boolean,
                            sent: Boolean, refSupplied: Boolean, refSent: Boolean, tls: Boolean, grant: Boolean, trusted: Boolean) {
        if (closedAt != null) return
        fun decision(present: Boolean, emitted: Boolean) = when {
            emitted -> "enviado"
            present -> "retido"
            else -> "ausente"
        }
        val reason = when {
            !changed -> "mesma origem"
            !tls -> "destino HTTP"
            !trusted -> "sem vínculo HTTPS"
            grant -> "salto HTTPS"
            else -> "mesmo site HTTPS"
        }
        lastRoute = (if (hls) "HLS" else "DASH") + " $status · ${resource.label} · $reason · Origin " +
            decision(supplied,sent) + " · Referer " + decision(refSupplied,refSent) +
            if (trusted && (supplied && !sent || refSupplied && !refSent)) " · campo inelegível" else ""
    }

    // Called for the actual 404 response, on the record bound when this call began.
    @Synchronized
    fun hlsMiss(changed: Boolean, hops: Int, supplied: Boolean, sent: Boolean) {
        if (closedAt != null) return
        val origin = if (changed) "outra origem" else "mesma origem"
        val status = when {
            sent -> "enviado"
            supplied -> "retido"
            else -> "ausente"
        }
        lastHlsMiss = "Último 404 HLS +${clock()-start} ms · $origin · saltos $hops · Referer $status"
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
                aggregate.headers(clock()-start,status)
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
        dnsEvidence.close()
        closedAt = now
        loads.clear()
    }

    @Synchronized
    fun expired(now: Long): Boolean = closedAt?.let { now - it >= PlaybackAttemptHistory.TTL_MS } == true

    @Synchronized
    fun snapshot(now: Long): AttemptTimeline = AttemptTimeline(
        id, engine, dns, (closedAt ?: now) - start, closedAt?.plus(PlaybackAttemptHistory.TTL_MS),
        events.sortedBy(AttemptTimelineEvent::atMs),
        sessionId, start, playlist, dnsEvidence.snapshot(),
        aggregate.snapshot((closedAt ?: now)-start, events.size, preparation), lastHlsMiss,
        listOfNotNull(lastRoute, interval?.let { "Range · $it" },
            if (vodProbes + vodInit > 0) "HLS gravado · sondas $vodProbes · inicializações SPS/PPS $vodInit" else null),
    )

    private fun append(event: AttemptTimelineEvent) {
        aggregate.add(event)
        if (events.size == PlaybackAttemptHistory.MAX_EVENTS) {
            val routine = events.indexOfFirst { !it.kind.keep && it.kind != AttemptEvent.RECOVERY &&
                it.kind != AttemptEvent.LOAD_ERROR && it.kind != AttemptEvent.PLAYER_ERROR }
            events.removeAt(if (routine >= 0) routine else events.indexOfFirst { !it.kind.keep && it !== firstFailure })
        }
        if (firstFailure == null && (event.kind == AttemptEvent.LOAD_ERROR || event.kind == AttemptEvent.PLAYER_ERROR)) {
            firstFailure = event
        }
        events.add(event)
    }

    private companion object {
        val REQUEST = Regex("bytes=([0-9]{1,19})-([0-9]{0,19})", RegexOption.IGNORE_CASE)
        val CONTENT = Regex("bytes +([0-9]{1,19})-([0-9]{1,19})/([0-9]{1,19}|[*])", RegexOption.IGNORE_CASE)
        val RESPONSE_EVENTS = setOf(AttemptEvent.FIRST_RESPONSE, AttemptEvent.HTTP_RESPONSE)
    }
}

/** The transport can survive a prepare() on the same player. Each Call captures one record. */
internal class PlaybackAttemptDiagnostics(private val profileId: Int) {
    private var session: String? = null
    val sessionId: String get() = session ?: UUID.randomUUID().toString().also { session = it }
    private var preparation = 0
    fun nextVisit() {
        session = null
        preparation = 0
    }
    private data class Active(val generation: Long, val record: PlaybackAttemptRecord)
    @Volatile private var active: Active? = null

    fun current(generation: Long) = active?.takeIf { it.generation == generation }?.record
    fun event(kind: AttemptEvent, value: Long? = null) { active?.record?.event(kind, value) }
    fun recovery(action: TraceRecoveryAction, waitMs: Long?) { active?.record?.recovery(action, waitMs) }

    fun open(generation: Long, engine: AttemptEngine, dns: AttemptDns) {
        close()
        active = Active(generation, recentPlaybackAttempts.open(profileId, engine, dns, sessionId, ++preparation).also { it.generation(generation) })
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
    exoHttpAttempt?.reads?.reset()
    usageVisit?.attempt(currentAddonName, mediaAttemptDns(currentStreamUrl) != AttemptDns.UNOBSERVED)
    markPlaybackAttempt(AttemptEvent.REOPEN)
    val generation = playbackHttpConsent.generation
    attemptDiagnostics.open(generation, AttemptEngine.MEDIA3, mediaAttemptDns(currentStreamUrl))
    currentLog()
    incidents.opening(true)
    usageVisit?.let { attemptDiagnostics.current(generation)?.bindVisit(it.id) }
    livePlaybackTrace.endAttempt(SystemClock.elapsedRealtime())
    _exoPlayer?.let { observeLiveAttempt(it, generation) }
}

internal fun PlayerRuntimeController.markPlaybackAttempt(kind: AttemptEvent) {
    sessionLog?.command(kind)
    incidents.signal(kind.name)
    attemptDiagnostics.event(kind)
    livePlaybackTrace.mark(SystemClock.elapsedRealtime(), kind)
}

internal fun PlayerRuntimeController.recordPlaybackRecoveryAction(action: TraceRecoveryAction, waitMs: Long? = null) {
    incidents.action(action, waitMs)
    attemptDiagnostics.recovery(action, waitMs)
    livePlaybackTrace.recovery(SystemClock.elapsedRealtime(), action.label, waitMs)
}
