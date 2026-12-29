package com.nuvio.tv.data.repository
import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.sync.AddonSyncService
import com.nuvio.tv.data.local.AddonPreferences
import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.data.remote.dto.AddonManifestDto
import com.nuvio.tv.data.mapper.toDomain
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Test
import retrofit2.Response
@OptIn(ExperimentalCoroutinesApi::class)
class Perm {
 @Test fun measure() = runTest {
  for(p in java.io.File(System.getProperty("perms")).readLines()) for(c in listOf("seis","falha0")){
   val sweep=true
   val times=p.split(" ").map{it.toLong()}
   val n=if(c in listOf("um","reativar","diretos","retirar","vencimento","adicionar"))1 else 6
   val urls=List(n){"https://lab.invalid/m$it"}
   val list=MutableStateFlow(if(c in listOf("diretos","adicionar")) emptyList() else urls)
   val names=MutableStateFlow(emptyMap<String,String>())
   val enabled=MutableStateFlow(urls.associateWith{ c!="reativar" && c!="desligados" })
   val settings=mockk<AddonPreferences>()
   every{settings.installedAddonUrls} returns list
   every{settings.userSetNames} returns names
   every{settings.addonEnabledStates} returns enabled
   coEvery{settings.setAddonEnabled(urls.first(),true)} coAnswers{enabled.value=mapOf(urls.first() to true);true}
   coEvery{settings.removeAddon(urls.first())} coAnswers{list.value=emptyList();true}
   coEvery{settings.addAddon(urls.first())} coAnswers{list.value=urls;true}
   val ctx=mockk<Context>(relaxed=true)
   val pref=mockk<SharedPreferences>(relaxed=true)
   every{ctx.getSharedPreferences("addon_manifest_cache",Context.MODE_PRIVATE)} returns pref
   fun dto(i:Int,v:String="1")=AddonManifestDto(id="i$i",name="lab$i",version=v)
   val onDisk=when(c){"salvos","retirar","vencimento"->urls;"misto","mistoFalha"->urls.drop(1);else->emptyList()}
   val saved=if(onDisk.isEmpty()) null else Gson().toJson(onDisk.associateWith{dto(urls.indexOf(it),"0.9").toDomain(it)})
   every{pref.getString("manifests_v2",null)} returns saved
   val auth=mockk<AuthManager>(relaxed=true)
   every{auth.isAuthenticated} returns false
   val api=mockk<AddonApi>()
   val calls=IntArray(n)
   var pending=0;var peak=0;var complete=0;var cancelled=0;var errors=0
   val origin=testScheduler.currentTime
   fun now()=testScheduler.currentTime-origin
   var clock=if(sweep)86400000L else 100L
   var recovered=false
   var first:Long?=null;var last:Long?=null
   val k=if(sweep)"normal" else "controle"
   fun event(s:String,i:Int=-1){}
   coEvery{api.getManifest(any())} coAnswers{
     val idx=urls.indexOf(firstArg<String>().substringBefore("/manifest.json"));check(idx>=0)
     calls[idx]++;pending++;peak=maxOf(peak,pending);event("inicio",idx)
     try{
       delay(times[idx])
       if(!recovered && (c=="todosFalham" || (idx==0 && c in listOf("falha0","recuperar","mistoFalha")) || (idx==5 && c=="falha5"))){
          event("falha",idx);errors++;throw java.io.IOException("offline")
       }
       event("sucesso",idx);complete++
       Response.success(dto(idx))
     } catch(e:CancellationException){cancelled++;event("cancelamento",idx);throw e} finally{pending--}
   }
   val repo=AddonRepositoryImpl(api,settings,mockk<AddonSyncService>(relaxed=true),auth,ctx,StandardTestDispatcher(testScheduler),{clock})
   val obs=launch(UnconfinedTestDispatcher(testScheduler)){
    repo.getInstalledAddons().collect{addons->
      val ok=addons.count{it.version=="1" && it.enabled}
      if(first==null && ok>0) first=now()
      if(last==null && ok==n) last=now()
      event("lista_${addons.size}_v1_${ok}")
    }
   }
   runCurrent()
   when(c){
    "apelido"->{advanceTimeBy(80);event("apelido");names.value=mapOf(urls.first() to "novo")}
    "ordem"->{advanceTimeBy(80);event("ordem");list.value=urls.reversed()}
    "reativar"->{check(calls.sum()==0);event("reativar");repo.setAddonEnabled(urls.first(),true)}
    "diretos"->{event("quatro_chamadores");coroutineScope{repeat(4){launch{repo.fetchAddon(urls.first())}}}}
    "adicionar"->{event("validar");repo.fetchAddon(urls.first());event("instalar");repo.addAddon(urls.first())}
    "retirar"->{advanceTimeBy(60);event("remover");repo.removeAddon(urls.first());advanceUntilIdle();advanceTimeBy(200);event("reinstalar");repo.addAddon(urls.first())}
    "recuperar"->{advanceUntilIdle();advanceTimeBy(100);event("rede_e_apelido");recovered=true;names.value=mapOf(urls.first() to "novo")}
    "vencimento"->{advanceUntilIdle(); clock+=21600000;event("seis_horas");names.value=mapOf(urls.first() to "novo");advanceUntilIdle();clock++;event("mais_um_ms");names.value=mapOf(urls.first() to "outro")}
   }
   advanceUntilIdle()
   val state=repo.getInstalledAddons().first()
   check(state.size==list.value.size && pending==0 && complete+cancelled+errors==calls.sum())
   val good=state.count{it.enabled && it.version=="1"}
   val old=state.count{it.enabled && it.version=="0.9"}
   check(good == if(c=="seis")6 else 5)
   println("ME $c;$p;$n;${calls.sum()};$complete;$cancelled;$errors;$peak;${first?:""};${last?:""};${now()};$good;$old;"+calls.joinToString(" "))
   obs.cancelAndJoin();io.mockk.clearMocks(api,settings,ctx,pref,auth)
  }
 }
}
