package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import java.io.File
import java.security.MessageDigest

// The server recorded requests, not body completions. The test advances
// a monotonic clock by measured inter-request gaps and controlled delays.
// It is a sensitivity study, not a reconstruction of client event times.
private fun timed(first: Int, changed: Int?, skew: Long, pdt: Boolean): HlsMediaPlaylist {
    val text = buildString {
        append("#EXTM3U\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:$first\n")
        if (pdt) append("#EXT-X-PROGRAM-DATE-TIME:2026-01-01T00:00:00.000Z\n")
        repeat(20) {
            val id = first+it
            append("#EXTINF:3.003,\n${if (id==changed) id+100 else id}.ts\n")
        }
    }
    return (HlsPlaylistParser().parse(Uri.parse("https://example.org/live.m3u8"),
        text.byteInputStream()) as HlsMediaPlaylist).copyWith(1_000_000_000L + first*3_003_000L + skew,0)
}

fun main(args: Array<String>) {
    val clips = (0..119).map { File(args[0],"Midia/"+it.toString().padStart(5,'0')+".ts").readBytes() }
    println("group,trace_ms,first_ms,control,admission,status,decision_ms,position_us")
    for (k in 50..65 step 5) {
        val data = clips.subList(k,k+5).reduce(ByteArray::plus)
        val part = HlsLiveOverlap.Part(RepairSegment("old",k/5L,0,15_015_000), data.size.toLong(),
            MessageDigest.getInstance("SHA-256").digest(data),TsVideoClock.first(data))
        for (trace in listOf(listOf(0L,120L,734L,1112L,1408L),listOf(0L,192L,464L,552L,611L)))
            for (delay in listOf(0L,100L,400L,791L,792L,849L,850L,900L))
                for (mode in listOf("clean","slide","skew","changed","corrupt","cancel","no_date","idle")) {
                    var clock = 0L
                    val reverse = HlsReverseOverlap(part,6_313_000L,1_000_000_000L+k*3_003_000L) { clock }
                    reverse.manualStart = HlsProofStart()
                    var p = timed(k-3,null,0,true)
                    val default = 9_009_000L
                    check(reverse.naturalReadUs(p,default)==default)
                    var decision: Long? = null
                    for (j in 0..4) {
                        clock = delay + trace[j] + if (j>=2 && mode=="idle") 850 else 0
                        if (j==2) p = timed(if (mode=="slide") k-2 else k-3,
                            if (mode=="changed") k+3 else null, if (mode=="skew") 3003000L else 0L,mode!="no_date")
                        if (j==2 && mode=="cancel") reverse.cancel()
                        decision = reverse.resolveUs(p,default)
                        if (decision!=null) break
                        val id = HlsLiveOverlap.identity(p,k+j-p.mediaSequence.toInt())
                        val bytes = if (mode=="corrupt" && j==3) clips[k+j].clone().also { it[8000]++ } else clips[k+j]
                        val t = checkNotNull(reverse.begin(p,id,bytes.size.toLong(),{true},{}))
                        t.update(bytes,0,bytes.size)
                        t.complete()
                        decision = reverse.resolveUs(p,default)
                        if (decision!=null) break
                    }
                    val ok = mode in listOf("clean","slide") && delay<850 && delay+trace.last()<2200
                    val expected = if (!ok) default else if (mode=="slide") 12_319_000L else 15_322_000L
                    check(decision==expected && (reverse.admission=="CONFIRMED")==ok)
                    check(reverse.resolveUs(p,default)==null)
                    println("$k,${trace.last()},$delay,$mode,${reverse.admission},${reverse.status},$clock,$decision")
                }
    }
}
