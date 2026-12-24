package com.nuvio.tv.ui.screens.player

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import com.nuvio.tv.core.network.followPlaybackRedirects
import com.nuvio.tv.domain.repository.AddonSourceRenewal
import io.mockk.*
import java.net.InetAddress
import java.net.Proxy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

/** Real loopback redirects and playlist parsing. The player, resolver and Android
 * connectivity are doubles. The clock models the recorded reserve, not device speed. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistReplayTest {
    @Test fun replay() = runTest {
        val fixture = PlaybackRedirectTest()
        fixture.installUriFixture()
        mockkStatic(SystemClock::class)
        try {
            every { SystemClock.elapsedRealtime() } answers { testScheduler.currentTime }
            PlaybackSourceRenewalControllerTest().withMocks {
                MockWebServer().use { server ->
                    val address = server.url("/source.m3u8").newBuilder().host("media.fixture.invalid").build()
                    val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
                        .dns { listOf(InetAddress.getByName("127.0.0.1")) }.followPlaybackRedirects().build()
                    val request = Request.Builder().url(address).build()
                    fun fetch(seq: Long?): HlsManifest? {
                        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location","/live"))
                        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location","/media.m3u8"))
                        val result = MockResponse().setResponseCode(if (seq == null) 404 else 200)
                        if (seq != null) result.setBody(buildString {
                            append("#EXTM3U\n#EXT-X-TARGETDURATION:15\n#EXT-X-MEDIA-SEQUENCE:$seq\n")
                            repeat(10) { append("#EXTINF:15.0,\n/segment-${seq + it}.ts\n") }
                        })
                        server.enqueue(result)
                        return client.newCall(request).execute().use { response ->
                            assertEquals(if (seq == null) 404 else 200, response.code)
                            assertEquals("/media.m3u8", response.request.url.encodedPath)
                            if (seq == null) return@use null
                            val url = response.request.url.toString()
                            val list = HlsPlaylistParser().parse(Uri.parse(url), response.body.byteStream()) as HlsMediaPlaylist
                            assertEquals(150_000_000L, list.durationUs)
                            HlsManifest::class.java.declaredConstructors.single().apply { isAccessible = true }
                                .newInstance(HlsMultivariantPlaylist.createSingleVariantMultivariantPlaylist(url), list) as HlsManifest
                        }
                    }
                    val applied = checkNotNull(fetch(1318))
                    val advanced = checkNotNull(fetch(1319))
                    for (case in listOf("advance","exit","pause","replace","network","manualDelay","retryHeader",
                        "rejectedLookup","changedAfter","lateReply","noMatch","sameSource")) {
                        assertNull(fetch(null))
                        val h = PlaybackSourceRenewalControllerTest.Harness(this)
                        val c = h.controller
                        val p = mockk<ExoPlayer>(relaxed = true)
                        val first = mockk<Network>()
                        val second = mockk<Network>()
                        val cm = mockk<ConnectivityManager>()
                        var active = first
                        every { h.context.getSystemService(ConnectivityManager::class.java) } returns cm
                        every { cm.activeNetwork } answers { active }
                        every { cm.getNetworkCapabilities(any()) } returns mockk<NetworkCapabilities> {
                            every { hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } returns true
                        }
                        every { c.currentStreamUrl } returns address.toString()
                        every { c._exoPlayer } returns p
                        every { c.hasRenderedFirstFrame } returns true
                        every { p.currentManifest } returns applied
                        every { p.isPlaying } returns true
                        every { p.totalBufferedDuration } returns 9000L
                        val session = c.playbackRecoverySession
                        session.continuity.observeWindow(1L, true, true, true, 150000)
                        session.userLiveDelay = case == "manualDelay"
                        val headers = if (case == "retryHeader") mapOf("Retry-After" to listOf("80")) else emptyMap()
                        val error = InvalidResponseCodeException(404, "Fixture", null, headers,
                            DataSpec(Uri.parse(address.toString())), byteArrayOf())
                        val alt = h.next.copy(name = "03", url = "https://fixtures.invalid/alternate")
                        var calls = 0
                        coEvery { h.repo.renewRejectedSource(any()) } coAnswers {
                            calls++
                            if (case == "lateReply") delay(10_000)
                            if (case == "rejectedLookup") AddonSourceRenewal(httpStatus = 429, retryAfterMs = 80_000)
                            else AddonSourceRenewal(if (case == "noMatch") listOf(alt) else listOf(h.next,alt),
                                200, networkResponse = true)
                        }
                        val start = testScheduler.currentTime
                        c.onLivePlaylistRejected(error, applied.mediaPlaylist.baseUri, 38207)
                        advanceTimeBy(19000)
                        when (case) {
                            "advance" -> c.onAppliedLivePlaylist(advanced)
                            "exit" -> c.cancelPlaybackSourceRenewal()
                            "pause" -> { c.newPlaybackCommand(); every { c.userPausedManually } returns true }
                            "replace" -> c.newPlaybackCommand(replace = true)
                            "network" -> active = second
                        }
                        advanceTimeBy(19174)
                        runCurrent()
                        assertTrue(h.switches.isEmpty())
                        verify(exactly = 0) { p.stop() }
                        verify(exactly = 0) { p.prepare() }
                        val fatal = case in listOf("rejectedLookup","changedAfter","lateReply","noMatch","sameSource")
                        assertEquals(case, if (fatal) 1 else 0, calls)
                        if (fatal) {
                            if (case == "changedAfter") active = second
                            val ex = mockk<PlaybackException> { every { cause } returns null }
                            assertTrue(c.handleNetworkPlaybackFailure(ex, "fixture", 0, true, false, error,
                                RejectedMediaResource.MANIFEST))
                            runCurrent()
                            assertEquals(case, if (case == "sameSource") 1 else 0, h.switches.size)
                            advanceTimeBy(3000)
                            runCurrent()
                            if (case == "rejectedLookup") {
                                assertTrue(session.serverWaitMs(testScheduler.currentTime) > 0)
                                verify(exactly = 0) { p.prepare() }
                                assertTrue(h.switches.isEmpty())
                            } else if (case == "changedAfter" || case == "noMatch") {
                                assertTrue(h.switches.isEmpty())
                                verify(exactly = 1) { p.prepare() }
                            } else assertEquals(listOf(h.next), h.switches.map { it.first })
                            assertEquals(1, calls)
                        }
                        println("scenario=$case lookups=$calls switches=${h.switches.size} virtualMs=${testScheduler.currentTime - start}")
                        c.cancelPlaybackSourceRenewal()
                    }
                    assertEquals(42, server.requestCount)
                }
            }
        } finally {
            unmockkStatic(SystemClock::class)
            fixture.removeUriFixture()
        }
    }
}
