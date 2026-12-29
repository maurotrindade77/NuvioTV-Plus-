package com.nuvio.tv.data.local

import java.time.LocalDate
import java.time.ZoneId
import java.time.Instant
import java.util.UUID

internal enum class UsageReason { NONE, LEGACY, PAUSED, INTERRUPTED, CLOCK, LOCAL, ENGINE, MISSING, STARTUP, SUBTITLE, BEFORE }
internal enum class UsageState { EMPTY, UNKNOWN, PARTIAL, MEASURED }
internal data class UsageGap(val start: Long, val end: Long, val reason: UsageReason) {
    fun intersects(from: Long, until: Long) = maxOf(from, start) < minOf(until, end)
}
internal data class UsageDay(
    val date: LocalDate, val bytes: Long, val failed: Long, val partial: Boolean,
    val pending: Long = 0, val abandoned: Long = 0, val reason: UsageReason = UsageReason.NONE,
    val state: UsageState = if (partial) UsageState.PARTIAL else UsageState.MEASURED,
)
internal data class UsageItem(
    val id: String, val started: Long, val title: String, val source: String, val live: Boolean,
    val bytes: Long, val played: Long, val attempts: Int, val partial: Boolean, val measured: Boolean,
    val observedMs: Long? = null, val reason: UsageReason = UsageReason.NONE, val episode: Boolean = false,
) {
    val state get() = when {
        !measured -> UsageState.UNKNOWN
        partial -> UsageState.PARTIAL
        else -> UsageState.MEASURED
    }
    val mbps get() = observedMs?.takeIf { it > 0 && state == UsageState.MEASURED && bytes >= 0 }
        ?.let { bytes.toDouble() * 8.0 / (it.toDouble() * 1000.0) }
}

internal data class UsageReport(
    val since: Long?, val days: List<UsageDay>, val items: List<UsageItem>, val gap: Boolean,
    val intervals: List<UsageGap> = emptyList(), val asOf: Long = Long.MAX_VALUE,
) {
    fun period(from: LocalDate, until: LocalDate): UsageDay {
        val zone = ZoneId.systemDefault()
        val a = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val b = minOf(asOf, until.atStartOfDay(zone).toInstant().toEpochMilli())
        val rows = days.filter { it.date >= from && it.date < until }
        val start = maxOf(a, since ?: b)
        val missing = intervals.filter { it.intersects(start,b) }
        val bytes = rows.sumOf { it.bytes }
        val reason = when {
            missing.any { it.reason == UsageReason.LEGACY } || gap -> UsageReason.LEGACY
            missing.isNotEmpty() -> missing.first().reason
            rows.any { it.partial } -> rows.first { it.partial }.reason.takeUnless { it == UsageReason.NONE } ?: UsageReason.MISSING
            since == null || since > a -> UsageReason.BEFORE
            else -> UsageReason.NONE
        }
        val state = when {
            rows.isEmpty() && (since == null || start >= b) -> UsageState.EMPTY
            reason == UsageReason.NONE -> UsageState.MEASURED
            bytes == 0L && (missing.any { it.start <= start && it.end >= b } ||
                rows.any { it.partial } || reason == UsageReason.LEGACY) -> UsageState.UNKNOWN
            else -> UsageState.PARTIAL
        }
        return UsageDay(from, bytes, rows.sumOf { it.failed }, reason != UsageReason.NONE,
            rows.sumOf { it.pending }, rows.sumOf { it.abandoned }, reason, state)
    }
}

internal data class UsageBatch(
    val scope: String, val item: UsageItem, val confirmed: Boolean,
    val days: Map<LocalDate, Long>, val sequence: Long, val hidden: Boolean,
    val issues: Map<LocalDate, UsageReason> = emptyMap(),
)

internal fun LiveScope.usageKey() = "$profile:$account:$binding"

private val unsafeLabel = Regex("""(?i)([/\\?@=]|://|bearer\s|token|password|authorization|cookie|api.key|[\p{Cc}]|\b\d{1,3}(\.\d{1,3}){3}\b|[0-9a-f]*:[0-9a-f]*:|\b\w+\.(com|net|org|io|tv|local)\b|[a-z0-9_-]{40})""")
internal fun usageLabel(raw: String?) = raw?.trim()?.takeUnless(unsafeLabel::containsMatchIn)?.take(160).orEmpty()

