package com.nuvio.tv.data.local

import java.time.LocalDate
import java.time.ZoneId
import java.time.Instant
import java.util.UUID

internal data class UsageDay(val date: LocalDate, val bytes: Long, val failed: Long, val partial: Boolean)
internal data class UsageItem(
    val id: String, val started: Long, val title: String, val source: String, val live: Boolean,
    val bytes: Long, val played: Long, val attempts: Int, val partial: Boolean, val measured: Boolean,
)
internal data class UsageReport(
    val since: Long?, val days: List<UsageDay>, val items: List<UsageItem>, val gap: Boolean,
) {
    fun period(from: LocalDate, until: LocalDate): UsageDay {
        val rows = days.filter { it.date >= from && it.date < until }
        return UsageDay(from, rows.sumOf { it.bytes }, rows.sumOf { it.failed },
            gap || rows.any { it.partial } || since == null ||
                since > from.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
    }
}

internal data class UsageBatch(
    val scope: String, val item: UsageItem, val confirmed: Boolean,
    val days: Map<LocalDate, Long>, val sequence: Long, val hidden: Boolean,
)

internal fun LiveScope.usageKey() = "$profile:$account:$binding"

internal fun usageLabel(raw: String?) = raw?.trim()?.take(160)?.takeUnless {
    it.contains(Regex("""(?i)([/\\?@=&]|://|bearer\s|token|password|\b\d{1,3}(\.\d{1,3}){3}\b|[a-z0-9_-]{40})"""))
}.orEmpty()

/** One owner per deliberate visit. Snapshots are cumulative, so retries need no packet queue. */
internal class UsageVisit(
    val scope: String, title: String, private val start: Long,
    val id: String = UUID.randomUUID().toString(),
) {
    private val label = usageLabel(title)
    private var observedFrom = start
    private var wasPlaying = false
    private val addons = linkedSetOf<String>()
    private val days = mutableMapOf<LocalDate, Long>()
    private var zone = ZoneId.systemDefault()
    private var day = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
    private var midnight = day.atStartOfDay(zone).toInstant().toEpochMilli()
    private var tomorrow = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    private var sequence = 0L
    private var attempts = 0
    private var live = false
    private var measured = false
    private var partial = false
    private var confirmed = false
    private var playingFrom: Long? = null
    private var watched = 0L
    private var hidden = false
    private var stopped = false
    private var paused = false

    @Synchronized fun attempt(addon: String?, eligible: Boolean) {
        if (stopped || paused) return
        attempts++
        if (addons.size < 6) usageLabel(addon).takeIf { it.isNotEmpty() }?.let(addons::add)
        if (eligible) measured = true else partial = true
    }

    @Synchronized fun gap() { partial = true }
    @Synchronized fun hide() { hidden = true }
    @Synchronized fun playing(active: Boolean, isLive: Boolean, elapsed: Long): Boolean {
        if (stopped) return false
        wasPlaying = active
        if (paused) return false
        live = live || isLive
        if (active == (playingFrom != null)) return false
        if (active) {
            confirmed = true
            playingFrom = elapsed
        } else {
            watched += (elapsed - checkNotNull(playingFrom)).coerceAtLeast(0)
            playingFrom = null
        }
        return true
    }

    @Synchronized fun receive(n: Int, now: Long) {
        if (paused || stopped || n <= 0) return
        if (now < midnight || now >= tomorrow) changeDay(now)
        measured = true
        days[day] = (days[day] ?: 0L) + n
    }

    private fun changeDay(now: Long) {
        val next = ZoneId.systemDefault()
        if (next != zone || now < midnight) partial = true
        zone = next
        day = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        midnight = day.atStartOfDay(zone).toInstant().toEpochMilli()
        tomorrow = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    @Synchronized fun pause(value: Boolean, elapsed: Long) {
        if (stopped || value == paused) return
        val resume = wasPlaying
        if (value) playing(false, live, elapsed)
        paused = value
        wasPlaying = resume
        if (!value) {
            if (days.isEmpty() && !confirmed) {
                observedFrom = System.currentTimeMillis()
                changeDay(observedFrom)
            }
            if (resume) playing(true, live, elapsed)
        }
        partial = true
    }

    @Synchronized fun snapshot(elapsed: Long, finish: Boolean = false): UsageBatch {
        if (finish) {
            playing(false, live, elapsed)
            stopped = true
        }
        if (ZoneId.systemDefault() != zone) changeDay(System.currentTimeMillis())
        val duration = watched + (playingFrom?.let { (elapsed - it).coerceAtLeast(0) } ?: 0)
        val item = UsageItem(id, observedFrom, label, addons.joinToString(" · "), live, days.values.sum(),
            duration, attempts, partial, measured)
        return UsageBatch(scope, item, confirmed, days.ifEmpty { mapOf(day to 0L) }.toMap(), ++sequence, hidden)
    }
}

internal data class UidSample(val boot: Int, val elapsed: Long, val rx: Long, val tx: Long) {
    fun since(old: UidSample?): Pair<Long, Long>? {
        if (old == null || boot < 0 || boot != old.boot || elapsed <= old.elapsed ||
            old.rx < 0 || old.tx < 0 || rx < old.rx || tx < old.tx) return null
        return rx - old.rx to tx - old.tx
    }
}
