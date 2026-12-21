@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import java.io.File
import org.junit.Test

/** Use the same numbered TS objects as the emulator, with real C26 readers and playlists. */
class Trecho {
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
            val parts=(55..59).associateWith { File(dir,it.toString().padStart(5,'0')+".ts").readBytes() }
            val bytes=parts.values.reduce { a,b -> a+b }
            check(bytes.size==1257908)
            val old=manifest(52,1,20)
            val next=manifest(20,5,10)
            val p=old.mediaPlaylist
            val q=next.mediaPlaylist
            val ref=16055L
            val expected=112151L
            check(HlsSourceHandoff.sharedPosition(p,q,ref)==null)
            check(HlsSourceHandoff.delayedPosition(p,q,ref)==106145L)
            check(HlsSourceHandoff.delayedPosition(p,manifest(20,5,10,"#EXT-X-GAP\n").mediaPlaylist,ref)==null)
            check(HlsSourceHandoff.delayedPosition(p,manifest(20,5,10,"#EXT-X-DISCONTINUITY\n").mediaPlaylist,ref)==null)
            val out=File("trecho.csv")
            out.writeText("caso,bytes_lidos,referencia_ms,sem_prova_ms,correspondencia_ms,notificacoes\n")
            fun trial(label:String, size:Int, flip:Int=-1, valid:Boolean=false, connected:Boolean=true) {
                val incoming=HlsLiveOverlap()
                incoming.applied(old)
                incoming.timeShifted()
                for (i in 56..59) {
                    val part=parts.getValue(i)
                    checkNotNull(incoming.begin(path(1,i),part.size.toLong())).read(part,0,part.size)
                }
                val proof=checkNotNull(incoming.capture(old,ref))
                var count=0
                proof.onMatch={count++}
                val target=HlsLiveOverlap()
                target.applied(next)
                target.expect(proof)
                val reader=checkNotNull(target.begin(path(5,55),bytes.size.toLong()))
                val data=bytes.copyOf()
                if(flip>=0) data[flip]=(data[flip].toInt() xor 1).toByte()
                var at=0
                while(at<size) {
                    val n=minOf(510000,size-at)
                    if (!connected && at>=1020000) proof.onMatch=null
                    reader.read(data,at,n)
                    at+=n
                }
                val found=proof.destination(q,p,ref)
                check(found==if(valid) expected else null)
                check(count==if(valid && connected) 1 else 0)
                out.appendText("$label,$size,$expected,${HlsSourceHandoff.delayedPosition(p,q,ref)},${found?:""},$count\n")
            }
            trial("uma_remessa",510000)
            trial("duas_remessas",1020000)
            trial("ultimo_byte_pendente",bytes.size-1)
            trial("completo",bytes.size,valid=true)
            trial("ultima_parte_diverge",bytes.size,flip=bytes.lastIndex-100)
            trial("parte_atual_diverge",bytes.size,flip=600000)
            trial("prefixo_fora_da_prova",bytes.size,flip=2000,valid=true)
            trial("observador_removido",bytes.size,valid=true,connected=false)
        } finally { fixture.removeUriFixture() }
    }
}
