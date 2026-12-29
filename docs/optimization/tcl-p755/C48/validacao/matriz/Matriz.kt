package com.nuvio.tv.ui.screens.player
import android.net.Uri
import android.os.SystemClock
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.*
import java.io.File

private fun two(m:HlsManifest):HlsManifest {
 val uri=Uri.parse("https://example.org/master.m3u8")
 val text="#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2900000\n5.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=1900000\nalt.m3u8\n"
 val master=HlsPlaylistParser().parse(uri,text.byteInputStream()) as HlsMultivariantPlaylist
 val mm=HlsManifest::class.java.declaredConstructors.single().apply{isAccessible=true}.newInstance(master,m.mediaPlaylist) as HlsManifest
 check(master.variants.size==2 && HlsSceneAudit.selected(mm))
 return mm
}

fun main(args:Array<String>){
 val clips=(0..119).map { File(args[0],"Midia/"+it.toString().padStart(5,'0')+".ts").readBytes() }
 val groups=(55..75 step 5).associateWith { clips.subList(it,it+5).reduce(ByteArray::plus) }
 val dir=File(args[1])
 val go=File(dir,"ida.csv").printWriter()
 go.println("id,caso,clip,deslocamento,passo,tempo_ms,atual_ms,reserva_ms,margem_ok,automatica_ms,manual_ms,ganho_ms,multivariante")
 val ret=File(dir,"volta.csv").printWriter()
 ret.println("id,caso,grupo,indice,modo,sonda,leituras,bytes,admissao,esperado_ms,destino_ms")
 for(line in File(dir,"entradas.csv").readLines().drop(1)){
  val fields=line.split(',')
  val (id,kind)=fields
  val start=fields[2].toInt()
  val pos=fields[3].toLong()
  val first=fields[4].toInt()
  val actualTime=fields[5].toLong()
  val actualCurrent=fields[6].toLong()
  val absolute=start*3003L+pos
  SystemClock.time=0L
  if(kind=="ida"){
   val a=window(start,1)
   val scene=(absolute/3003).toInt()
   val off=absolute%3003
   check(scene==68 || scene==69)
   for(mode in listOf("unica","dupla","corpo_mudou","incompleto","sem_corpo","expirou","releitura","sem_intencao","trocou_variante","sem_contexto")){
    SystemClock.time=0
    val src=HlsLiveOverlap().apply{observeLive();applied(a)}
    for(i in 67..71) if(mode!="sem_contexto" || i!=scene-1) check(src.send(1,i,clips[i]))
    val proof=checkNotNull(src.capture(a,pos,true))
    if(mode!="sem_intencao")proof.reverse!!.manualStart=proof.startup
    val dst=HlsLiveOverlap().apply{observeLive();expect(proof)}
    for(step in 0..2){
     val raw=window(first+step*5,5)
     val b=if(mode=="dupla" || (mode=="trocou_variante" && step==0)) two(raw) else raw
     val shift=step*15015L
     val later=step==2 && actualTime>=0
     val time=if(mode=="expirou" && step==2)60000L else if(later)actualTime else listOf(1600L,8200L,23300L)[step]
     val current=if(later)actualCurrent else 105105L+listOf(0L,6600L,21700L)[step]-shift
     SystemClock.time=time
     dst.applied(b)
     for(i in (if(step==0)55 else 65+step*5)..65+step*5 step 5) {
      val bytes=groups.getValue(i).clone()
      if(i==65 && mode=="corpo_mudou")bytes[(65 until scene).sumOf{clips[it].size}+19100]++
      if(i==70 && mode=="sem_corpo")continue
      check(dst.send(5,i,bytes,i==65 && mode=="incompleto"))
      if(i==65 && mode=="releitura")dst.send(5,i,bytes)
      if(i==55)dst.expect(null)
     }
     val p=b.mediaPlaylist
     val exact=absolute-(first*3003L+shift)
     val automatic=proof.destination(p,a.mediaPlaylist,pos)
     val target=dst.replayTarget(proof,a.mediaPlaylist,pos,p,current)
     val safe=HlsLiveOverlap.safeTail(p,exact*1000)
     check(automatic==null && (safe==(step==2)))
     check(target==null || (mode=="unica" && step==2 && target==exact && safe && target-current>=2000L)) { "$id $mode $step $target" }
     go.println(listOf(id,mode,scene,off,step,time,current,p.durationUs/1000-exact,safe,automatic,target,target?.minus(current),proof.unsupportedVariants).joinToString(","))
    }
   }
  } else {
   val k=(absolute/15015).toInt()*5
   val b=window(start,5)
   val src=HlsLiveOverlap().apply{ observeLive();applied(b) }
   check(src.send(5,k,groups.getValue(k)))
   val from=checkNotNull(src.origin(b,pos))
   val orig=window(first,1)
   for(mode in listOf("direta","previa","deslizou1","deslizou2","deslizou3","deslizou4","duplicada","mudou_antes","mudou_depois","truncado","cancelado","1599","1600","outra_origem","inicio_tardio")){
    SystemClock.time=0L
    var n=0
    var bytes=0
    val audit=if(mode=="direta") null else HlsSceneAudit.check(from,orig.mediaPlaylist,HlsSceneProbe.clockAnchor(orig.mediaPlaylist.segments.size),{true}) {part,head->
     val i=part.sequence.toInt()
     val data=clips[if(mode=="duplicada" && i>=first+15) k+i-first-15 else i].clone()
     if(mode=="mudou_antes" && i==k+2)data[19100]++
     val res=if(head)data.copyOf(1504) else data
     n++;bytes+=res.size
     res
    }
    val slide=if(mode.startsWith("deslizou"))mode.last().digitToInt() else 0
    val next=window(first+slide,1)
    val p=next.mediaPlaylist
    val proof=checkNotNull(src.capture(b,pos,true))
    val rev=checkNotNull(proof.reverse)
    rev.manualStart=proof.startup
    if(audit?.evidence!=null)check(rev.suggest(audit.evidence!!,1600))
    SystemClock.time=if(mode=="inicio_tardio")1600 else 550
    val read=if(mode=="direta") rev.naturalReadUs(p,51051000) else rev.firstReadUs(p)
    val expected=absolute-(first+slide)*3003L
    var result:Long?=null
    if(read!=null) {
     val dst=HlsLiveOverlap().apply{ observeLive();applied(next);expect(proof) }
     for(i in k..k+4){
      val data=clips[i].clone()
      if(mode=="mudou_depois" && i==k+2)data[19100]++
      if(mode=="cancelado" && i==k+3)rev.cancel()
      dst.send(1,i,data,i==k+1 && mode=="truncado")
     }
     SystemClock.time=mode.toLongOrNull() ?: 1110
     val value=rev.resolveUs(p,51051000)
     val gate=CheckedOpening(1600L){mode!="outra_origem"}
     if(gate.confirm(rev.admission=="CONFIRMED",expected*1000,value?:-1L))result=value!!/1000
    }
    check(result==null || (mode in listOf("previa","1599","deslizou1","deslizou2","deslizou3","deslizou4") && result==expected && first+slide<=k))
    if(mode in listOf("previa","1599"))check(result==expected)
    ret.println(listOf(id,kind,k,k-first,mode,audit?.status,n,bytes,rev.admission,expected,result).joinToString(","))
   }
  }
 }
 go.close();ret.close()
}
