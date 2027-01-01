package com.nuvio.tv.core.offline

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response

internal fun invalidMedia(): Nothing = throw SaveFailure(SaveIssue.FORMAT)
internal fun protectedMedia(): Nothing = throw SaveFailure(SaveIssue.PROTECTED)
internal fun liveMedia(): Nothing = throw SaveFailure(SaveIssue.LIVE)
internal fun seconds(us: Long): String = BigDecimal.valueOf(us, 6).stripTrailingZeros().toPlainString()

// All URIs written to disk are generated relative filenames. Never persist source
// manifests, URLs, encryption keys, query strings, cookies or response headers.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class OfflinePackage(
    private val folder: File,
    private val execute: (Request) -> Response,
    private val checkOwner: () -> Unit,
    private val room: (Long) -> Unit,
    private val progress: (Long, Long) -> Unit
) {
    private val buffer = ByteArray(128 * 1024)
    private var written = 0L
    private var lastUpdate = 0L
    private var count = 0

    fun save(response: Response, kind: String): File {
        val url = response.request.url
        val bytes = manifest(response)
        val text = if (kind == "HLS") {
            when (val parsed = HlsPlaylistParser().parse(Uri.parse(url.toString()), bytes.inputStream())) {
                is HlsMediaPlaylist -> hlsTrack(url, parsed)
                is HlsMultivariantPlaylist -> hlsMaster(parsed)
                else -> invalidMedia()
            }
        } else dashVod(url, bytes)
        return writeIndex(if (kind == "HLS") "video.m3u8" else "video.mpd", text)
    }

    private fun manifest(response: Response): ByteArray {
        val limit = 2L * 1024 * 1024
        if (response.code != 200 || response.header("Content-Range") != null ||
            response.header("Content-Encoding", "identity")?.equals("identity", true) != true ||
            response.body.contentLength() > limit) invalidMedia()
        val bytes = response.peekBody(limit + 1).bytes()
        if (bytes.isEmpty() || bytes.size > limit) invalidMedia()
        return bytes
    }

    private fun writeIndex(name: String, text: String): File {
        checkOwner()
        val data = text.toByteArray()
        room(data.size.toLong())
        return File(folder, name).also { it.writeBytes(data) }
    }

    private fun mediaUrl(value: String): HttpUrl {
        val url = value.toHttpUrlOrNull() ?: invalidMedia()
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) invalidMedia()
        return url
    }

    fun part(uri: String, start: Long, length: Long, extension: String): String {
        checkOwner()
        // Bound manifest expansion, including repeated byte ranges in one object.
        if (++count > 50_000 || start < 0 || length < -1 || length == 0L ||
            (length > 0 && start > Long.MAX_VALUE - length)) invalidMedia()
        val request = mediaRequest(mediaUrl(uri))
        val range = start != 0L || length != -1L
        if (range) request.header("Range", "bytes=$start-" + if (length > 0) start + length - 1 else "")
        val name = "part-$count.$extension"
        execute(request.build()).use { reply ->
            if (reply.headers.values("Content-Encoding").any { !it.equals("identity", true) } ||
                reply.code != (if (range) 206 else 200)) throw SaveFailure(SaveIssue.HTTP)
            val body = reply.body
            val expected = if (range) {
                val header = reply.headers.values("Content-Range").singleOrNull() ?: invalidMedia()
                val parts = RANGE.matchEntire(header)?.groupValues ?: invalidMedia()
                val end = parts[2].toLongOrNull() ?: invalidMedia()
                val size = parts[3].toLongOrNull() ?: invalidMedia()
                if (parts[1].toLongOrNull() != start || end < start || end >= size ||
                    end != (if (length > 0) start + length - 1 else size - 1)) invalidMedia()
                end - start + 1
            } else {
                if (reply.header("Content-Range") != null) invalidMedia()
                body.contentLength()
            }
            if (expected >= 0) room(expected)
            if (body.contentType()?.type == "image" || !mediaPartPrefix(reply.peekBody(512).bytes())) invalidMedia()
            val input = body.byteStream()
            var size = 0L
            FileOutputStream(File(folder, name)).use { out ->
                while (true) {
                    checkOwner()
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (expected >= 0 && n > expected - size) invalidMedia()
                    if (expected < 0) room(n.toLong())
                    out.write(buffer, 0, n)
                    size += n
                    written += n
                    val now = System.nanoTime()
                    if (lastUpdate == 0L || now - lastUpdate >= 300_000_000L) {
                        progress(written, -1)
                        lastUpdate = now
                    }
                }
            }
            if (size == 0L || (expected >= 0 && size != expected)) throw SaveFailure(SaveIssue.LENGTH)
        }
        return name
    }

    private fun hlsMaster(master: HlsMultivariantPlaylist): String {
        if (master.sessionKeyDrmInitData.isNotEmpty()) protectedMedia()
        val best = master.variants.filter { it.format.roleFlags and C.ROLE_FLAG_TRICK_PLAY == 0 }
            .maxByOrNull { it.format.bitrate } ?: invalidMedia()
        fun track(url: Uri, name: String) {
            execute(mediaRequest(mediaUrl(url.toString())).build()).use { reply ->
                val base = reply.request.url
                val parsed = HlsPlaylistParser(master, null).parse(Uri.parse(base.toString()),
                    manifest(reply).inputStream()) as? HlsMediaPlaylist ?: invalidMedia()
                writeIndex("$name.m3u8", hlsTrack(base, parsed))
            }
        }
        track(best.url, "main")
        val groups = StringBuilder()
        return buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:7")
            fun renditions(type: String, id: String?, list: List<HlsMultivariantPlaylist.Rendition>) {
                if (id == null) return
                val selected = list.filter { it.groupId == id && it.url != null }
                if (selected.isEmpty()) return
                if (selected.size > 32) invalidMedia()
                val key = type.lowercase()
                groups.append(",$type=\"$key\"")
                val default = selected.indexOfFirst { it.format.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0 }
                for ((i, row) in selected.withIndex()) {
                    val lang = row.format.language?.takeIf { it.matches(LANGUAGE) } ?: "und"
                    val name = "$key-$i"
                    track(checkNotNull(row.url), name)
                    val first = if (i == default || (type == "AUDIO" && default == -1 && i == 0)) "YES" else "NO"
                    appendLine("""#EXT-X-MEDIA:TYPE=$type,GROUP-ID="$key",NAME="$lang-$i",LANGUAGE="$lang",DEFAULT=$first,AUTOSELECT=YES,URI="$name.m3u8"""")
                }
            }
            renditions("AUDIO", best.audioGroupId, master.audios)
            renditions("SUBTITLES", best.subtitleGroupId, master.subtitles)
            appendLine("#EXT-X-STREAM-INF:BANDWIDTH=${best.format.bitrate.coerceAtLeast(1)}$groups")
            appendLine("main.m3u8")
        }
    }

    private fun hlsTrack(base: HttpUrl, playlist: HlsMediaPlaylist): String {
        if (!playlist.hasEndTag) liveMedia()
        if (playlist.protectionSchemes != null) protectedMedia()
        if (playlist.segments.isEmpty() || playlist.segments.size > 50_000) invalidMedia()
        if (playlist.segments.any { it.drmInitData != null || it.fullSegmentEncryptionKeyUri != null })
            protectedMedia()
        val init = mutableMapOf<Triple<String, Long, Long>, String>()
        fun copy(item: HlsMediaPlaylist.SegmentBase, map: Boolean): String {
            if (item.drmInitData != null || item.fullSegmentEncryptionKeyUri != null) protectedMedia()
            if (item.hasGapTag) invalidMedia()
            val url = base.resolve(item.url) ?: invalidMedia()
            val suffix = url.pathSegments.last().substringAfterLast('.').lowercase()
                .takeIf { it in MEDIA_SUFFIXES } ?: if (map) "mp4" else "bin"
            return part(url.toString(), item.byteRangeOffset, item.byteRangeLength, suffix)
        }
        return buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:7")
            appendLine("#EXT-X-PLAYLIST-TYPE:VOD")
            appendLine("#EXT-X-TARGETDURATION:${(playlist.targetDurationUs / 1_000_000).coerceAtLeast(1)}")
            var previous = 0
            var lastMap: String? = null
            for (segment in playlist.segments) {
                if (segment.relativeDiscontinuitySequence != previous) appendLine("#EXT-X-DISCONTINUITY")
                previous = segment.relativeDiscontinuitySequence
                segment.initializationSegment?.let { map ->
                    val local = init.getOrPut(Triple(map.url, map.byteRangeOffset, map.byteRangeLength)) { copy(map, true) }
                    if (local != lastMap) appendLine("#EXT-X-MAP:URI=\"$local\"")
                    lastMap = local
                }
                if (segment.durationUs <= 0) invalidMedia()
                appendLine("#EXTINF:${seconds(segment.durationUs)},")
                appendLine(copy(segment, false))
            }
            appendLine("#EXT-X-ENDLIST")
        }
    }

    companion object {
        val LANGUAGE = Regex("[a-zA-Z0-9-]{1,35}")
        private val RANGE = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)
        private val MEDIA_SUFFIXES = setOf("mp4","ts","m4s","m4a","m4v","aac","ac3","ec3","mp3","vtt","webvtt")
    }
}

