package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import java.io.File
import java.time.Instant

// Standalone laboratory run. The synthetic publisher, not the player, owns
// the clip numbers. Feed real C38 clear TS bodies through the production reader.
private const val root = "https://example.org/"

private fun list(first: Int, step: Int, clock: Boolean, shift: Int = 0): HlsManifest {
    val url = "${root}$step.m3u8"
    val text = buildString {
        append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${step*3}\n")
        append("#EXT-X-MEDIA-SEQUENCE:${first/step}\n")
        if (clock) append("#EXT-X-PROGRAM-DATE-TIME:${Instant.ofEpochMilli(1767225600000L+(first+shift)*3003L)}\n")
        repeat(if (step==1) 20 else 10) {
            append("#EXTINF:${if (step==1) "3.003" else "15.015"},\n$step/${first+it*step}.ts\n")
        }
    }
    val p = HlsPlaylistParser().parse(Uri.parse(url),text.byteInputStream()) as HlsMediaPlaylist
    return HlsManifest::class.java.declaredConstructors.single().apply { isAccessible = true }
        .newInstance(HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(url), p) as HlsManifest
}

private fun HlsLiveOverlap.feed(step: Int, index: Int, bytes: ByteArray, truncated: Boolean = false) {
    val reader = checkNotNull(begin("${root}$step/$index.ts",bytes.size.toLong()))
    val end = bytes.size - if (truncated) 1 else 0
    var at = 0
    while (at < end) {
        val n = minOf(7919,end-at)
        reader.read(bytes,at,n)
        at += n
    }
    reader.closed()
}

fun main(args: Array<String>) {
    fun clip(n: Int) = File(args[0], n.toString().padStart(5,'0')+".ts").readBytes()
    val rows = File(args[1]).readLines().drop(1)
    check(rows.size==16)
    println("version,route,mode,status,match_ms")
    for (line in rows) {
        val cols = line.split(',')
        val group = cols[2].substringBefore('-').toInt()
        val requested = cols[3].split(' ').map { it.toInt() }
        val first = requested.first()-17
        val original = first + 20 - 50 - cols[10].toInt()/3003
        val expected = cols[7].toLong()
        val at = (first-original)*3003L + expected
        check(original+(at/15015).toInt()*5==group)
        val block = (group..group+4).map(::clip).reduce(ByteArray::plus)
        check(block.size == cols[5].toInt())
        for (mode in listOf("recorded","clock_only","bytes_only","complete","changed","partial","skew","expired")) {
            val clock = mode != "recorded" && mode != "bytes_only"
            val old = list(original,5,clock)
            val output = list(first,1,clock,if (mode=="skew") 1 else 0)
            val a = HlsLiveOverlap().apply { observeLive(); applied(old); feed(5,group,block) }
            val proof = checkNotNull(a.capture(old,at,true))
            val b = HlsLiveOverlap().apply { observeLive(); expect(proof); preview(output) }
            val loads = if (mode in listOf("recorded","clock_only")) requested else (group..group+4).toList()
            for (i in loads) {
                val bytes = clip(i)
                if (mode=="changed" && i==group+2) bytes[222]++
                b.feed(1,i,bytes,mode=="partial" && i==group+3)
            }
            val actual = if (mode=="expired") list(group+1,1,true) else output
            b.applied(actual)
            val result = proof.destination(actual.mediaPlaylist,old.mediaPlaylist,at)
            check(result == (if (mode=="complete") expected else null)) { "$line $mode $result" }
            println("${cols[0]},${cols[1]},$mode,${proof.reverse?.status},${result ?: ""}")
        }
    }
}
