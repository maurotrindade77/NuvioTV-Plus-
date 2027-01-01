package com.nuvio.tv.core.offline

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.dash.manifest.RangedUri
import okhttp3.HttpUrl

// Rebuild a static MPD with the same media timestamps and locally numbered assets.
// A server-provided BaseURL, Location or xlink must never reach the offline player.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun OfflinePackage.dashVod(base: HttpUrl, bytes: ByteArray): String {
    val text = bytes.toString(Charsets.UTF_8)
    if ('\u0000' in text || text.contains("<!DOCTYPE", true) || text.contains("<!ENTITY", true)) invalidMedia()
    if (text.contains("ContentProtection", true)) protectedMedia()
    // The MPD parser expands timeline repetitions into memory, so check before parsing.
    var entries = 0L
    for (m in Regex("""\br\s*=\s*["']([^"']+)["']""").findAll(text)) {
        val repeats = m.groupValues[1].toLongOrNull() ?: invalidMedia()
        if (repeats !in 0..50_000 || (entries + repeats) > 50_000) invalidMedia()
        entries += repeats
    }
    val mpd = DashManifestParser().parse(Uri.parse(base.toString()), bytes.inputStream())
    if (mpd.dynamic) liveMedia()
    if (mpd.durationMs <= 0 || mpd.periodCount !in 1..1024) invalidMedia()
    val duration = seconds(mpd.durationMs * 1000)
    return buildString {
        appendLine("""<MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" mediaPresentationDuration="PT${duration}S" minBufferTime="PT1S">""")
        for (p in 0 until mpd.periodCount) {
            val period = mpd.getPeriod(p)
            val span = mpd.getPeriodDurationUs(p)
            if (span <= 0) invalidMedia()
            appendLine("""<Period start="PT${seconds(period.startMs * 1000)}S" duration="PT${seconds(span)}S">""")
            var hasMedia = false
            for ((id, set) in period.adaptationSets.withIndex()) {
                val type = when (set.type) {
                    C.TRACK_TYPE_VIDEO -> "video"
                    C.TRACK_TYPE_AUDIO -> "audio"
                    C.TRACK_TYPE_TEXT -> "text"
                    else -> continue
                }
                val rep = set.representations.filter { it.format.roleFlags and C.ROLE_FLAG_TRICK_PLAY == 0 }
                    .maxByOrNull { it.format.bitrate } ?: continue
                val format = rep.format
                if (format.drmInitData != null) protectedMedia()
                val index = rep.index ?: invalidMedia()
                val count = index.getSegmentCount(span)
                if (count !in 1L..50_000L) invalidMedia()
                val root = rep.baseUrls.firstOrNull()?.url ?: invalidMedia()
                fun copy(uri: RangedUri) = part(uri.resolveUriString(root), uri.start, uri.length, "m4s")
                val lang = format.language?.takeIf { it.matches(OfflinePackage.LANGUAGE) } ?: "und"
                val mime = format.containerMimeType?.takeIf { it.matches(SAFE_MIME) } ?: invalidMedia()
                val codecs = format.codecs?.takeIf { it.matches(SAFE_CODECS) }
                appendLine("""<AdaptationSet contentType="$type" mimeType="$mime" lang="$lang">""")
                append("<Representation id=\"$id\" bandwidth=\"${format.bitrate.coerceAtLeast(1)}\"")
                if (codecs != null) append(" codecs=\"$codecs\"")
                if (format.width > 0 && format.height > 0)
                    append(" width=\"${format.width}\" height=\"${format.height}\"")
                if (format.sampleRate > 0) append(" audioSamplingRate=\"${format.sampleRate}\"")
                appendLine(">")
                val offset = rep.presentationTimeOffsetUs
                appendLine("""<SegmentList timescale="1000000" presentationTimeOffset="$offset">""")
                rep.initializationUri?.let { appendLine("""<Initialization sourceURL="${copy(it)}"/>""") }
                val first = index.firstSegmentNum
                appendLine("<SegmentTimeline>")
                for (n in 0 until count) {
                    val at = index.getTimeUs(first + n) + offset
                    val d = index.getDurationUs(first + n, span)
                    if (d <= 0) invalidMedia()
                    appendLine("""<S t="$at" d="$d"/>""")
                }
                appendLine("</SegmentTimeline>")
                for (n in 0 until count) {
                    val file = copy(index.getSegmentUrl(first + n))
                    appendLine("""<SegmentURL media="$file"/>""")
                }
                appendLine("</SegmentList></Representation></AdaptationSet>")
                if (type != "text") hasMedia = true
            }
            if (!hasMedia) invalidMedia()
            appendLine("</Period>")
        }
        appendLine("</MPD>")
    }
}

private val SAFE_MIME = Regex("[A-Za-z0-9.+-]+/[A-Za-z0-9.+-]+")
private val SAFE_CODECS = Regex("[A-Za-z0-9., +_-]{1,150}")
