package com.nuvio.tv.ui.screens.player
import android.os.SystemClock
import java.io.File
fun main(args:Array<String>){
 val clips=(0..119).map { File(args[0],"Midia/"+it.toString().padStart(5,'0')+".ts").readBytes() }
 File(args[1],"ancoras.csv").printWriter().use { out ->
 out.println("grupo,indice,ancora,cenario,sonda,leituras,bytes,prefixos,deslizamento,grupo_inteiro,alvo_atual")
 for (k in listOf(55,75)) {
   SystemClock.time=0
   val src=HlsLiveOverlap()
   val old=window(k-30,5)
   src.observeLive();src.applied(old)
   check(src.send(5,k,clips.subList(k,k+5).reduce(ByteArray::plus)))
   val offset=if(k==55) 6683L else 4595L
   val origin=checkNotNull(src.origin(old,90090+offset))
   for (index in 0..15) for(anchor in 17..HlsSceneProbe.clockAnchor(20)) for(mode in listOf("ok","duplicado","alterado","sem_prefixo")){
    val n=k-index
    val original=window(n,1).mediaPlaylist
    val dup=if(index<8) n+15 else n
    var calls=0
    var bytes=0
    val heads=mutableListOf<Int>()
    val result=HlsSceneAudit.check(origin,original,anchor,{true}) {id,head->
      val i=id.sequence.toInt()
      calls++
      if(head) heads.add(i-n)
      if(mode=="sem_prefixo" && head)return@check null
      val j=if(mode=="duplicado" && i in dup..dup+4) k+i-dup else i
      val b=if(head) clips[j].copyOf(1504) else clips[j].clone()
      if(mode=="alterado" && i==k+1 && !head)b[19888]++
      bytes+=b.size
      b
    }
    check(mode=="ok" || result.evidence==null)
    if(result.evidence!=null)check(result.evidence!!.group==index..index+4)
    for(shift in 0..5){
       val p=window(n+shift,1).mediaPlaylist
       val re=result.evidence?.revalidate(p,origin)
       if(re!=null)check(re.first==index-shift && re.last==index-shift+4 && shift<=index)
       out.println(listOf(k,index,anchor,mode,result.status,calls,bytes,heads.joinToString("/"),shift,shift<=index,re!=null).joinToString(","))
    }
   }
 }
 }
}
