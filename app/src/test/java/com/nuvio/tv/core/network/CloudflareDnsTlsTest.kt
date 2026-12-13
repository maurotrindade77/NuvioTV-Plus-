package com.nuvio.tv.core.network

import java.io.File
import java.net.InetAddress
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CloudflareDnsTlsTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun pinnedIpStillRequiresAValidChainAndTheCloudflareHostname() {
        val host = "cloudflare-dns.com"
        val loopback = "127.0.0.1"
        val request = byteArrayOf(1, 2)
        val response = "DNS wire".toByteArray()

        for (certificateHost in listOf(host, "other.example")) {
            val keys = certificate(certificateHost)
            val serverKeys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(keys, password)
            }
            val serverTls = SSLContext.getInstance("TLS").apply { init(serverKeys.keyManagers, null, null) }
            val trusts = KeyStore.getInstance("PKCS12").apply {
                load(null, null)
                setCertificateEntry("dns-test", keys.getCertificate("dns-test"))
            }
            val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                init(trusts)
            }.trustManagers.filterIsInstance<X509TrustManager>().single()
            val clientTls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
            val client = CloudflareDohTransport.bootstrapClient(
                loopback, OkHttpClient.Builder().sslSocketFactory(clientTls.socketFactory, trust)
                    .protocols(listOf(Protocol.HTTP_1_1))
            )
            assertEquals(loopback, client.dns.lookup(host).single().hostAddress)
            assertThrows(CloudflareDns.Unavailable::class.java) { client.dns.lookup(certificateHost + ".invalid") }

            MockWebServer().use { server ->
                server.useHttps(serverTls.socketFactory, false)
                server.start(InetAddress.getByName(loopback), 0)
                val url = server.url("/dns-query").newBuilder().host(host).build().toString()
                if (certificateHost == host) {
                    val defaultTrust = CloudflareDohTransport.bootstrapClient(loopback)
                    assertThrows(SSLHandshakeException::class.java) {
                        CloudflareDohTransport.executeDoh(defaultTrust, url, request, 2_000, DohCancellation())
                    }
                    server.enqueue(MockResponse().setHeader("Content-Type", "application/dns-message").setBody(response.decodeToString()))
                    assertArrayEquals(response, CloudflareDohTransport.executeDoh(client, url, request, 2_000, DohCancellation()).wire)
                    assertEquals(host + ":" + server.port, server.takeRequest(2, TimeUnit.SECONDS)?.getHeader("Host"))
                } else {
                    assertThrows(SSLPeerUnverifiedException::class.java) {
                        CloudflareDohTransport.executeDoh(client, url, request, 2_000, DohCancellation())
                    }
                }
                client.connectionPool.evictAll()
            }
        }
    }

    private fun certificate(hostname: String): KeyStore {
        val target = File(temporary.root, "$hostname.p12")
        val keytool = File(System.getProperty("java.home"), "bin/keytool")
        val process = ProcessBuilder(
            keytool.absolutePath, "-genkeypair", "-alias", "dns-test", "-keystore", target.absolutePath,
            "-storetype", "PKCS12", "-storepass", String(password), "-keyalg", "EC",
            "-dname", "CN=$hostname", "-ext", "SAN=dns:$hostname", "-validity", "2"
        ).redirectErrorStream(true).start()
        assertTrue("keytool timed out", process.waitFor(10, TimeUnit.SECONDS))
        assertEquals(process.inputStream.bufferedReader().readText(), 0, process.exitValue())
        return KeyStore.getInstance("PKCS12").apply {
            target.inputStream().use { load(it, password) }
        }
    }

    private val password = "test-only".toCharArray()
}
