package com.nuvio.tv.ui.screens.player

import android.net.Uri
import android.os.SystemClock
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.*
import java.io.File

// Laboratory publisher. Names are for routing and assertions only.
private const val root="https://example.org/"
internal fun window(start:Int,step:Int,gap:Boolean=false):HlsManifest {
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

internal fun HlsLiveOverlap.send(step:Int,i:Int,b:ByteArray,cut:Boolean=false):Boolean {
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

fun main(args:Array<String>) {
    val clips=(0..119).map { File(args[0],"Midia/"+it.toString().padStart(5,'0')+".ts").readBytes() }
    val checks = File(args[1]).printWriter()
    checks.println("group,mode,index,condition,decision")
    println("k,mode,j,target,short,skip,origin,capture,pts,audit")
    for(k in 50..65 step 5) for(mode in listOf("plain","passive","active","passive_short","cut","bad","missing")) for(j in 0..4) {
        val a=window(k-10,1)
        val start=if(mode=="passive_short") k-45 else k-25
        val b=window(start,5)
        val src=HlsLiveOverlap().apply { observeLive(); applied(a) }
        for(i in k-10 until k+10) if(mode!="missing" || i!=k+4) check(src.send(1,i,clips[i]))
        val old=(10+j)*3003L+500
        val pos=(k-start+j)*3003L+500
        val proof=if(mode=="plain") null else src.capture(a,old,mode!="active")
        val dst=HlsLiveOverlap().apply { observeLive(); expect(proof); applied(b) }
        val data=clips.subList(k,k+5).reduce(ByteArray::plus)
        if(mode=="bad") data[10000]=(data[10000].toInt() xor 1).toByte()
        check(dst.send(5,k,data,mode=="cut"))
        val target=proof?.destination(b.mediaPlaylist,a.mediaPlaylist,old)
        check(target==null || target==pos && mode in setOf("active","passive"))
        val later=window(start+10,5)
        dst.applied(later)
        val skip=proof?.repeated(later.mediaPlaylist,a.mediaPlaylist,old)
        val current=dst.origin(later,pos-30030)
        val audit=current?.let { HlsSceneAudit.check(it,a.mediaPlaylist,17,{true}) { id,head ->
            val raw=clips[id.sequence.toInt()]
            if(head) raw.copyOf(1504) else raw
        } }
        if(audit?.evidence!=null) check(audit.evidence!!.group==10..14 && mode!="bad")
        if(target!=null) {
            for(trial in listOf("ok","expire","tamper","cancel","slide")) {
                SystemClock.time=0
                val ev=audit?.evidence
                if(ev==null) {
                    checks.println("$k,$mode,$j,$trial,NO_ORIGIN")
                    continue
                }
                val back=checkNotNull(dst.capture(later,pos-30030,true))
                val reverse=checkNotNull(back.reverse)
                reverse.manualStart=back.startup
                reverse.suggest(ev,1600)
                val newest=if(trial=="slide") window(k-9,1) else a
                val p=newest.mediaPlaylist
                val first=reverse.firstReadUs(p)
                val shift=if(trial=="slide") 3003L else 0L
                if(first==null) {
                    check(trial=="slide")
                    checks.println("$k,$mode,$j,$trial,${reverse.admission}")
                    continue
                }
                check(first==(30030L-shift)*1000)
                val loader=HlsLiveOverlap().apply { observeLive(); applied(newest); expect(back) }
                for(i in k..k+4) {
                    val raw=if(i==k+3 && trial=="tamper") clips[i].clone().also { it[20017]++ } else clips[i]
                    if(i==k+4 && trial=="expire") SystemClock.time=1600
                    if(i==k+4 && trial=="cancel") reverse.cancel()
                    loader.send(1,i,raw)
                }
                val resolved=reverse.resolveUs(p,51051000L)
                check(resolved==if(trial=="ok" || trial=="slide") (old-shift)*1000L else 51051000L)
                check(reverse.resolveUs(p,51051000L)==null)
                checks.println("$k,$mode,$j,$trial,${reverse.admission}")
            }
            SystemClock.time=0
        }
        println("$k,$mode,$j,$target,${proof?.shortCandidate},$skip,${current!=null},${dst.capture(later,pos-30030,true)!=null},${current?.part?.pts!=null},${audit?.status}")
    }
    checks.close()
}
