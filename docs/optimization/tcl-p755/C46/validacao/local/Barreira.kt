package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.SampleStream
import java.io.File
import java.lang.reflect.Proxy

private inline fun <reified T> fake(noinline call: (String, Array<out Any?>) -> Any?) =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
        call(method.name, args ?: emptyArray())
    } as T

// Real production reverse evidence, period wrapper and gate. Only the child streams and clock are fake.
fun main(args:Array<String>) {
    val clips=(0..119).map { File(args[0],"Midia/"+it.toString().padStart(5,'0')+".ts").readBytes() }
    println("grupo,caminho,atraso_ms,decisao,leituras,tempo_us")
    for ((k,old,first) in listOf(Triple(55,111647L,53),Triple(75,108889L,75))) {
        val b=window(k-35,5)
        val a=window(first,1)
        val src=HlsLiveOverlap().apply{observeLive(); applied(b)}
        check(src.send(5,k,clips.subList(k,k+5).reduce(ByteArray::plus)))
        val from=checkNotNull(src.origin(b,old))
        val want=(old-35*3003L+(k-first)*3003L)*1000
        val audit=HlsSceneAudit.check(from,a.mediaPlaylist,17,{true}) { id,head ->
            val raw=clips[id.sequence.toInt()]
            if (head) raw.copyOf(1504) else raw
        }
        val proof=checkNotNull(audit.evidence)
        for (mode in listOf("ok","alterado","perfil","atrasado","busca","cancelado","incompleto",
            "durante_busca","nao_exato","falha","janela","antes","serial","rejeitado")) {
            for (delay in listOf(1L,750L,799L,800L,900L,1599L,1600L,1800L)) {
                SystemClock.time=0L
                val capture=checkNotNull(src.capture(b,old,true))
                val reverse=checkNotNull(capture.reverse)
                reverse.manualStart=capture.startup
                check(reverse.suggest(proof,1600))
                val start=checkNotNull(reverse.firstReadUs(a.mediaPlaylist))
                val loader=HlsLiveOverlap().apply{observeLive(); applied(a); expect(capture)}
                var current=true
                val barrier=CheckedOpening(1600L) { current }
                var reads=0
                var seeks=0
                val child=fake<MediaPeriod> { method,values ->
                    when(method) {
                        "readDiscontinuity" -> C.TIME_UNSET
                        "seekToUs" -> {
                            seeks++
                            if(mode=="durante_busca") SystemClock.time=1600L
                            if(mode=="serial") current=false
                            (values[0] as Long) + if(mode=="nao_exato") 1L else 0L
                        }
                        "selectTracks" -> {
                            @Suppress("UNCHECKED_CAST")
                            val streams=values[2] as Array<SampleStream?>
                            for(i in streams.indices) streams[i]=fake<SampleStream> { event,_ ->
                                when(event) {
                                    "isReady" -> true
                                    "skipData" -> { reads++; 1 }
                                    else -> error(event)
                                }
                            }
                            start
                        }
                        else -> error(method)
                    }
                }
                val period=HlsReturnPeriod(child,reverse,start,HlsReturnWindow(a.mediaPlaylist,0,51051000),barrier)
                val streams=arrayOfNulls<SampleStream>(2)
                period.selectTracks(arrayOfNulls(2),BooleanArray(2),streams,BooleanArray(2),0)
                fun held() = streams.all { !it!!.isReady && it.skipData(0)==0 } && reads==0
                check(held())
                if(mode=="antes") { SystemClock.time=1600L; check(!barrier.pending()) }
                for(i in k..k+4) {
                    val raw=clips[i].clone()
                    if(i==k+1 && mode=="alterado") raw[19100]++
                    if(i==k+3 && mode=="atrasado") { SystemClock.time=1600L; check(!barrier.pending()) }
                    if(i==k+3 && mode=="cancelado") reverse.cancel()
                    loader.send(1,i,raw,i==k+2 && mode=="incompleto")
                    check(held())
                }
                SystemClock.time=maxOf(SystemClock.time,delay)
                when(mode) {
                    "perfil" -> current=false
                    "busca" -> period.seekToUs(500L)
                    "falha" -> barrier.reject("PLAYER")
                    "janela" -> period.refresh(null)
                    "rejeitado" -> barrier.reject("NO_PERIOD")
                }
                val pos=period.readDiscontinuity()
                val expected=mode=="ok" && delay<1600L
                if(expected) {
                    check(pos==want && barrier.decision=="OPEN" && seeks==1)
                    check(streams.all { it!!.isReady && it.skipData(0)==1 } && reads==2)
                } else {
                    SystemClock.time=1700L
                    check(!barrier.pending())
                    check(pos==C.TIME_UNSET && barrier.decision!="OPEN" && held())
                    check(period.readDiscontinuity()==C.TIME_UNSET && held())
                }
                println(listOf(k,mode,delay,barrier.decision,reads,pos.takeIf{expected}).joinToString(","))
            }
        }
    }
}
