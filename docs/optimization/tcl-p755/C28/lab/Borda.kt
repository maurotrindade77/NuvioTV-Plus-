@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import java.io.File
import org.junit.Test

/** Use the same numbered TS objects as the emulator, with real C27 readers and playlists. */
class Borda {
    private val host="https://fixture.invalid/"
    private fun path(group:Int,i:Int)=host+"s/$group/0/$i.ts"
    private fun manifest(first:Int,group:Int,n:Int,extra:String=""): HlsManifest {
        val root=host+"$group.m3u8"
        val body=buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:${3*group}\n#EXT-X-MEDIA-SEQUENCE:${first/group}\n")
            repeat(n) {
                if (it==6) append(extra)
                append("#EXTINF:${if(group==5) "15.015" else "3.003"},\n${path(group,first+it*group)}\n")
            }
        }
        val p=HlsPlaylistParser().parse(Uri.parse(root),body.byteInputStream()) as HlsMediaPlaylist
        val m=HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(root)
        return HlsManifest::class.java.declaredConstructors.single().apply { isAccessible=true }
            .newInstance(m,p) as HlsManifest
    }

    @Test fun measure() {
        val fixture=PlaybackRedirectTest()
        fixture.installUriFixture()
        try {
            val dir=File(System.getenv("MEDIA"))
            val parts=(55..79).associateWith { File(dir,it.toString().padStart(5,'0')+".ts").readBytes() }
            val old=manifest(52,1,20)
            val a=old.mediaPlaylist
            val arriving=HlsLiveOverlap()
            arriving.applied(old)
            check(arriving.capture(old,51165L)==null)
            val suffix=(67..71).map { i ->
                val raw=parts.getValue(i)
                Stored((i-52)*3003L,raw.size,sha(raw))
            }
            // Force the original's deliberate mode for a counterfactual comparison.
            arriving.timeShifted()
            for(i in 67..71) {
                val raw=parts.getValue(i)
                checkNotNull(arriving.begin(path(1,i),raw.size.toLong())).read(raw,0,raw.size)
            }
            val out=File("borda.csv")
            out.writeText("etapa,parte_inicial,comando_ms,identidade_uri,c27_deliberado,sufixo_ms,referencia_ms,restante_ms,margem_c27,inicio_tres_alvos,bytes_lidos,bytes_resumidos,candidatos\n")
            for (ref in listOf(51165L,51433L,51084L)) {
                val expected=52L*3003+ref
                val proof=checkNotNull(arriving.capture(old,ref))
                val fine=manifest(22,1,50).mediaPlaylist
                check(HlsSourceHandoff.sharedPosition(a,fine,ref)==expected-22*3003)
                for (first in listOf(20,25,30,35)) {
                    val next=manifest(first,5,10)
                    val q=next.mediaPlaylist
                    val known=HlsSourceHandoff.sharedPosition(a,q,ref)
                    check(known==null)
                    val loading=HlsLiveOverlap()
                    loading.applied(next)
                    loading.expect(proof)
                    val results=mutableListOf<Long>()
                    var processed=0L
                    var hashed=0L
                    var n=0
                    for (i in listOf(55,60,65)) {
                        val bytes=(i..i+4).map { parts.getValue(it) }.reduce{ x,y -> x+y }
                        val normal=loading.begin(path(5,i),bytes.size.toLong())
                        val local=(i-first)*3003L
                        val readers=suffix.windowed(3).filter { ref in it.first().at until it.last().at+3003L }
                            .map { Trial(it,bytes.size,local,ref) }
                        var at=0
                        // Exercise transport-sized reads which do not line up with a TS packet.
                        val chunk=when(ref) { 51165L->8191; 51433L->16384; else->619 }
                        while(at<bytes.size) {
                            val length=minOf(chunk,bytes.size-at)
                            readers.forEach { it.update(bytes,at,length) }
                            normal?.read(bytes,at,length)
                            at+=length
                        }
                        normal?.closed()
                        processed+=at
                        hashed+=readers.sumOf { it.hashed }
                        n+=readers.size
                        results+=readers.mapNotNull { it.result() }
                    }
                    val c27=proof.destination(q,a,ref)
                    val found=results.single()
                    val target=expected-first*3003L
                    check(c27==null && found==target)
                    val tail=q.durationUs/1000-found
                    val margin=HlsLiveOverlap.safeTail(q,found*1000)
                    val start=q.segments.last { it.relativeStartTimeUs<=found*1000 }.relativeStartTimeUs
                    val standard=q.durationUs-start>=3*q.targetDurationUs
                    check(margin==(first>=30) && standard==(first>=30))
                    out.appendText("teste,$first,$ref,${known?:""},${c27?:""},$found,$target,$tail,$margin,$standard,$processed,$hashed,$n\n")
                }
            }
        } finally { fixture.removeUriFixture() }
    }
    private data class Stored(val at:Long,val count:Int,val digest:ByteArray)
    private fun sha(bytes:ByteArray)=java.security.MessageDigest.getInstance("SHA-256").digest(bytes)

    // Lab only, fixed TS fixture durations. No arithmetic based on the generator's IDs.
    // Retain only lengths, digests and the offset in A. Never retain or request video.
    private class Trial(val group:List<Stored>,val total:Int,val local:Long,val at:Long) {
        private var offset=0
        private var cursor=total-group.sumOf { it.count }
        private var next=0
        private var ok=cursor>0 && cursor%188==0 && group.zipWithNext().all { (x,y) -> y.at-x.at==3003L }
        private val hash=java.security.MessageDigest.getInstance("SHA-256")
        var hashed=0L
        fun update(bytes:ByteArray,index:Int,n:Int) {
            if (!ok) return
            var read=index+maxOf(0,cursor-offset)
            offset+=n
            if(offset>total) { ok=false; return }
            while (read<index+n && next<group.size) {
                val end=cursor+group[next].count
                val begin=offset-n+read-index
                if (cursor==begin && bytes[read]!=0x47.toByte()) { ok=false; return }
                val k=minOf(index+n-read,end-begin)
                check(k>0)
                hash.update(bytes,read,k)
                read+=k
                hashed+=k
                if(begin+k==end) {
                    if (!hash.digest().contentEquals(group[next].digest)) { ok=false; return }
                    next++
                    cursor=end
                }
            }
        }
        fun result():Long?=if (ok && offset==total && next==3)
            local+15015L-9009L+(at-group.first().at) else null
    }
}