/** Cumulative snapshots and a single monotonic clock per visit, independent of parallel readers. */
internal class UsageVisit(
    val scope: String, title: String, private val start: Long,
    val id: String = UUID.randomUUID().toString(), elapsedStart: Long = 0,
    private val episode: Boolean = false, val valid: () -> Boolean = { true },
) {
    private val label = usageLabel(title)
    private var observedFrom = start
    private var observing: Long? = elapsedStart
    private var observed = 0L
    private var wasPlaying = false
    private val addons = linkedSetOf<String>()
    private val days = mutableMapOf<LocalDate, Long>()
    private val issues = mutableMapOf<LocalDate, UsageReason>()
    private var zone = ZoneId.systemDefault()
    private var day = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
    private var midnight = day.atStartOfDay(zone).toInstant().toEpochMilli()
    private var tomorrow = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    private var lastWall = start
    private var sequence = 0L
    private var attempts = 0
    private var live = false
    private var measured = false
    private var reason = UsageReason.NONE
    private var confirmed = false
    private var playingFrom: Long? = null
    private var watched = 0L
    private var hidden = false
    @Volatile private var stopped = false
    @Volatile private var paused = false
    val collecting get() = !paused && !stopped

    @Synchronized fun attempt(addon: String?, eligible: Boolean, limitation: UsageReason = UsageReason.LOCAL) {
        if (!collecting) return
        attempts++
        if (addons.size < 6) usageLabel(addon).takeIf { it.isNotEmpty() }?.let(addons::add)
        if (!eligible) gap(limitation)
    }

    @Synchronized fun gap(cause: UsageReason = UsageReason.MISSING) {
        if (!collecting) return
        if (reason == UsageReason.NONE) reason = cause
        if (cause != UsageReason.PAUSED) issues.putIfAbsent(day, cause)
    }
    @Synchronized fun hide() { hidden = true }
    @Synchronized fun playing(active: Boolean, isLive: Boolean, elapsed: Long): Boolean {
        if (stopped) return false
        wasPlaying = active
        live = live || isLive
        if (paused || active == (playingFrom != null)) return false
        if (active) {
            confirmed = true
            playingFrom = elapsed
        } else {
            watched += (elapsed - checkNotNull(playingFrom)).coerceAtLeast(0)
            playingFrom = null
        }
        return true
    }

    @Synchronized fun receivedBytes() = days.values.sum()

    @Synchronized fun observedEmpty() { if (collecting) measured = true }

    @Synchronized fun receive(n: Int, now: Long) {
        if (!collecting || n <= 0) return
        if (now < midnight || now >= tomorrow || now < lastWall - 2000) changeDay(now)
        lastWall = now
        measured = true
        days[day] = (days[day] ?: 0L) + n
    }

    @Synchronized fun changeDay(now: Long, next: ZoneId = ZoneId.systemDefault()) {
        val changed = next != zone || now < lastWall - 2000
        if (changed) gap(UsageReason.CLOCK)
        zone = next
        day = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        midnight = day.atStartOfDay(zone).toInstant().toEpochMilli()
        tomorrow = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        lastWall = now
        if (changed) gap(UsageReason.CLOCK)
    }

    private fun observedAt(elapsed: Long) = observed + (observing?.let { (elapsed - it).coerceAtLeast(0) } ?: 0)

    @Synchronized fun pause(value: Boolean, elapsed: Long, wall: Long = System.currentTimeMillis()) {
        if (stopped || value == paused) return
        val resume = wasPlaying
        if (value) {
            playing(false,live,elapsed)
            observed = observedAt(elapsed)
            observing = null
        } else {
            observing = elapsed
            if (days.isEmpty() && !confirmed && observed == 0L) {
                observedFrom = wall
                if (resume && attempts == 0) attempts = 1
            }
            changeDay(wall)
        }
        paused = value
        wasPlaying = resume
        if (!value && resume) playing(true,live,elapsed)
        if (reason == UsageReason.NONE) reason = UsageReason.PAUSED
    }

    @Synchronized fun snapshot(elapsed: Long, finish: Boolean = false): UsageBatch {
        if (!stopped && ZoneId.systemDefault() != zone) changeDay(System.currentTimeMillis())
        if (finish && !stopped) {
            playing(false, live, elapsed)
            observed = observedAt(elapsed)
            observing = null
            stopped = true
        }
        val duration = watched + (playingFrom?.let { (elapsed - it).coerceAtLeast(0) } ?: 0)
        val item = UsageItem(id, observedFrom, label, addons.joinToString(" · "), live, days.values.sum(),
            duration, attempts, reason != UsageReason.NONE, measured, observedAt(elapsed), reason, episode)
        return UsageBatch(scope, item, confirmed, days.ifEmpty { mapOf(day to 0L) }.toMap(), ++sequence, hidden, issues.toMap())
    }
}

internal data class UidSample(val boot: Int, val elapsed: Long, val rx: Long, val tx: Long) {
    fun since(old: UidSample?): Pair<Long, Long>? {
        if (old == null || boot < 0 || boot != old.boot || elapsed <= old.elapsed ||
            old.rx < 0 || old.tx < 0 || rx < old.rx || tx < old.tx) return null
        return rx - old.rx to tx - old.tx
    }
}