// CDN errors can be status 200 with a video MIME type. Recognize the bytes,
// independent of filename and MIME. The offline player still parses each track.
private val isoBoxes = setOf("ftyp","styp","sidx","moof","moov","mdat","emsg","prft","free","skip","uuid")
internal fun mediaPartPrefix(bytes: ByteArray): Boolean {
    if (bytes.size < 4) return false
    fun byte(i: Int) = bytes[i].toInt() and 255
    if (bytes.size >= 8 && String(bytes,4,4,Charsets.US_ASCII) in isoBoxes) return true
    // WebM initialization and clusters, ID3, AAC/MP3, AC-3 and AC-4.
    if ((byte(0) == 0x1a && byte(1) == 0x45 && byte(2) == 0xdf && byte(3) == 0xa3) ||
        (byte(0) == 0x1f && byte(1) == 0x43 && byte(2) == 0xb6 && byte(3) == 0x75) ||
        (byte(0) == 0x49 && byte(1) == 0x44 && byte(2) == 0x33) ||
        (byte(0) == 0xff && (byte(1) and 0xe0) == 0xe0) ||
        (byte(0) == 0x0b && byte(1) == 0x77) ||
        (byte(0) == 0xac && byte(1) in 0x40..0x41)) return true
    // TS and M2TS may have a short prefix before the first sync byte.
    for (offset in 0 until minOf(bytes.size, 188)) {
        if (byte(offset) != 0x47) continue
        for (stride in intArrayOf(188,192,204)) {
            if (offset + stride < bytes.size && byte(offset + stride) == 0x47 &&
                (offset + stride * 2 >= bytes.size || byte(offset + stride * 2) == 0x47)) return true
        }
    }
    return bytes.toString(Charsets.UTF_8).trimStart('\uFEFF',' ','\t','\r','\n').startsWith("WEBVTT")
}
