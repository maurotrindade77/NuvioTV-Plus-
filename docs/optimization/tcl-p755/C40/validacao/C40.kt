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
    val lab=File(args[0])
    val sample=File(lab,"Laboratorio/dados")
    val clips=(0..119).map { File(lab,"Midia/"+it.toString().padStart(5,'0')+".ts").readBytes() }
    File(sample,"pts.csv").readLines().forEachIndexed { i,row ->
        check(TsVideoClock.first(clips[i])==row.split(',')[1].toLong()) { "pts $i" }
    }
    println("version,route,mode,decision,ms,reads,bytes")
    val rows=File(sample,"ensaio.csv").readLines().drop(1)
    for (batch in rows.chunked(13)) {
        val expected=batch[2].split(',')[8].toLong()
        for (line in batch) {
            val (version,route,mode,block,first)=line.split(',')
            val k=block.toInt()
            val start=first.toInt()-17
            val old=list(k,5,false)
            val new=list(start,1,false)
            val window=new.mediaPlaylist
            val data=clips.subList(k,k+5).reduce(ByteArray::plus)
            val offset=expected-3003L*(k-start)
            val prev=HlsLiveOverlap().apply { observeLive(); applied(old); feed(5,k,data) }
            val origin=checkNotNull(prev.origin(old,offset))
            val orig=if(mode=="no_pts") HlsSceneAudit.Origin(origin.part.copy(pts=null),origin.offsetUs,null) else
                if(mode=="clock_conflict") HlsSceneAudit.Origin(origin.part,origin.offsetUs,0) else origin
            var n=0
            var bytes=0
            var stop=false
            val p=if(mode=="clock_conflict") list(start,1,true).mediaPlaylist else window
            val audit=HlsSceneAudit.check(orig,p,17,{ !stop }) { id,prefix ->
                val i=id.sequence.toInt()
                n++
                val raw=when {
                    mode=="natural" && i<first.toInt() || mode=="hint_only" && !prefix -> null
                    mode=="missing" && i==k+1 -> null
                    mode=="wrong_pts" && i==first.toInt() -> clips[i-1]
                    mode=="changed" && i==k+3 -> clips[i].clone().also { it[20017]++ }
                    mode=="truncated" && i==k+1 -> clips[i].copyOf(1700)
                    mode=="reordered" && i==k+1 -> clips[i+1]
                    mode=="cancel" && i==k+1 -> clips[i].also { stop=true }
                    mode=="duplicate_unseen" && i in k+5..k+9 -> clips[i-5]
                    else -> clips[i]
                }
                raw?.let { if(prefix) it.copyOf(1504) else it }?.also { bytes+=it.size }
            }
            val finalWindow=if(mode=="stale") list(start+1,1,false).mediaPlaylist else p
            val actual=audit.evidence?.takeIf { it.current(finalWindow,orig) }?.let {
                (p.segments[it.group.first].relativeStartTimeUs+orig.offsetUs)/1000
            }
            val status=if(mode=="stale" && actual==null) "STALE" else audit.status.name
            println("$version,$route,$mode,$status,${actual?:""},$n,$bytes")
            check(actual==(if(mode=="full") expected else null)) { line }
            if (mode=="duplicate_unseen") check(status=="AMBIGUOUS")
        }
    }
}
