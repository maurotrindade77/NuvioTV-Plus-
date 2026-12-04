package com.nuvio.tv.core.network

import java.net.InetAddress
import java.net.ProtocolException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class MediaOriginPolicyTest {
    private val mediaHeaders = mapOf(
        "Authorization" to "Bearer synthetic-token", "X-Media-Key" to "synthetic-key",
        "Referer" to "https://fixture.invalid/private", "User-Agent" to "fixture-player",
        "Range" to "bytes=4-"
    )

    @Test fun sameOriginRequiresMatchingSchemeHostAndEffectivePort() {
        val origin = "https://video.fixture.invalid/master.m3u8".toHttpUrl()
        assertEquals(true, origin.sameOrigin("https://VIDEO.fixture.invalid:443/part".toHttpUrl()))
        assertEquals(false, origin.sameOrigin("https://video.fixture.invalid:444/part".toHttpUrl()))
        assertEquals(false, origin.sameOrigin("http://video.fixture.invalid:443/part".toHttpUrl()))
        assertEquals(false, origin.sameOrigin("https://cdn.fixture.invalid/part".toHttpUrl()))
    }

    @Test fun sendsCredentialsOnlyToTheSourceAndKeepsRangeOnCdnRequests() {
        val tls = TlsFixture()
        tls.server().use { source -> tls.server().use { cdn ->
            source.enqueue(MockResponse().setResponseCode(302).setHeader("Location", tls.url(source, "/master.m3u8").toString()))
            source.enqueue(MockResponse().setBody("#EXTM3U\n" + tls.url(cdn, "/segment")))
            cdn.enqueue(MockResponse().setResponseCode(206).setBody("fixture"))
            val cookie = Cookie.Builder().name("session").value("synthetic").domain("127.0.0.1").build()
            val testJar = object : CookieJar {
                override fun loadForRequest(url: HttpUrl) = listOf(cookie)
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
            }
            val client = tls.client().validatedMediaRedirects()
                .bindMediaOrigin(tls.url(source, "/entry"), mediaHeaders, testJar).build()
            val segment = client.newCall(Request.Builder().url(tls.url(source, "/entry")).build()).execute().use {
                assertEquals(200, it.code)
                it.body!!.string().lineSequence().last()
            }
            client.newCall(Request.Builder().url(segment).header("Range", "bytes=105-").build()).execute().use {
                assertEquals(206, it.code)
            }
            repeat(2) {
                val received = source.takeRequest(2, TimeUnit.SECONDS)!!
                assertEquals("Bearer synthetic-token", received.getHeader("Authorization"))
                assertEquals("synthetic-key", received.getHeader("X-Media-Key"))
                assertEquals("session=synthetic", received.getHeader("Cookie"))
                assertNull(received.getHeader("Range"))
            }
            val received = cdn.takeRequest(2, TimeUnit.SECONDS)!!
            assertEquals("bytes=105-", received.getHeader("Range"))
            assertEquals("fixture-player", received.getHeader("User-Agent"))
            for (name in listOf("Authorization", "X-Media-Key", "Cookie", "Referer")) assertNull(received.getHeader(name))
        } }
    }

    @Test fun rejectsUnknownCertificatesAndBlocksRedirectAndDirectSegmentToCleartext() {
        val tls = TlsFixture()
        tls.server().use { source -> MockWebServer().use { cleartext ->
            cleartext.start(InetAddress.getByName("127.0.0.1"), 0)
            val origin = tls.url(source, "/master")
            val request = Request.Builder().url(origin).build()
            val production = OkHttpClient.Builder().validatedMediaRedirects().bindMediaOrigin(origin, mediaHeaders).build()
            assertThrows(SSLHandshakeException::class.java) { production.newCall(request).execute().close() }
            assertEquals(0, source.requestCount)
            source.enqueue(MockResponse().setResponseCode(302).setHeader("Location", cleartext.url("/segment").toString()))
            val client = tls.client().validatedMediaRedirects().bindMediaOrigin(origin, mediaHeaders).build()
            client.newCall(request).execute().use { assertEquals(302, it.code) }
            assertThrows(ProtocolException::class.java) {
                client.newCall(Request.Builder().url(cleartext.url("/segment")).build()).execute().close()
            }
            assertEquals(0, cleartext.requestCount)
        } }
    }

    private class TlsFixture {
        private val testPassword = "changeit".toCharArray()
        private val keyStore = KeyStore.getInstance("PKCS12").apply {
            requireNotNull(TlsFixture::class.java.getResourceAsStream("/subtitle-redirect-test.p12")).use { load(it, testPassword) }
        }
        private val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore)
        }.trustManagers.filterIsInstance<X509TrustManager>().single()
        private val serverSsl = SSLContext.getInstance("TLS").apply {
            val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStore, testPassword) }
            init(keys.keyManagers, null, null)
        }

        fun server() = MockWebServer().apply {
            useHttps(serverSsl.socketFactory, false)
            start(InetAddress.getByName("127.0.0.1"), 0)
        }

        fun url(server: MockWebServer, path: String) = server.url(path).newBuilder().host("127.0.0.1").build()

        fun client(): OkHttpClient.Builder {
            val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
            return OkHttpClient.Builder().sslSocketFactory(ssl.socketFactory, trust)
        }
    }
}
