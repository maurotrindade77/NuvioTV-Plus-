package com.nuvio.tv.ui.screens.player

/** A search hint, never an identity. Accept a single clear program and one AVC/HEVC
 * elementary stream. PSI must fit a packet. The video PES may straddle packets. */
internal object TsVideoClock {
    const val PREFIX = 188 * 8
    private const val HALF = 1L shl 32

    fun delta(a: Long, b: Long) = ((a - b + HALF) and (2 * HALF - 1)) - HALF

    fun locate(source: Long, anchor: Long, startUs: Long, starts: List<Long>): Int? {
        val point = startUs * 90 + delta(source, anchor) * 1000
        return starts.indices.singleOrNull { kotlin.math.abs(starts[it] * 90 - point) <= 90_000L }
    }

    fun first(bytes: ByteArray): Long? {
        if (bytes.size < PREFIX) return null
        fun u(i: Int) = bytes[i].toInt() and 255
        fun word(i: Int) = (u(i) shl 8) or u(i + 1)
        fun validSection(start: Int, end: Int): Boolean {
            var crc = -1
            for (i in start until end) {
                crc = crc xor (u(i) shl 24)
                repeat(8) { crc = (crc shl 1) xor if (crc < 0) 0x04c11db7 else 0 }
            }
            return crc == 0
        }

        var program = -1
        var pmt = -1
        var video = -1
        val counters = mutableMapOf<Int, Int>()
        val pes = ByteArray(264)
        var size = 0
        var timestamp: Long? = null
        for (i in 0 until PREFIX step 188) {
            val end = i + 188
            val pid = word(i + 1) and 8191
            val start = u(i+1) and 64 != 0
            val flags = u(i+3)
            if (u(i) != 71 || u(i+1) and 128 != 0 || flags and 192 != 0 || flags and 48 == 0) return null
            var k = i + 4
            if (flags and 32 != 0) {
                val n = u(k)
                if (n > 183 || n > 0 && u(k+1) and 128 != 0) return null
                k += n + 1
            }
            if (flags and 16 == 0) {
                if (k != end) return null
                continue
            }
            if (k >= end) return null
            if (pid == 8191) continue
            val last = counters.put(pid, flags and 15)
            if (last != null && (last + 1) % 16 != flags and 15) return null
            if (pid == 0 || pid == pmt) {
                if (!start) return null
                k += 1 + u(k)
                if (k + 12 > end || u(k+1) and 240 != 176 || u(k+5) and 1 == 0 || word(k+6) != 0) return null
                val limit = k + 3 + (word(k+1) and 4095)
                if (limit > end || limit < k + 16 || !validSection(k,limit)) return null
                if (pid == 0) {
                    if (u(k) != 0 || pmt != -1 || limit != k+16) return null
                    program = word(k+8)
                    pmt = word(k+10) and 8191
                    if (program == 0 || pmt !in 16..8190) return null
                } else {
                    if (u(k) != 2 || word(k+3) != program || video != -1) return null
                    var s = k + 12 + (word(k+10) and 4095)
                    val seen = mutableSetOf<Int>()
                    while (s < limit-4) {
                        if (s + 5 > limit-4) return null
                        val track = word(s+1) and 8191
                        if (track !in 16..8190 || track == pmt || !seen.add(track)) return null
                        when (u(s)) {
                            27, 36 -> if (video == -1) video = track else return null
                            3, 4, 15, 17, 129, 135 -> Unit
                            else -> return null
                        }
                        s += 5 + (word(s+3) and 4095)
                    }
                    if (s != limit-4 || video == -1) return null
                }
            } else if (pid == video && timestamp == null) {
                if (start != (size == 0)) return null
                val n = minOf(end-k, pes.size-size)
                bytes.copyInto(pes,size,k,k+n)
                size += n
                fun v(at: Int) = pes[at].toInt() and 255
                if (size < 9 || size < 9 + v(8)) continue
                val mode = v(7) shr 6
                val len = (v(4) shl 8) + v(5)
                if (v(0)!=0 || v(1)!=0 || v(2)!=1 || v(3) !in 224..239 || v(6) and 240 != 128 ||
                    mode !in 2..3 || v(8) < (if (mode == 3) 10 else 5) || len in 1 until 3 + v(8)) return null
                fun valid(at: Int, tag: Int) = v(at) shr 4 == tag && v(at) and v(at+2) and v(at+4) and 1 == 1
                if (!valid(9, mode) || mode == 3 && !valid(14, 1)) return null
                timestamp = ((v(9).toLong() and 14) shl 29) or (v(10).toLong() shl 22) or
                    ((v(11).toLong() and 254) shl 14) or (v(12).toLong() shl 7) or (v(13).toLong() shr 1)
            }
        }
        return timestamp
    }
}
