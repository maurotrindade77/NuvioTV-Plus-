package com.nuvio.tv.data.local

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Device-local only. Labels are resolved through the usage visit at display time.
// Never persist HTTP objects, user identifiers, request text or exception messages.
@Serializable
internal data class LogSample(
    val at: Long, val attempt: Long, val state: String, val position: Long, val ahead: Long?,
    val video: Int?, val audio: Int?, val bytes: Long, val sequence: Long? = null,
    val loading: Boolean? = null,
)

@Serializable
internal data class LogFact(val at: Long, val attempt: Long, val detail: String)

@Serializable
internal data class LogAttempt(
    val id: Long, val engine: String, val start: Long, val elapsed: Long,
    val dns: String, val observed: String?, val lookupMs: Long?, val issue: String?,
    val network: String, val firstFrame: Long?, val responses: Int, val misses: Int,
    val redirects: Int, val statuses: List<Int>, val failures: Int, val cancelled: Int,
    val playerErrors: Int, val seeks: Int, val waits: Long, val actions: Int,
    val lastHlsMiss: String? = null,
    val mediaDetails: List<String> = emptyList(),
)

@Serializable
internal data class PlaybackLog(
    val id: String, val visit: String, val version: String, val device: String, val started: Long,
    val duration: Long, val kind: String, val protocol: String, val end: String?,
    val attempts: List<LogAttempt>, val preparations: Int,
    val facts: List<LogFact>, val samples: List<LogSample>, val omitted: Int,
    val buffers: Int, val waited: Long, val marks: Int, val recovered: Int,
    val format: String, val decoder: String, val audio: String, val subtitle: String,
    val dropped: Int?, val underruns: Int?, val loads: String, val resources: String,
    val contextPending: Boolean, val sequence: Long,
    val oldResponses: Int = 0, val oldMisses: Int = 0, val oldErrors: Int = 0,
    val oldRedirects: Int = 0, val oldFailures: Int = 0,
    val reopens: Int = 0, val sourceChanges: Int = 0,
) {
    val misses get() = oldMisses + attempts.sumOf { it.misses }
    val responses get() = oldResponses + attempts.sumOf { it.responses }
    val errors get() = oldErrors + attempts.sumOf { it.playerErrors }
    val failures get() = oldFailures + attempts.sumOf { it.failures }
    val redirects get() = oldRedirects + attempts.sumOf { it.redirects }
}

internal object PlaybackLogHistory {
    const val TTL = 7 * 86_400_000L
    const val MAX_BYTES = 256 * 1024
    private val codec = Json { ignoreUnknownKeys = true }

    fun read(raw: String?, now: Long): List<PlaybackLog> {
        if (raw == null || raw.length > MAX_BYTES) return emptyList()
        return runCatching { codec.decodeFromString<List<PlaybackLog>>(raw) }.getOrDefault(emptyList())
            .filter { now - it.started in 0 until TTL }.take(5)
    }

    fun updated(raw: String?, record: PlaybackLog, now: Long): String? {
        val previous = read(raw, now)
        if (now - record.started !in 0 until TTL ||
            previous.any { it.id == record.id && (it.sequence >= record.sequence || it.end != null) }) return null
        val records = (previous.filterNot { it.id == record.id } + record)
            .sortedByDescending { it.started }.take(5).toMutableList()
        if (record !in records) return null
        while (records.isNotEmpty()) {
            val encoded = codec.encodeToString(records)
            if (encoded.toByteArray().size <= MAX_BYTES) return encoded
            if (records.removeAt(records.lastIndex).id == record.id) return null
        }
        return null
    }
}

/** Separate rings for one-second context and exceptional events. A burst of HTTP
 * callbacks cannot overwrite the pre-incident sample window. */
internal class PlaybackContext {
    private val before = ArrayDeque<LogSample>()
    private val saved = ArrayDeque<LogSample>()
    private val events = ArrayDeque<LogFact>()
    private val highlights = ArrayDeque<Long>()
    private var longest: LogFact? = null
    private var latestFlow: LogFact? = null
    private var worstMs = -1L
    private fun LogFact.anchor() = this === longest || detail.startsWith("START ") ||
        detail.startsWith("SCENE ") || detail.startsWith("SOURCE ms ") || detail.startsWith("PICKER ")
    private fun LogFact.critical() = anchor() || detail == "USER MARK" || detail.startsWith("LOAD cause=") ||
        detail.startsWith("PLAYER ") || detail.startsWith("AUTO ") || detail.startsWith("HTTP 404 ") ||
        detail.startsWith("MEDIA HLS LOOKUP")
    var until = -1L
        private set
    var omitted = 0
        private set
    fun events() = events.toList()
    fun samples() = saved.toList()

    fun event(row: LogFact, incident: Boolean = false) {
        if (" waitMs=" in row.detail && !row.detail.startsWith("AUTO ")) {
            val ms = row.detail.substringAfter(" waitMs=").substringBefore(' ').toLongOrNull()
            if (ms != null && ms > worstMs) { longest = row; worstMs = ms }
        }
        // Protect only the latest VOD observation. It can replace a routine
        // row, never a user mark, startup anchor, longest wait or recovery.
        val flow = row.detail.startsWith("FLOW ")
        if (events.size == 96) {
            val expendable = events.indexOfFirst { !it.critical() && (flow || it !== latestFlow) }
            if (flow && expendable < 0) {
                omitted++
                return
            }
            val i = expendable.takeIf { it >= 0 }
                ?: events.indexOfFirst { it === latestFlow && !it.critical() }.takeIf { it >= 0 }
                ?: events.indexOfFirst { it.detail != "USER MARK" && !it.anchor() }.takeIf { it >= 0 }
                ?: events.indexOfFirst { it !== longest && it.detail != "USER MARK" }
            if (events.removeAt(i.coerceAtLeast(0)) === latestFlow) latestFlow = null
            omitted++
        }
        if (flow) latestFlow = row
        events.addLast(row)
        if (row.critical()) {
            if (highlights.size == 8) highlights.removeFirst()
            highlights.addLast(row.at)
        }
        if (incident) {
            before.filter { row.at - it.at in 0..30_000L }.forEach(::keep)
            until = maxOf(until, row.at + 30_000L)
        }
    }

    private fun keep(sample: LogSample) {
        if (sample.at <= (saved.lastOrNull()?.at ?: -1L)) return
        if (saved.size == 128) {
            // Protect the closest samples on both sides of recent failures and recoveries.
            val index = saved.indexOfFirst { sample ->
                latestFlow?.let { sample.at - it.at in -2_000L..2_000L } != true &&
                    highlights.none { at -> sample.at - at in -2_000L..2_000L }
            }
            saved.removeAt(index.coerceAtLeast(0))
            omitted++
        }
        saved.addLast(sample)
    }

    fun sample(row: LogSample, duringWait: Boolean = false) {
        while (before.isNotEmpty() && (before.size >= 34 || row.at - before.first().at > 30_000)) before.removeFirst()
        before.addLast(row)
        if (row.at <= until || duringWait) keep(row)
    }
}
