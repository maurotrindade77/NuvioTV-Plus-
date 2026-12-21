@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package androidx.media3.exoplayer.hls

import android.net.Uri
import androidx.media3.exoplayer.hls.playlist.*
import androidx.media3.exoplayer.source.chunk.Chunk
import com.nuvio.tv.ui.screens.player.PlaybackRedirectTest
import io.mockk.*
import java.io.File
import java.time.Instant
import org.objenesis.ObjenesisStd
import org.junit.Test

/** Independent counterexample. The generator's sequence numbers map to known
 * content. They are never proposed as a general identity across renditions. */
class Relogios {
    @Test fun compareOrigins() {
        val fixture=PlaybackRedirectTest()
        fixture.installUriFixture()
        try {
            val csv=File("relogios.csv")
            csv.writeText("origem,independentes,primeiro_bloco_alternativo,deslocamento_ms,bloco_proposto,reter,publicado,alvo_70\n")
            val bare=ObjenesisStd()
            val actual=bare.newInstance(DefaultHlsPlaylistTracker::class.java)
            val player=bare.newInstance(HlsChunkSource::class.java)
            val chunk=bare.newInstance(HlsMediaChunk::class.java)
            val tracker=mockk<HlsPlaylistTracker>()
            every { tracker.isLive } returns true
            val type=HlsChunkSource::class.java
            val select=type.declaredMethods.single { it.name=="getNextMediaSequenceAndPartIndex" }.apply { isAccessible=true }
            val retain=type.declaredMethods.single { it.name=="shouldForceKeepCurrentTrackSelection" }.apply { isAccessible=true }
            type.getDeclaredField("playlistTracker").apply { isAccessible=true }.set(player,tracker)
            val real=DefaultHlsPlaylistTracker::class.java
            val latest=real.declaredMethods.single { it.name=="getLatestPlaylistSnapshot" }.apply { isAccessible=true }
            val duration=15015000L
            val last=13L*duration
            val base=Instant.parse("2026-01-01T00:00:00Z")
            Chunk::class.java.getDeclaredField("startTimeUs").apply { isAccessible=true }.setLong(chunk,last)
            for (mode in listOf("primeira","anterior","pdt","pdt_atrasado","pdt_adiantado")) {
                for (flag in listOf(true,false)) {
                    type.getDeclaredField("independentSegments").apply { isAccessible=true }.setBoolean(player,flag)
                    fun read(first:Int,name:String,shift:Int=0):HlsMediaPlaylist {
                        val body=buildString {
                            append("#EXTM3U\n#EXT-X-TARGETDURATION:15\n#EXT-X-MEDIA-SEQUENCE:$first\n")
                            if (flag) append("#EXT-X-INDEPENDENT-SEGMENTS\n")
                            if (mode.startsWith("pdt")) {
                                append("#EXT-X-PROGRAM-DATE-TIME:")
                                append(base.plusMillis((first+shift)*15015L)).append('\n')
                            }
                            repeat(10){ append("#EXTINF:15.015,\n/$name/${(first+it)*5}.ts\n") }
                        }
                        return HlsPlaylistParser().parse(Uri.parse("https://fixture.invalid/$name.m3u8"),
                            body.byteInputStream()) as HlsMediaPlaylist
                    }
                    val epoch=if(mode.startsWith("pdt")) base.toEpochMilli()*1000 else 0L
                    // Normalize to the same reference origin in both routes.
                    val primary=read(5,"main").copyWith(epoch+5*duration,0)
                    real.getDeclaredField("primaryMediaPlaylistSnapshot").apply {
                        isAccessible=true
                    }.set(actual,primary)
                    val previous=if(mode=="anterior") read(4,"alt").copyWith(4*duration,0) else null
                    for(first in 5..7) {
                        val skew=when(mode) { "pdt_atrasado" -> -1; "pdt_adiantado" -> 1; else -> 0 }
                        val alternative=read(first,"alt",skew)
                        val merged=latest.invoke(actual,previous,alternative) as HlsMediaPlaylist
                        val origin=merged.startTimeUs-epoch
                        val delta=origin-first*duration
                        val pair=select.invoke(player,chunk,true,merged,origin,last+duration)
                        val seq=pair.javaClass.getField("first").get(pair) as Long
                        val part=pair.javaClass.getField("second").get(pair) as Int
                        val hold=retain.invoke(null,true,merged,seq,part,chunk,origin,last+417000L) as Boolean
                        val clip=seq*5
                        val published=seq in merged.mediaSequence until merged.mediaSequence+merged.segments.size
                        csv.appendText("$mode,$flag,${first*5},${delta/1000},$clip,$hold,$published,${clip==70L}\n")
                        check(delta==(if(mode=="primeira")5-first else skew)*duration)
                        check(clip==(if(flag)70L else 65L)-delta/duration*5)
                    }
                }
            }
        } finally { fixture.removeUriFixture() }
    }
}
