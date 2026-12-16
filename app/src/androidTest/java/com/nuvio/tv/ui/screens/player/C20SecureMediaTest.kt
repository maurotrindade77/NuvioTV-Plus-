@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.nuvio.tv.ui.screens.player

import android.view.SurfaceView
import androidx.test.core.app.ActivityScenario
import com.nuvio.tv.debug.TclPlaybackFixtureActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.data.local.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.security.*
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.*

/** Ephemeral server certificate and trust store restricted to this test client. */
class C20SecureMediaTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private fun bytes(file: String) = inst.context.assets.open("c20/$file").use { it.readBytes() }
    private fun secureServer(server: MockWebServer): OkHttpClient {
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(bytes("cert.der").inputStream())
        val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(bytes("key.der")))
        val pwd = CharArray(0)
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null)
            setKeyEntry("server", key, pwd, arrayOf(cert))
            setCertificateEntry("root", cert)
        }
        val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store,pwd) }
        val tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
        val trust = tm.trustManagers.filterIsInstance<X509TrustManager>().single()
        server.useHttps(SSLContext.getInstance("TLS").apply { init(km.keyManagers,null,null) }.socketFactory,false)
        val ssl = SSLContext.getInstance("TLS").apply { init(null,arrayOf(trust),null) }
        server.start()
        return OkHttpClient.Builder().sslSocketFactory(ssl.socketFactory,trust).build()
    }

    @Test fun verifiedHttpsDashAndSubtitles() {
        MockWebServer().use { server ->
            val client = secureServer(server)
            val visit = UsageVisit("test","Test",System.currentTimeMillis())
            val listener = PlaybackUsageListener(visit) { true }
            val factory = OkHttpDataSource.Factory(client).setTransferListener(listener)
            val files = checkNotNull(inst.context.assets.list("c20")).filter { !it.endsWith(".der") }.associateWith(::bytes)
            val requested = ConcurrentLinkedQueue<String>()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val name = request.requestUrl!!.pathSegments.last()
                    if (name == "cut") return MockResponse().setBody("x".repeat(8192))
                        .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
                    if (name == "ok") return MockResponse().setBody("WEBVTT\n\n")
                    val body = files[name] ?: return MockResponse().setResponseCode(404)
                    requested.add(name)
                    return MockResponse().setHeader("Content-Type",if (name.endsWith("mpd")) "application/dash+xml" else "video/mp4")
                        .setBody(Buffer().write(body))
                }
            }
            val url = server.url("/test.mpd").toString()
            val finished = CountDownLatch(1)
            val error = AtomicReference<PlaybackException>()
            lateinit var player: ExoPlayer
            val activity = ActivityScenario.launch(TclPlaybackFixtureActivity::class.java)
            var rendered = false
            activity.onActivity { host ->
                val surface = SurfaceView(host)
                host.setContentView(surface)
                player = ExoPlayer.Builder(inst.targetContext).build()
                player.setVideoSurfaceView(surface)
                player.addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() { rendered = true }
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_ENDED) finished.countDown()
                    }
                    override fun onPlayerError(e: PlaybackException) { error.set(e); finished.countDown() }
                })
                player.setMediaSource(DashMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(url)))
                player.prepare()
                player.play()
            }
            try {
                assertTrue(finished.await(35,TimeUnit.SECONDS))
                assertNull(error.get())
                assertTrue(rendered)
            } finally {
                inst.runOnMainSync { player.release() }
                activity.close()
            }
            val received = visit.snapshot(1).item.bytes
            assertTrue(requested.contains("test.mpd") && requested.any { it.endsWith(".m4s") })
            assertEquals(requested.sumOf { files.getValue(it).size.toLong() },received)
            fun subtitle(name: String) = client.newCall(Request.Builder().url(server.url("/$name")).build()).execute().use {
                readSubtitleBody(it, listener)
            }
            assertEquals(8, subtitle("ok").size)
            assertTrue(runCatching { subtitle("cut") }.isFailure)
            val item = visit.snapshot(2).item
            assertEquals(received+8,item.bytes)
            assertEquals(UsageReason.SUBTITLE,item.reason)
            assertNull(item.mbps)
            android.util.Log.i("C18Lab","verifiedDash bodies=${requested.size} bytes=$received subtitle=8 incomplete=true")
        }
    }
}
