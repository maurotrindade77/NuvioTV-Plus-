package com.nuvio.tv.ui.screens.search

import android.content.Context
import com.nuvio.tv.core.di.NetworkModule
import com.nuvio.tv.data.remote.api.*
import com.nuvio.tv.data.local.PlaybackHttpModeFixture
import com.nuvio.tv.data.local.PlaybackHttpMode
import io.mockk.every
import io.mockk.mockk
import java.nio.file.Files
import java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME
import java.time.ZonedDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.*
import org.junit.Test
import org.junit.Assert.assertEquals

class C33OriginTest {
 @Test fun seconds429() = trace(429,"60",true)
 @Test fun date503() = trace(503,RFC_1123_DATE_TIME.format(ZonedDateTime.now(ZoneOffset.UTC).plusMinutes(2)),true)
 @Test fun firstCatalog() = trace(429,"60",false)
 private fun trace(status:Int, wait:String, streamFirst:Boolean) {
  val temp=Files.createTempDirectory("fixture").toFile()
  val ctx=mockk<Context>(relaxed=true) {every { cacheDir } returns temp}
  val basic=NetworkModule.provideOkHttpClient(ctx)
  val client=NetworkModule.provideAddonValidatedOkHttpClient(ctx,basic).newBuilder().proxy(java.net.Proxy.NO_PROXY).build()
  try {
   val retrofit=NetworkModule.provideRetrofit(client,NetworkModule.provideMoshi())
   val streams=createPlaybackAddonApi(retrofit,client)
   val catalog=NetworkModule.provideAddonApi(retrofit)
   PlaybackHttpModeFixture().use { config ->
    runBlocking { config.save(PlaybackHttpMode.ALLOW) }
    MockWebServer().use { a -> MockWebServer().use { b ->
     a.enqueue(MockResponse().setResponseCode(status).setHeader("Retry-After",wait))
     for(s in listOf(a,b))repeat(5){s.enqueue(MockResponse().setHeader("Cache-Control","no-store").setBody("""{"streams":[],"metas":[]}"""))}
     suspend fun stream(s:MockWebServer,id:String):Int {
      val r=streams.getStreamsForPlayback(s.url("/stream/tv/$id.json").toString(),config.preferences,forceRefresh=true)
      r.errorBody()?.close()
      return r.code()
     }
     suspend fun cat(id:String):Int {
      val r=catalog.getCatalog(a.url("/catalog/tv/$id.json").toString())
      r.errorBody()?.close()
      return r.code()
     }
     runBlocking {
      if(streamFirst) assertEquals(status,stream(a,"s1")) else assertEquals(status,cat("c1"))
      assertEquals(status,stream(a,"s2"))
      assertEquals(status,cat("c2"))
      assertEquals(200,stream(b,"s3"))
     }
     val paths=List(a.requestCount){a.takeRequest().path}
     println("AUDIT ORIGIN status=$status date=${wait!="60"} streamFirst=$streamFirst wireA=$paths wireB="+b.requestCount)
     assertEquals(1,paths.size)
     assertEquals(1,b.requestCount)
    }}
   }
  } finally { basic.cache?.close();client.cache?.close();temp.deleteRecursively() }
 }
}
