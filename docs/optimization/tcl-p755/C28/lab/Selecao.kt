@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package androidx.media3.exoplayer.hls

import android.net.Uri
import androidx.media3.exoplayer.hls.playlist.*
import androidx.media3.exoplayer.source.chunk.Chunk
import com.nuvio.tv.ui.screens.player.PlaybackRedirectTest
import io.mockk.*
import java.io.File
import org.objenesis.ObjenesisStd
import org.junit.Test

/** Exercise the shipped AAR decisions on controlled inputs. No position or flag
 * here is claimed to have been directly observed inside the Android selector. */
class Selecao {
    @Test fun compare() {
        val fixture=PlaybackRedirectTest()
        fixture.installUriFixture()
        try {
            val csv=File("selecao.csv")
            csv.writeText("independentes,anterior,maior_leitura_relativa_us,seq_proposta,bloco_proposto,manter_atual\n")
            val bare=ObjenesisStd()
            val src=bare.newInstance(HlsChunkSource::class.java)
            val chunk=bare.newInstance(HlsMediaChunk::class.java)
            val tracker=mockk<HlsPlaylistTracker>()
            every { tracker.isLive } returns true
            val type=HlsChunkSource::class.java
            val query=type.declaredMethods.single { it.name=="getNextMediaSequenceAndPartIndex" }.apply { isAccessible=true }
            val keep=type.declaredMethods.single { it.name=="shouldForceKeepCurrentTrackSelection" }.apply { isAccessible=true }
            type.getDeclaredField("playlistTracker").apply { isAccessible=true }.set(src,tracker)
            val len=15015000L
            val last=13L*len
            Chunk::class.java.getDeclaredField("startTimeUs").apply { isAccessible=true }.setLong(chunk,last)
            for (independent in listOf(false,true)) {
                val body=buildString {
                    append("#EXTM3U\n#EXT-X-TARGETDURATION:15\n#EXT-X-MEDIA-SEQUENCE:6\n")
                    if (independent) append("#EXT-X-INDEPENDENT-SEGMENTS\n")
                    repeat(10) { append("#EXTINF:15.015,\n/${30+it*5}.ts\n") }
                }
                val list=HlsPlaylistParser().parse(Uri.parse("https://fixture.invalid/list.m3u8"),
                    body.byteInputStream()) as HlsMediaPlaylist
                check(list.hasIndependentSegments==independent)
                type.getDeclaredField("independentSegments").apply { isAccessible=true }.setBoolean(src,independent)
                for (previous in listOf(chunk,null)) {
                    for(read in listOf(-500000L,0L,1L,399000L,857000L,15015000L)) {
                        val pair=query.invoke(src,previous,true,list,6*len,last+len)
                        val seq=pair.javaClass.getField("first").get(pair) as Long
                        val part=pair.javaClass.getField("second").get(pair) as Int
                        val held=keep.invoke(null,true,list,seq,part,previous,6*len,last+read) as Boolean
                        csv.appendText("$independent,${previous!=null},$read,$seq,${seq*5},$held\n")
                        check(seq==if(independent || previous==null)14L else 13L)
                        check(held==(!independent && previous!=null && read>0))
                    }
                }
            }
        } finally { fixture.removeUriFixture() }
    }
}
