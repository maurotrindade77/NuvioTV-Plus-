package com.nuvio.tv.ui.screens.player

import androidx.media3.common.MimeTypes

/** Bounded prefix inspection shared by the format probe and HLS manifest loading. */
internal class ManifestPrefix {
    val bytes = ByteArray(512)
    var size = 0
        private set

    fun readFrom(read: (ByteArray, Int, Int) -> Int): Boolean {
        if (size == bytes.size) return false
        val count = read(bytes, size, bytes.size - size)
        if (count <= 0) return false
        size += count
        return true
    }

    /** Offset of the HLS header, or a negative result if it is incomplete or invalid. */
    fun hlsHeaderOffset(): Int {
        val start = contentOffset()
        if (start < 0) return start
        if (start == size) return NEED_MORE
        for ((index, char) in HLS_HEADER.withIndex()) {
            val offset = start + index
            if (offset >= size) return NEED_MORE
            if (bytes[offset].toInt() != char.code) return NOT_HLS
        }
        var offset = start + HLS_HEADER.length
        while (offset < size && (bytes[offset] == ' '.code.toByte() || bytes[offset] == '\t'.code.toByte())) offset++
        if (offset == size) return NEED_MORE
        return if (bytes[offset] == '\r'.code.toByte() || bytes[offset] == '\n'.code.toByte()) start else NOT_HLS
    }

    fun probeMimeType(read: (ByteArray, Int, Int) -> Int): String? {
        while (readFrom(read)) {
            val offset = hlsHeaderOffset()
            if (offset >= 0) return MimeTypes.APPLICATION_M3U8
            if (offset == NEED_MORE) continue
            val start = contentOffset()
            if (start < 0 || bytes[start] != '<'.code.toByte()) return null
            val xml = bytes.decodeToString(start, size)
            val root = xmlRoot(xml) ?: continue
            if (MPD_START.containsMatchIn(root)) return MimeTypes.APPLICATION_MPD
            if ("<mpd".startsWith(root, ignoreCase = true) || "<!--".startsWith(root)) continue
            return null
        }
        return null
    }

    private fun xmlRoot(prefix: String): String? {
        val declaration = "<?xml"
        if (declaration.startsWith(prefix, ignoreCase = true)) return null
        var root = prefix
        if (root.startsWith(declaration, ignoreCase = true)) {
            val end = root.indexOf("?>")
            if (end < 0) return null
            root = root.substring(end + 2).trimStart()
        }
        while (root.startsWith("<!--")) {
            val end = root.indexOf("-->", startIndex = 4)
            if (end < 0) return null
            root = root.substring(end + 3).trimStart()
        }
        return root
    }

    private fun contentOffset(): Int {
        var offset = skipWhitespace(0)
        if (offset < size && bytes[offset] == UTF8_BOM[0]) {
            for (byte in UTF8_BOM) {
                if (offset == size) return NEED_MORE
                if (bytes[offset++] != byte) return NOT_HLS
            }
            offset = skipWhitespace(offset)
        }
        return offset
    }

    private fun skipWhitespace(from: Int): Int {
        var offset = from
        while (offset < size && bytes[offset].toInt() in WHITESPACE) offset++
        return offset
    }

    companion object {
        const val NEED_MORE = -2
        private const val NOT_HLS = -1
        private const val HLS_HEADER = "#EXTM3U"
        private val UTF8_BOM = byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte())
        private val WHITESPACE = setOf(' '.code, '\t'.code, '\r'.code, '\n'.code)
        private val MPD_START = Regex("^<mpd(?=[\\s>/])", RegexOption.IGNORE_CASE)
    }
}
