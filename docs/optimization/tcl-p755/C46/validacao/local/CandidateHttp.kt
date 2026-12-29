package com.nuvio.tv.data.repository
import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.nuvio.tv.core.di.NetworkModule
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.sync.AddonSyncService
import com.nuvio.tv.data.local.AddonPreferences
import com.nuvio.tv.data.remote.dto.AddonManifestDto
import com.nuvio.tv.data.mapper.toDomain
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import okhttp3.mockwebserver.*
import java.util.concurrent.TimeUnit
import java.nio.file.Files
import org.junit.Test
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.InetAddress

class CandidateHttp {
 @Test fun lab() = runBlocking {
  for(round in 1..3)for(c in listOf("seis","falha0","mistoFalha","reativar","diretos")) for(kind in listOf("C46")){
   MockWebServer().use { server ->
    server.start(InetAddress.getByName("127.0.0.1"),0)
    val temp=Files.createTempDirectory("local").toFile()
    val pref=mockk<SharedPreferences>(relaxed=true)
    val ctx=mockk<Context>(relaxed=true)
    every{ctx.cacheDir} returns temp
    every{ctx.getSharedPreferences("addon_manifest_cache",Context.MODE_PRIVATE)} returns pref
    val basic=NetworkModule.provideOkHttpClient(ctx)
    val client=NetworkModule.provideAddonValidatedOkHttpClient(ctx,basic).newBuilder().proxy(java.net.Proxy.NO_PROXY).build()
    val job=java.util.concurrent.Executors.newFixedThreadPool(3).asCoroutineDispatcher()
    try {
     val rt=NetworkModule.provideRetrofit(client,NetworkModule.provideMoshi())
     val api=NetworkModule.provideAddonApi(rt)
     val n=if(c=="reativar"||c=="diretos")1 else 6
     val urls=List(n){"http://127.0.0.1:${server.port}/m$it"}
     val active=MutableStateFlow(urls.associateWith{c!="reativar"})
     val settings=mockk<AddonPreferences>()
     every{settings.installedAddonUrls} returns flowOf(if(c=="diretos") emptyList() else urls)
     every{settings.userSetNames} returns flowOf(emptyMap())
     every{settings.addonEnabledStates} returns active
     coEvery{settings.setAddonEnabled(urls.first(),true)} coAnswers {active.value=mapOf(urls.first() to true); true}
     val auth=mockk<AuthManager>(relaxed=true)
     every{auth.isAuthenticated} returns false
     val saved=if(c=="mistoFalha") Gson().toJson(urls.drop(1).associateWith{AddonManifestDto(id="i${urls.indexOf(it)}",name="lab",version="0.9").toDomain(it)}) else null
     every {pref.getString("manifests_v2",null)} returns saved
     val error=(c=="falha0"||c=="mistoFalha")
     server.dispatcher=object:okhttp3.mockwebserver.Dispatcher(){
      override fun dispatch(request:okhttp3.mockwebserver.RecordedRequest):MockResponse {
       val id=request.path!!.substringAfter("/m").substringBefore("/").toInt()
       val reply=MockResponse().setHeader("Cache-Control","no-store").setHeadersDelay(140L+id*65L,TimeUnit.MILLISECONDS)
       if(error && id==0) return reply.setResponseCode(502).setBody("offline")
       return reply.setBody("""{"id":"i$id","name":"lab","version":"1"}""")
      }
     }
     var valid=0;var savedCount=0
     val start=System.nanoTime()
     var firstMs=-1L
     fun since()=(System.nanoTime()-start)/1000000L
     if(kind=="C46"){
       val observed = java.util.concurrent.CopyOnWriteArrayList<com.nuvio.tv.core.network.ManifestDispatch>()
       val repo=AddonRepositoryImpl(api,settings,mockk<AddonSyncService>(relaxed=true),auth,ctx,job,{System.currentTimeMillis()}, observe = {_,_,_->
          com.nuvio.tv.core.network.ManifestDispatch().also{ observed.add(it) }
       })
       withTimeout(30000L){
         if(c=="reativar"){
           repo.getInstalledAddons().first{it.size==1 && !it[0].enabled}
           check(server.requestCount==0)
           repo.setAddonEnabled(urls.first(),true)
         }
         if(c=="diretos"){
           coroutineScope{repeat(4){launch{repo.fetchAddon(urls.first())}}}
         }else{
           if(c!="mistoFalha"){
             repo.getInstalledAddons().first{items->items.any{it.version=="1"}}
             firstMs=since()
           }
           repo.getInstalledAddons().first{items->items.size==n && (c=="mistoFalha" || items.count{it.version=="1"}==n-(if(error)1 else 0))}
         }
       }
       val ready=since()
       var before=server.requestCount
       var q=0
       withTimeout(30000L){while(q<14){delay(100);val after=server.requestCount;if(before==after)q++ else {before=after;q=0}}}
       check(observed.sumOf { it.exchanges } == server.requestCount)
       check(observed.all { !it.cache && !it.paused })
       val items=repo.getInstalledAddons().first()
       valid=items.count{it.version=="1"}
       savedCount=items.count{it.version=="0.9"}
       check(c=="diretos" || (items.size==n && valid+savedCount==n-(if(error)1 else 0)))
       print("LAB $round;$c;$kind;$firstMs;$ready;$valid;$savedCount;")
     }else{
       val slots=Semaphore(3)
       val r=coroutineScope{urls.map { url -> async{
        slots.withPermit{
          val ok=api.getManifest(url+"/manifest.json").let{it.isSuccessful && it.body()?.version=="1"}
          if(ok && firstMs<0)firstMs=since()
          ok
        }
       }}.awaitAll()}
       val ready=since()
       check(r.count{it}==n-(if(error)1 else 0))
       print("LAB $round;$c;$kind;$firstMs;$ready;${r.count{it}};0;")
     }
     val count=server.requestCount
     val hits=IntArray(n)
     val order=List(count){
       val req=server.takeRequest(1,TimeUnit.SECONDS)!!
       check(req.method=="GET")
       val i=req.path!!.substringAfter("/m").substringBefore("/").toInt()
       check(req.path=="/m$i/manifest.json")
       hits[i]++;i
     }
     check(count>=1 && (kind!="referencia" || hits.all{it==1}))
     println("$count;${if(error)hits[0] else 0};${hits.joinToString(" ")};${order.joinToString(" ")}")
    }finally{job.close();basic.cache?.close();client.cache?.close();temp.deleteRecursively()}
   }
  }
  Unit
 }
}
