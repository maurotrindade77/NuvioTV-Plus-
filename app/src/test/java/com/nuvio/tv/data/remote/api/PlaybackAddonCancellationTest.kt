package com.nuvio.tv.data.remote.api

import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpModeFixture
import com.squareup.moshi.Moshi
import java.io.IOException
import java.util.concurrent.TimeUnit.SECONDS
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class PlaybackAddonCancellationTest {
    @Test(timeout = 20_000)
    fun cancellingProductionLookupWhileConvertingBodyClosesTheHttpCall() = runBlocking {
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody("""{"streams":[""" + " ".repeat(16_384) + "]}")
                    .throttleBody(1, 1, SECONDS))
                val reading = CompletableDeferred<Unit>()
                val closed = CompletableDeferred<Unit>()
                val client = OkHttpClient.Builder().eventListener(object : EventListener() {
                    override fun responseBodyStart(call: Call) { reading.complete(Unit) }
                    override fun responseBodyEnd(call: Call, byteCount: Long) { closed.complete(Unit) }
                    override fun callFailed(call: Call, ioe: IOException) { closed.complete(Unit) }
                }).build()
                val retrofit = Retrofit.Builder().baseUrl(server.url("/"))
                    .addConverterFactory(MoshiConverterFactory.create(Moshi.Builder().build())).build()
                val api = createPlaybackAddonApi(retrofit, client)
                val lookup = async {
                    api.getStreamsForPlayback(server.url("/stream/channel/test.json").toString(),
                        settings.preferences, forceRefresh = true)
                }
                withTimeout(6_000) { reading.await() }
                lookup.cancelAndJoin()
                withTimeout(6_000) { closed.await() }
                assertEquals(1, server.requestCount)
            }
        }
    }
}
