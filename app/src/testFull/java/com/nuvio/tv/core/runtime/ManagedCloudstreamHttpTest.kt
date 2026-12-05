package com.nuvio.tv.core.runtime

import com.lagradost.cloudstream3.app
import com.nuvio.tv.NuvioApplication
import com.nuvio.tv.core.network.MediaRedirectFailure
import com.nuvio.tv.core.network.MediaRedirectStop
import com.nuvio.tv.core.network.validatedMediaRedirects
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpModeFixture
import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.data.remote.api.createPlaybackAddonApi
import com.nuvio.tv.data.remote.api.getStreamsForPlayback
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.File
import java.net.InetAddress
import java.net.Proxy
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import okhttp3.Cache
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ManagedCloudstreamHttpTest {
    @get:Rule val tmp = TemporaryFolder()
    private val original = app
    private val auth = mapOf(
        "Authorization" to "Bearer test-only", "Cookie" to "private=fixture", "X-Media-Key" to "test-only",
        "Range" to "bytes=12-",
    )

    @After fun restoreGlobal() {
        if (app !== original) app.baseClient.cache?.close()
        app = original
    }

    @Test fun untrustedCertificateFailsThroughNiceHttpEvenWithVerifyFalse() {
        val tls = localTls()
        tls.https().use { server ->
            installManagedCloudstreamHttp(tmp.root, CookieJar.NO_COOKIES, fixtureClient())
            server.enqueue(MockResponse().setBody("fixture transport"))
            for (verify in listOf(true, false)) {
                assertThrows(SSLHandshakeException::class.java) {
                    runBlocking { app.get(url(server).toString(), headers = auth, verify = verify) }
                }
            }
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun trustedCertificateStillRequiresCorrectHostname() {
        val tls = localTls()
        tls.https().use { server ->
            installManagedCloudstreamHttp(tmp.root, CookieJar.NO_COOKIES, tls.client())
            server.enqueue(MockResponse().setBody("fixture transport"))
            assertThrows(SSLPeerUnverifiedException::class.java) {
                runBlocking { app.get(url(server, "wrong.fixture.invalid").toString(), headers = auth, verify = false) }
            }
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun sameOriginKeepsCredentialsAndManualRedirectStaysUnfollowed() = runBlocking {
        val tls = localTls()
        tls.https().use { server ->
            installManagedCloudstreamHttp(tmp.root, CookieJar.NO_COOKIES, tls.client())
            val origin = url(server)
            val target = origin.resolve("/segment")!!
            server.enqueue(redirect(target))
            server.enqueue(redirect(target))
            server.enqueue(MockResponse().setResponseCode(206).setBody("fixture"))
            val manual = app.get(origin.toString(), headers = auth, allowRedirects = false)
            assertEquals(302, manual.code)
            assertEquals(1, server.requestCount)
            assertEquals(206, app.get(origin.toString(), headers = auth, verify = false).code)
            repeat(3) {
                val received = server.takeRequest(2, TimeUnit.SECONDS)!!
                auth.forEach { (name, value) -> assertEquals(value, received.getHeader(name)) }
            }
        }
    }

    @Test fun anotherHostOrPortGetsRangeWithoutCredentialsOnRedirectOrSegment() = runBlocking {
        val tls = localTls()
        tls.https().use { main -> tls.https().use { other ->
            installManagedCloudstreamHttp(tmp.root, NuvioApplication.extensionCookieJar, tls.client())
            val mainUrl = url(main, "localhost")
            val targets = listOf(url(other, "localhost"), url(main, "127.0.0.1"))
            main.enqueue(MockResponse().setHeader("Set-Cookie", "primary=fixture; Path=/; Secure").setBody("fixture"))
            assertEquals(200, app.get(mainUrl.resolve("/auth")!!.toString()).code)
            assertNull(main.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("Cookie"))
            for ((index, target) in targets.withIndex()) {
                val destination = if (index == 0) other else main
                val segment = target.resolve("/video-$index")!!
                main.enqueue(redirect(segment))
                destination.enqueue(MockResponse().setResponseCode(206).setBody("fixture"))
                assertEquals(206, app.get(mainUrl.resolve("/index-$index")!!.toString(), headers = auth).code)
                assertEquals("test-only", main.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("X-Media-Key"))
                assertRangeOnly(destination, segment.encodedPath)

                destination.enqueue(MockResponse().setResponseCode(206).setBody("fixture"))
                assertEquals(206, app.get(segment.toString(), headers = mapOf("Range" to "bytes=12-")).code)
                assertRangeOnly(destination, segment.encodedPath)
            }
            main.enqueue(MockResponse().setBody("fixture"))
            assertEquals(200, app.get(mainUrl.resolve("/cookie")!!.toString()).code)
            assertEquals("primary=fixture", main.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("Cookie"))
        } }
    }

    @Test fun clonesCannotFollowHttpsToHttpOrHttpToHttps() = runBlocking {
        val tls = localTls()
        tls.https().use { https -> MockWebServer().use { http ->
            http.start(loopback, 0)
            val secure = url(https)
            val plain = url(http)
            installManagedCloudstreamHttp(tmp.root, CookieJar.NO_COOKIES, tls.client())
            https.enqueue(redirect(plain))
            assertEquals(302, app.get(secure.toString(), headers = auth, allowRedirects = true).code)
            assertEquals(0, http.requestCount)
            http.enqueue(redirect(secure))
            assertEquals(302, app.get(plain.toString(), allowRedirects = true).code)
            assertEquals(1, https.requestCount)
        } }
    }

    @Test(timeout = 20_000)
    fun `only scoped CloudStream NiceHttp source requests can upgrade and follow multiple origins`() = runBlocking {
        val tls = localTls()
        tls.https().use { secure -> tls.https().use { cdn -> MockWebServer().use { http ->
            http.start(loopback, 0)
            val entry = url(http).resolve("/extract?sig=fixture%2B1")!!
            val a = url(secure).resolve("/one")!!
            val b = url(cdn).resolve("/two")!!
            val back = a.resolve("/back")!!
            installManagedCloudstreamHttp(tmp.root, CookieJar.NO_COOKIES, tls.client())
            http.enqueue(redirect(a))
            secure.enqueue(redirect(b))
            cdn.enqueue(redirect(back))
            secure.enqueue(MockResponse().setResponseCode(206).setBody("fixture"))
            val response = withCloudstreamSourceResolution {
                coroutineScope {
                    async(Dispatchers.IO) { app.get(entry.toString(), headers = auth, verify = false) }.await()
                }
            }
            assertEquals(206, response.code)
            val initial = http.takeRequest(2, TimeUnit.SECONDS)!!
            assertEquals("/extract?sig=fixture%2B1", initial.path)
            assertEquals("Bearer test-only", initial.getHeader("Authorization"))
            assertRangeOnly(secure, a.encodedPath)
            assertRangeOnly(cdn, b.encodedPath)
            assertRangeOnly(secure, back.encodedPath)

            http.enqueue(redirect(a))
            assertEquals(302, app.get(entry.toString()).code)
            assertEquals(2, secure.requestCount)

            http.enqueue(redirect(a))
            val manual = withCloudstreamSourceResolution { app.get(entry.toString(), allowRedirects = false) }
            assertEquals(302, manual.code)
            assertEquals(2, secure.requestCount)

            secure.enqueue(redirect(entry))
            val blocked = withCloudstreamSourceResolution { app.get(a.toString()) }
            assertEquals(302, blocked.code)
            assertNull(blocked.headers["Location"])
            assertEquals(3, http.requestCount)

            val invalid = url(secure, "wrong.fixture.invalid").resolve("/invalid-host")!!
            http.enqueue(redirect(invalid))
            val badTls = runCatching { withCloudstreamSourceResolution { app.get(entry.toString(), verify = false) } }.exceptionOrNull()
            assertEquals(SSLPeerUnverifiedException::class.java, badTls?.javaClass)
            assertEquals(3, secure.requestCount)

            http.enqueue(redirect(a))
            secure.enqueue(redirect(entry.resolve("/downgrade-after-upgrade")!!))
            val afterUpgrade = withCloudstreamSourceResolution { app.get(entry.toString()) }
            assertEquals(302, afterUpgrade.code)
            assertNull(afterUpgrade.headers["Location"])
            assertEquals(5, http.requestCount)
            assertEquals(4, secure.requestCount)
        } } }
    }

    @Test(timeout = 20_000)
    fun `saved ALLOW applies to the Retrofit stream endpoint while catalog stays strict`() = runBlocking {
        val tls = localTls()
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            settings.reopen()
            tls.https().use { main -> tls.https().use { cdn -> MockWebServer().use { http ->
                http.start(loopback, 0)
                val origin = url(main).resolve("/stream/movie/tt0000001.json?sig=fixture%2B1")!!
                val plain = url(http).resolve("/lookup")!!
                val secure = url(cdn).resolve("/resolve")!!
                val returning = origin.resolve("/new-stream")!!
                val client = tls.client().addInterceptor { chain ->
                    chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer test-only")
                        .header("X-Media-Key", "fixture").build())
                }.validatedMediaRedirects().build()
                val retrofit = Retrofit.Builder().baseUrl(url(main).resolve("/")!!).client(client)
                    .addConverterFactory(MoshiConverterFactory.create(Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()))
                    .build()
                val streams = createPlaybackAddonApi(retrofit, client)
                main.enqueue(redirect(plain))
                http.enqueue(redirect(secure))
                cdn.enqueue(redirect(returning))
                main.enqueue(MockResponse().setBody("{\"streams\":[{\"name\":\"fixture\",\"url\":\"https://media.example/video.m3u8\"}]}"))
                val result = streams.getStreamsForPlayback(origin.toString(), settings.preferences)
                assertEquals("fixture", result.body()?.streams?.single()?.name)
                val first = main.takeRequest(2, TimeUnit.SECONDS)!!
                assertEquals("/stream/movie/tt0000001.json?sig=fixture%2B1", first.path)
                assertEquals("Bearer test-only", first.getHeader("Authorization"))
                for (edge in listOf(http, cdn)) {
                    val received = edge.takeRequest(2, TimeUnit.SECONDS)!!
                    assertNull(received.getHeader("Authorization"))
                    assertNull(received.getHeader("X-Media-Key"))
                }
                assertEquals("/new-stream", main.takeRequest(2, TimeUnit.SECONDS)?.path)

                main.enqueue(redirect(plain))
                val catalog = retrofit.create(AddonApi::class.java).getCatalog(origin.resolve("/catalog/movie/test.json")!!.toString())
                assertEquals(302, catalog.code())
                assertEquals(1, http.requestCount)

                for (mode in listOf(PlaybackHttpMode.ASK, PlaybackHttpMode.BLOCK)) {
                    settings.save(mode)
                    main.enqueue(redirect(plain))
                    val blocked = runCatching { streams.getStreamsForPlayback(origin.toString(), settings.preferences) }.exceptionOrNull()
                    assertEquals(MediaRedirectStop.DOWNGRADE, (blocked as MediaRedirectFailure).reason)
                    assertEquals(1, http.requestCount)
                }
                http.enqueue(redirect(secure))
                cdn.enqueue(MockResponse().setBody("{\"streams\":[]}"))
                assertEquals(200, streams.getStreamsForPlayback(plain.toString(), settings.preferences).code())
            } } }
        }
    }

    @Test fun cachedResponseFromOldDirectoryNeverReachesTheManagedClient() {
        val tls = localTls()
        tls.https().use { server ->
            val target = url(server)
            val old = Cache(File(tmp.root, "http_cache"), 1024 * 1024)
            old.use { cache ->
                val warmer = tls.client().cache(cache).build()
                server.enqueue(MockResponse().setHeader("Cache-Control", "public, max-age=600").setBody("old cache"))
                warmer.newCall(Request.Builder().url(target).build()).execute().use { assertEquals("old cache", it.body.string()) }
                warmer.newCall(Request.Builder().url(target).build()).execute().use { assertEquals("old cache", it.body.string()) }
                assertEquals(1, server.requestCount)
            }
            installManagedCloudstreamHttp(tmp.root, CookieJar.NO_COOKIES, fixtureClient())
            assertThrows(SSLHandshakeException::class.java) { runBlocking { app.get(target.toString(), cacheTime = 5) } }
            assertEquals(1, server.requestCount)
            assertEquals(true, File(tmp.root, "http_cache").exists())
        }
    }

    private fun assertRangeOnly(server: MockWebServer, path: String) {
        val received = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals(path, received.path)
        assertEquals("bytes=12-", received.getHeader("Range"))
        for (name in listOf("Authorization", "Cookie", "X-Media-Key")) assertNull(received.getHeader(name))
    }

    private fun redirect(url: HttpUrl) = MockResponse().setResponseCode(302).setHeader("Location", url.toString())

    private fun url(server: MockWebServer, hostname: String = "127.0.0.1") =
        server.url("/start").newBuilder().host(hostname).build()

    private val loopback = InetAddress.getByName("127.0.0.1")

    private fun fixtureClient() = OkHttpClient.Builder()
        .dns { listOf(loopback) }
        .proxy(Proxy.NO_PROXY)
        .retryOnConnectionFailure(false)

    private fun localTls(): FixtureTls {
        val file = File(tmp.root, "tls-fixture.p12")
        val keytool = File(System.getProperty("java.home"), "bin/keytool")
        val process = ProcessBuilder(
            keytool.absolutePath, "-genkeypair", "-alias", "fixture", "-keystore", file.absolutePath,
            "-storetype", "PKCS12", "-storepass", "test-only", "-keyalg", "EC",
            "-dname", "CN=localhost", "-ext", "SAN=dns:localhost,ip:127.0.0.1", "-validity", "2",
        ).redirectErrorStream(true).start()
        check(process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0) { "TLS fixture generation failed" }
        return FixtureTls(file)
    }

    private inner class FixtureTls(file: File) {
        private val password = "test-only".toCharArray()
        private val keyStore = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, password) } }
        private val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore)
        }.trustManagers.filterIsInstance<X509TrustManager>().single()
        private val ssl = SSLContext.getInstance("TLS").apply {
            val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStore, password) }
            init(keys.keyManagers, null, null)
        }

        fun https() = MockWebServer().apply {
            useHttps(ssl.socketFactory, false)
            start(loopback, 0)
        }

        fun client(): OkHttpClient.Builder {
            val clientSsl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
            return fixtureClient().sslSocketFactory(clientSsl.socketFactory, trust)
        }
    }
}
