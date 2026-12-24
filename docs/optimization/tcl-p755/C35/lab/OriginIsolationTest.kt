package com.nuvio.tv.ui.screens.search

import android.content.Context
import com.nuvio.tv.core.di.NetworkModule
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpModeFixture
import com.nuvio.tv.data.remote.api.createPlaybackAddonApi
import com.nuvio.tv.data.remote.api.getStreamsForPlayback
import io.mockk.every
import io.mockk.mockk
import java.net.Proxy
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

/** Run separately. Re-bind an ephemeral port during an active Retry-After. */
class OriginIsolationTest {
    @Test fun reusedAndDistinctPorts() {
        val dir = Files.createTempDirectory("origin").toFile()
        val ctx = mockk<Context>(relaxed = true) { every { cacheDir } returns dir }
        fun client() = NetworkModule.provideOkHttpClient(ctx)
        val basic = client()
        try {
            PlaybackHttpModeFixture().use { config ->
                runBlocking { config.save(PlaybackHttpMode.ALLOW) }
                fun validated() = NetworkModule.provideAddonValidatedOkHttpClient(ctx, basic)
                    .newBuilder().proxy(Proxy.NO_PROXY).build()
                val catalogClient = validated()
                val catalog = NetworkModule.provideAddonApi(
                    NetworkModule.provideRetrofit(catalogClient, NetworkModule.provideMoshi())
                )
                val port = MockWebServer().use { saved ->
                    saved.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "60"))
                    val result = runBlocking { catalog.getCatalog(saved.url("/catalog/tv/c1.json").toString()) }
                    result.errorBody()?.close()
                    assertEquals(429, result.code())
                    assertEquals(1, saved.requestCount)
                    catalogClient.connectionPool.evictAll()
                    saved.port
                }
                val next = validated()
                val streams = createPlaybackAddonApi(NetworkModule.provideRetrofit(next, NetworkModule.provideMoshi()), next)
                fun measure(server: MockWebServer, expected: Int, calls: Int) {
                    server.enqueue(MockResponse().setHeader("Cache-Control", "no-store").setBody("""{"streams":[]}"""))
                    val result = runBlocking {
                        streams.getStreamsForPlayback(server.url("/stream/tv/s3.json").toString(),
                            config.preferences, forceRefresh = true)
                    }
                    result.errorBody()?.close()
                    println("portReused=${server.port == port} code=${result.code()} calls=${server.requestCount}")
                    assertEquals(expected, result.code())
                    assertEquals(calls, server.requestCount)
                }
                MockWebServer().use { reused ->
                    reused.start(port)
                    measure(reused, 429, 0)
                    MockWebServer().use { other -> measure(other, 200, 1) }
                }
                catalogClient.cache?.close()
                next.cache?.close()
            }
        } finally {
            basic.cache?.close()
            dir.deleteRecursively()
        }
    }
}
