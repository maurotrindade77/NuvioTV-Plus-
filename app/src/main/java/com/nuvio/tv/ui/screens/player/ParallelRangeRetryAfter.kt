package com.nuvio.tv.ui.screens.player

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object ParallelRangeRetryAfter {
    fun parseHeaderMs(
        header: String?,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Long? {
        if (header.isNullOrEmpty()) return null
        header.toLongOrNull()?.let { seconds ->
            return seconds.coerceIn(0L, Long.MAX_VALUE / 1000L) * 1000L
        }
        return try {
            val target = ZonedDateTime.parse(
                header,
                DateTimeFormatter.RFC_1123_DATE_TIME.withLocale(Locale.US)
            )
            (target.toInstant().toEpochMilli() - nowEpochMs).coerceAtLeast(0L)
        } catch (_: Exception) {
            null
        }
    }
}
