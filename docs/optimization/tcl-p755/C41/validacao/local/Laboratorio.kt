package com.nuvio.tv.ui.screens.player

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.*
import androidx.media3.exoplayer.source.ForwardingTimeline
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import java.io.File

// Laboratory publisher. Names are for routing and assertions only.
private const val root="https://example.org/"
private fun window(start:Int,step:Int,gap:Boolean=false):HlsManifest {
    val url="${root}$step.m3u8"
    val text=buildString {
        append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${step*3}\n#EXT-X-MEDIA-SEQUENCE:${start/step}\n")
        repeat(if(step==1) 20 else 10) {
            if(gap && it==2) append("#EXT-X-GAP\n")
            append("#EXTINF:${if(step==1) "3.003" else "15.015"},\n$step/${start+it*step}.ts\n")
        }
    }
    val p=HlsPlaylistParser().parse(Uri.parse(url),text.byteInputStream()) as HlsMediaPlaylist
    return HlsManifest::class.java.declaredConstructors.single().apply { isAccessible=true }
        .newInstance(HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(url),p) as HlsManifest
}

private fun HlsLiveOverlap.send(step:Int,i:Int,b:ByteArray,cut:Boolean=false):Boolean {
    val reader=begin("${root}$step/$i.ts",b.size.toLong()) ?: return false
    val end=b.size-if(cut) 1 else 0
    var pos=0
    while(pos<end) {
        val n=minOf(18121,end-pos)
        reader.read(b,pos,n)
        pos+=n
    }
    reader.closed()
    return true
}

// Only a controlled model of the initial period mapping, not a running ExoPlayer.
private fun proposed(m:HlsManifest,candidate:Long?):Long {
    val child=SinglePeriodTimeline(60060000L,60060000L,0L,51051000L,true,true,true,m,
        MediaItem.fromUri(m.mediaPlaylist.baseUri))
    val inspected=object: ForwardingTimeline(child) {
        override fun getWindow(index:Int,w:Timeline.Window,projectionUs:Long):Timeline.Window {
            val v=super.getWindow(index,w,projectionUs)
            if(candidate!=null && projectionUs==0L && v.manifest===m) v.defaultPositionUs=candidate
            return v
        }
    }
    val value=checkNotNull(inspected.getPeriodPositionUs(Timeline.Window(),Timeline.Period(),0,androidx.media3.common.C.TIME_UNSET))
    check(child.getWindow(0,Timeline.Window()).defaultPositionUs==51051000L)
    return value.second
}

fun main(args:Array<String>) {
    val clips=(0..119).map { File(args[0],"Midia/"+it.toString().padStart(5,'0')+".ts").readBytes() }
    val modes=listOf("natural","suggestion","group","middle","expired","changed","short","cancel","stale",
        "duplicate","gap","wrong_order","lost","mutable","too_late","next_block","stale_origin","refreshed_origin",
        "origin_short","origin_changed","captured_without_pts","expired_midway")
    println("id,mode,preflight,reads,bytes,group_start_ms,initial_ms,reverse,target_ms,expected_ms")
    for(row in File(args[1]).readLines().drop(1)) {
        val (id,block,first,off,expected)=row.split(',')
        val k=block.toInt()
        val start=first.toInt()
        val offset=off.toLong()
        val pos=105105L+offset
        val data=clips.subList(k,k+5).reduce(ByteArray::plus)
        val old=window(k-35,5)
        val fresh=window(start,1)
        val before=window(k-50,5)
        val added=window(k-45,5)
        for(mode in modes) {
            SystemClock.time=0
            val attempt=HlsLiveOverlap().apply { observeLive() }
            val race=mode in listOf("stale_origin","refreshed_origin","origin_short","origin_changed")
            if(race) {
                attempt.applied(before)
                if(mode!="stale_origin") attempt.applied(added)
                val admitted=attempt.send(5,k,data,mode=="origin_short")
                check(admitted==(mode!="stale_origin"))
                if(mode=="origin_changed") attempt.applied(null)
                attempt.applied(added)
                attempt.applied(old)
            } else {
                attempt.applied(old)
                check(attempt.send(5,k,data))
            }
            val from=attempt.origin(old,pos)
            val proof=attempt.capture(old,pos,passive=true)
            if(from==null || proof==null) {
                check(from==null && proof==null && mode in listOf("stale_origin","origin_short","origin_changed"))
                println("$id,$mode,NO_CAPTURE,0,0,,,NONE,,$expected")
                continue
            }
            val source=if(mode=="captured_without_pts") HlsSceneAudit.Origin(from.part.copy(pts=null),from.offsetUs,null) else from
            val dest=when(mode) {
                "gap"->window(start,1,true)
                "lost"->window(k+1,1)
                else->fresh
            }
            var n=0
            var bytes=0
            val audit=if(mode=="natural") null else HlsSceneAudit.check(source,dest.mediaPlaylist,17,{true}) { segment,head ->
                n++
                val i=segment.sequence.toInt()
                val raw=clips[if(mode=="duplicate" && i in k+5..k+9) i-5 else i]
                (if(head) raw.copyOf(1504) else raw).also { bytes+=it.size }
            }
            check(n<=11 && bytes<=2097152-65536)
            val m=if(mode=="stale") window(start+1,1) else dest
            val p=m.mediaPlaylist
            val ev=audit?.evidence
            val groupUs=ev?.let { dest.mediaPlaylist.segments[it.group.first].relativeStartTimeUs }
            val reverse=checkNotNull(proof.reverse)
            if(mode=="expired") SystemClock.time=1600L
            val current=if(mode=="next_block") null else from
            val offered=ev!=null && current!=null && ev.current(p,current) && ev.safe(p,current.offsetUs) &&
                mode!="mutable" && mode!="cancel" && SystemClock.time<1600
            if(offered) reverse.suggest(checkNotNull(ev),1600)
            val initial=proposed(m,when {
                !offered || mode=="suggestion" -> null
                mode=="middle" -> expected.toLong()*1000
                else -> groupUs
            })
            val loader=HlsLiveOverlap().apply { observeLive(); applied(m); expect(proof) }
            val startIndex=p.segments.indexOfLast { it.relativeStartTimeUs<=initial }
            val route=(startIndex until minOf(p.segments.size,startIndex+5)).toMutableList()
            if(mode=="wrong_order") java.util.Collections.swap(route,1,2)
            for((ix,j) in route.withIndex()) {
                if(mode=="expired_midway" && ix==2) SystemClock.time=1601
                val i=p.mediaSequence.toInt()+j
                val b=if(mode=="changed" && ix==3) clips[i].clone().also { it[20017]++ } else clips[i]
                loader.send(1,i,b,mode=="short" && ix==2)
            }
            if(mode=="too_late") SystemClock.time=1600
            val target=proof.destination(p,old.mediaPlaylist,pos)
            val shouldMatch=mode=="group" || mode=="refreshed_origin" || (mode=="middle" && offset<3003L)
            check(target==(if(shouldMatch) expected.toLong() else null)) { "$id $mode $target ${reverse.status}" }
            if(mode=="duplicate") check(audit?.status==HlsSceneAudit.Status.AMBIGUOUS)
            if(mode=="natural") check(reverse.status=="NO_UNIQUE_GROUP")
            if(mode=="suggestion") check(reverse.status=="NOT_LOADED")
            if(mode=="group") check(initial==groupUs && target==initial/1000+offset)
            println("$id,$mode,${audit?.status ?: "OFF"},$n,$bytes,${groupUs?.div(1000)?:""},${initial/1000},${reverse.status},${target?:""},$expected")
        }
    }
}
