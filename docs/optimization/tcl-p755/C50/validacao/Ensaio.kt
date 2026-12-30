package com.nuvio.tv.ui.screens.player
import androidx.media3.common.C
import androidx.media3.common.text.Cue
import androidx.media3.extractor.text.CuesWithTiming
import java.util.Locale
import kotlin.system.measureNanoTime
import kotlin.random.Random

private fun cue(start:Long,duration:Long,label:Int)=CuesWithTiming(listOf(Cue.Builder().setText("$label").build()),start,duration)
@Volatile private var blackhole=0
private fun bench(n:Int){
    val cues=List(n) { i->cue((i/2)*2880000000L/n,if(i%29==1)15000000L else 2100000L,i) }
    val index=ActiveCueIndex(cues)
    val random=Random(49)
    val slots=LongArray(14400){it*100000L}
    val edge=cues.flatMap{listOf(it.startTimeUs-1,it.startTimeUs,it.endTimeUs-1,it.endTimeUs)}
    val positions=slots.toList()+edge+List(8000){random.nextLong(1500000000L)}
    for(t in positions) check(collectActiveSidecarCues(cues,t)==index.at(t))
    fun query(fast:Boolean):Double {
        var k=0
        val ns=measureNanoTime {
            for(t in slots)k+=if(fast)index.at(t).size else collectActiveSidecarCues(cues,t).size
        }
        blackhole=k
        return ns.toDouble()/slots.size/1000
    }
    repeat(3){query(true);query(false)}
    val slow=mutableListOf<Double>();val fast=mutableListOf<Double>()
    repeat(9){if(it%2==0){slow.add(query(false)); fast.add(query(true))}else{fast.add(query(true));slow.add(query(false))}}
    println(String.format(Locale.ROOT,"SRT simulado | %d entradas | %d comparações | mediana das médias de 9 rodadas | C49 %.3f us | índice %.3f us | %d bytes vetor",n,positions.size,slow.sorted()[4],fast.sorted()[4],8*n))
}
fun main(){

    val open=listOf(cue(0,C.TIME_UNSET,0),cue(1000000,2000000,1),cue(1000000,1000,2))
    val a=ActiveCueIndex(open)
    for(i in 0..1000)check(collectActiveSidecarCues(open,i*5000L)==a.at(i*5000L))
    println("Duração aberta e sobreposição | 1001 comparações OK")
    bench(480)
    bench(2400)
    bench(6000)
}
