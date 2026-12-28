package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import java.io.File
import okhttp3.ResponseBody.Companion.toResponseBody

// Apenas diagnóstico em JVM, sem alterar nenhuma classe do aplicativo.
fun main(args:Array<String>){
 val clips=(0..119).map { File(args[0],"Midia/"+it.toString().padStart(5,'0')+".ts").readBytes() }
 fun block(k:Int)=clips.subList(k,k+5).reduce(ByteArray::plus)
 println("caso,controle,alvo_esperado_ms,alvo_obtido_ms,estado,leituras_auditoria,bytes_auditoria")
 for (start in 55..58) for(mode in listOf("integro","alterado","incompleto")) {
    val a=window(53,1)
    val b=window(20,5)
    val src=HlsLiveOverlap().apply{ observeLive(); applied(a) }
    for(i in start..68) check(src.send(1,i,clips[i]))
    val old=17758L
    val proof=checkNotNull(src.capture(a,old,false))
    val dst=HlsLiveOverlap().apply{ observeLive(); expect(proof); applied(b) }
    val data=block(55)
    if(mode=="alterado") data[data.size-100]++
    dst.send(5,55,data,mode=="incompleto")
    val res=proof.destination(b.mediaPlaylist,a.mediaPlaylist,old)
    check(res == if (mode=="integro" && start<=57) 116857L else null)
    println("inicio$start,$mode,116857,$res,${if(res!=null) "MATCH" else "SEM_PROVA"},0,0")
 }
 for((label,old,first) in listOf(Triple("ba",111647L,53),Triple("aba",108889L,75))) {
    val k=if(label=="ba")55 else 75
    val b=window(k-35,5)
    val a=window(first,1)
    val src=HlsLiveOverlap().apply{ observeLive(); applied(b) }
    check(src.send(5,k,block(k)))
    val from=checkNotNull(src.origin(b,old))
    val want=old-35*3003L+(k-first)*3003L
    for (mode in listOf("direta","previa","corpo_alterado","apos_alterado","incompleto","expirou","cancelado","deslizou","sem_grupo")) {
        SystemClock.time=0L
        val back=checkNotNull(src.capture(b,old,true))
        val reverse=checkNotNull(back.reverse)
        reverse.manualStart=back.startup
        var count=0
        var bytes=0
        val initial=if(mode=="sem_grupo") window(k+1,1) else a
        val audit=if(mode=="direta") null else HlsSceneAudit.check(from,initial.mediaPlaylist,17,{true}) { id,head ->
            val i=id.sequence.toInt()
            val raw=clips[i].clone()
            if(mode=="corpo_alterado" && i==k+2) raw[19100]++
            val reply=if(head) raw.copyOf(1504) else raw
            count++; bytes+=reply.size
            reply
        }
        val fresh=if(mode=="deslizou") window(first+1,1) else initial
        val p=fresh.mediaPlaylist
        val ev=audit?.evidence
        if(ev!=null) check(reverse.suggest(ev,1600))
        val read=if(ev!=null)reverse.firstReadUs(p) else reverse.naturalReadUs(p,51051000L)
        var result:Long?=null
        if(read!=null){
            val loader=HlsLiveOverlap().apply{observeLive(); applied(fresh); expect(back)}
            for(i in k..k+4) {
                val raw=clips[i].clone()
                if(mode=="apos_alterado" && i==k+1) raw[19100]++
                if(i==k+4 && mode=="expirou") SystemClock.time=1600L
                if(i==k+4 && mode=="cancelado") reverse.cancel()
                loader.send(1,i,raw,mode=="incompleto" && i==k+2)
            }
            val r=reverse.resolveUs(p,51051000L)
            if(reverse.admission=="CONFIRMED") result=r?.div(1000)
        }
        val target=if(mode=="deslizou")want-3003L else want
        check(result==null || (mode in listOf("previa","deslizou") && result==target))
        println("$label,$mode,$target,$result,${audit?.status}/${reverse.admission},$count,$bytes")
    }
 }
 SystemClock.time=0L
 File(args[1],"reexecucao.csv").printWriter().use { out ->
   out.println("caso,inicio,janela,pos,resultado_android,esperado,obtido")
   for (line in File(args[1],"entradas.csv").readLines().drop(1)) {
      val (_,x,y,z,_)=line.split(',')
      val first=x.toInt()
      val orig=y.toInt()
      val pos=z.toLong()
      val a=window(orig,1)
      val b=window(20,5)
      val source=HlsLiveOverlap().apply{observeLive();applied(a)}
      for (i in first..68) check(source.send(1,i,clips[i]))
      val proof=checkNotNull(source.capture(a,pos,false))
      val dest=HlsLiveOverlap().apply{observeLive(); expect(proof); applied(b)}
      dest.send(5,55,block(55))
      val res=proof.destination(b.mediaPlaylist,a.mediaPlaylist,pos)
      val exact=(orig-20)*3003L+pos
      check(res==exact) { "$line $res" }
      out.println("$line,$exact,$res")
   }
 }
 File(args[1],"janelas.csv").printWriter().use { out ->
    out.println("grupo,indice,condicao,status,leituras,bytes")
    for (k in listOf(55,75)) {
      val b=window(k-35,5)
      val src=HlsLiveOverlap().apply{observeLive(); applied(b)}
      check(src.send(5,k,block(k)))
      val from=checkNotNull(src.origin(b,if(k==55)111647L else 108889L))
      for (i in 0..15) for(mode in listOf("ok","mudou","faltou","cancelou")) {
        val a=window(k-i,1)
        var count=0
        var total=0
        val r=HlsSceneAudit.check(from,a.mediaPlaylist,17,{mode!="cancelou"||count<3}) { id,head ->
          val j=id.sequence.toInt()
          val data=clips[j].clone()
          if(j==k+2 && mode=="mudou") data[23002]++
          val res=if(head) data.copyOf(1504) else data
          count++; total+=res.size
          if(j==k+2 && mode=="faltou" && !head) null else res
        }
        check(r.evidence==null || mode=="ok" && r.evidence!!.group==(i..i+4))
        out.println("$k,$i,$mode,${r.status},$count,$total")
      }
    }
 }
 File(args[1],"transporte.csv").printWriter().use { out ->
    out.println("caso,bytes_aceitos,imutavel")
    val request=okhttp3.Request.Builder().url("https://example.org/x.ts").build()
    for (mode in listOf("imutavel","sem_immutable","no_store","privado","ignora_range","cookie","range_errado")) {
       val r=okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
         .code(if(mode=="ignora_range")200 else 206).message("synthetic")
         .header("Content-Length","1504")
         .header("Cache-Control",when(mode){"sem_immutable"->"public";"no_store"->"no-store";"privado"->"private";else->"public, immutable"})
         .header("Content-Range",if(mode=="range_errado") "bytes 1-1504/255680" else "bytes 0-1503/255680")
         .apply{ if(mode=="cookie") header("Set-Cookie","lab=1") }
         .body(ByteArray(1504).toResponseBody()).build()
       val n=HlsSceneProbe.acceptedLength(r,true,2097152)
       check((n!=null)==(mode in listOf("imutavel","sem_immutable")))
       out.println("$mode,$n,${r.cacheControl.immutable}")
    }
 }
 // Varia apenas o parâmetro anchor da função de auditoria publicada.
 File(args[1],"ancoras.csv").printWriter().use { out ->
    out.println("grupo,indice,ancora,condicao,status,leituras,bytes")
    for (k in listOf(55,75,30,45,65,80,90)) {
      val b=window(k-25,5)
      val src=HlsLiveOverlap().apply{observeLive(); applied(b)}
      check(src.send(5,k,block(k)))
      val from=checkNotNull(src.origin(b,25*3003L+if(k==55)6542L else 3784L))
      val anchors=if(k==55 || k==75)(0..19).toList() else listOf(4,9,14,17)
      for (i in 0..15) {
        val a=window(k-i,1)
        val dup=if(i<8)15 else 0
        for (anchor in anchors) for(mode in listOf("ok","duplica")) {
          var count=0
          var total=0
          val r=HlsSceneAudit.check(from,a.mediaPlaylist,anchor,{true}) { id,head ->
            val j=id.sequence.toInt()-(k-i)
            val data=clips[if(mode=="duplica" && j in dup..dup+4) k+j-dup else id.sequence.toInt()]
            val res=if(head) data.copyOf(1504) else data
            count++; total+=res.size
            res
          }
          check(r.evidence==null || mode=="ok" && r.evidence!!.group==(i..i+4))
          out.println("$k,$i,$anchor,$mode,${r.status},$count,$total")
        }
      }
    }
 }

 File(args[1],"repeticao.csv").printWriter().use { out ->
   out.println("grupo,offset_ms,modo,alvo_ms")
   for(k in 50..85 step 5) for(offset in listOf(100,500,2400))
    for(mode in listOf("integro","vizinho","meio","ultimo","incompleto","expirou","automatico","releitura","ausente","pts")) {
     SystemClock.time=0L
     val a=window(k-2,1)
     val src=HlsLiveOverlap().apply { observeLive(); applied(a) }
     for(i in k+2..k+4) check(src.send(1,i,clips[i]))
     val pos=5*3003L+offset
     val proof=checkNotNull(src.capture(a,pos,true))
     if(mode!="automatico") proof.reverse!!.manualStart=proof.startup
     val dst=HlsLiveOverlap().apply { observeLive(); expect(proof) }
     for(slide in 0..2) {
       SystemClock.time=if(slide==2 && mode=="expirou") 60_000L else slide*15000L
       val b=window(k-45+slide*5,5)
       dst.applied(b)
       for(i in (if(slide==0) k-10 else k+5*slide)..k+5*slide step 5) {
         if(i==k+5 && mode=="ausente") continue
         val bytes=block(i)
         val n=listOf("vizinho","meio","ultimo").indexOf(mode)
         if(n>=0 && i==k) bytes[(k until k+2+n).sumOf { clips[it].size }+4000]++
         if(mode=="pts" && i==k) clips[i-1].copyInto(bytes,0,0,1504)
         check(dst.send(5,i,bytes,mode=="incompleto" && i==k))
         if(i==k && mode=="releitura") check(dst.send(5,i,bytes))
         if(i==k-10) dst.expect(null)
       }
       val target=dst.replayTarget(proof,a.mediaPlaylist,pos,b.mediaPlaylist,106000L)
       val exact=38*3003L+offset
       val wanted=if(mode=="integro" && slide==2) exact else null
       check(wanted==target && proof.destination(b.mediaPlaylist,a.mediaPlaylist,pos)==null) {
          "$k $mode $slide $target $wanted"
       }
       if(slide==2) out.println("$k,$offset,$mode,$target")
     }
    }
 }
}
