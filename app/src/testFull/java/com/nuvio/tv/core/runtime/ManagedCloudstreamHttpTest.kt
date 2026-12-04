package com.nuvio.tv.core.runtime

import com.lagradost.cloudstream3.app
import com.nuvio.tv.NuvioApplication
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
