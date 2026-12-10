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
            if (offset >= 0) {
                // EXT-M3U is also used by IPTV lists. Only a real HLS tag identifies
                // an opaque response; the normalization path for declared HLS is unchanged.
                if (HLS_TAG.containsMatchIn(bytes.decodeToString(offset, size))) return MimeTypes.APPLICATION_M3U8
                continue
            }
            if (offset == NEED_MORE) continue
            val start = contentOffset()
            if (start < 0 || bytes[start] != '<'.code.toByte()) return null
            val xml = bytes.decodeToString(start, size)
            val root = xmlRoot(xml) ?: continue
            if (MPD_START.containsMatchIn(root)) return MimeTypes.APPLICATION_MPD
            if (DASH_PREFIXES.any { it.startsWith(root) }) continue
            return null
        }
        return null
    }

    private fun xmlRoot(prefix: String): String? {
        var offset = 0
        var hasDoctype = false
        while (offset < prefix.length) {
            offset = skipXmlWhitespace(prefix, offset)
            offset = when {
                prefix.startsWith("<?", offset) -> {
                    val end = prefix.indexOf("?>", offset + 2)
                    if (end < 0) return null
                    end + 2
                }
                prefix.startsWith("<!--", offset) -> {
                    val end = prefix.indexOf("-->", offset + 4)
                    if (end < 0) return null
                    end + 3
                }
                !hasDoctype && prefix.startsWith(DOCTYPE, offset) -> {
                    val start = offset + DOCTYPE.length
                    if (start == prefix.length) return null
                    if (prefix[start].code !in WHITESPACE) return prefix.substring(offset)
                    hasDoctype = true
                    val end = doctypeEnd(prefix, start) ?: return null
                    if (end < 0) return prefix.substring(offset)
                    end
                }
                else -> return prefix.substring(offset)
            }
        }
        return null
    }

    // Scan the bounded prefix without interpreting entities or resolving external identifiers.
    private fun doctypeEnd(prefix: String, start: Int): Int? {
        var cursor = start
        var subsetDepth = 0
        var quote: Char? = null
        while (cursor < prefix.length) {
            val position = cursor
            val char = prefix[cursor++]
            if (quote != null) {
                if (char == quote) quote = null
                continue
            }
            if ((char == 'S' || char == 'P') && prefix[position - 1].code in WHITESPACE &&
                EXTERNAL_IDENTIFIER.find(prefix, position)?.range?.first == position
            ) return -1
            when (char) {
                '\'', '"' -> quote = char
                '[' -> subsetDepth++
                ']' -> subsetDepth--
                '>' -> if (subsetDepth == 0) return cursor
                '<' -> {
                    val offset = cursor - 1
                    if (prefix.startsWith("<!--", offset)) {
                        val end = prefix.indexOf("-->", offset + 4)
                        if (end < 0) return null
                        cursor = end + 3
                    } else if (prefix.startsWith("<?", offset)) {
                        val end = prefix.indexOf("?>", offset + 2)
                        if (end < 0) return null
                        cursor = end + 2
                    }
                }
            }
        }
        return null
    }

    private fun skipXmlWhitespace(prefix: String, start: Int): Int {
        var offset = start
        while (offset < prefix.length && prefix[offset].code in WHITESPACE) offset++
        return offset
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
        private val HLS_TAG = Regex("(?m)^[ \\t]*#EXT-X-[A-Z]")
        private val UTF8_BOM = byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte())
        private val WHITESPACE = setOf(' '.code, '\t'.code, '\r'.code, '\n'.code)
        private const val DOCTYPE = "<!DOCTYPE"
        private val DASH_PREFIXES = listOf("<MPD", "<?", "<!--", DOCTYPE)
        private val EXTERNAL_IDENTIFIER = Regex("(?:SYSTEM|PUBLIC)(?=[\\s])")
        private val MPD_START = Regex("^<MPD(?=[\\s>/])")
    }
}
