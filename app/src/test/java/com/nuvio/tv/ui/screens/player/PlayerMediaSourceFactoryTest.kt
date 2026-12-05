package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Util
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class PlayerMediaSourceFactoryTest {

    @Test
    fun `RTSP and RTSP over TCP keep userinfo for the RTSP authenticator`() {
        for (scheme in listOf("rtsp", "rtspt")) {
            val url = "$scheme://fixture:p%40ss@camera.example:8554/live?channel=2"
            val headers = mapOf("User-Agent" to "fixture")
            val request = PlayerMediaSourceFactory.normalizePlaybackRequest(url, headers)
            assertEquals(url, request.url)
            assertEquals(headers, request.headers)
            val uri = mockk<Uri> { every { this@mockk.scheme } returns scheme }
            val mime = PlayerMediaSourceFactory.playbackMimeType(uri.scheme, "video/mp4")
            assertEquals(C.CONTENT_TYPE_RTSP, Util.inferContentTypeForUriAndMimeType(uri, mime))
        }
    }

    @Test
    fun `parallel Range leaves local documents to Media3 data sources`() {
        for (scheme in listOf(null, "file", "content", "asset", "udp", "rtsp")) {
            val uri = mockk<Uri> { every { this@mockk.scheme } returns scheme }
            assertFalse(PlayerMediaSourceFactory.shouldUseParallelHttpRanges(uri, null, enabled = true, nativeUsenet = false))
        }
    }

    @Test
    fun `parallel Range excludes SmoothStreaming from its progressive path`() {
        val uri = mockk<Uri> {
            every { scheme } returns "https"
            every { lastPathSegment } returns "entry"
        }
        assertFalse(PlayerMediaSourceFactory.shouldUseParallelHttpRanges(uri, MimeTypes.APPLICATION_SS, enabled = true, nativeUsenet = false))
    }

    @Test
    fun `HTTP byte ranges still serve progressive URLs and keep the native Usenet bridge separate`() {
        val uri = mockk<Uri> {
            every { scheme } returns "http"
            every { lastPathSegment } returns "stream"
            every { path } returns "/stream"
        }
        assertTrue(PlayerMediaSourceFactory.shouldUseParallelHttpRanges(uri, "video/mp4", enabled = true, nativeUsenet = false))
        assertFalse(PlayerMediaSourceFactory.shouldUseParallelHttpRanges(uri, "video/mp4", enabled = true, nativeUsenet = true))
        assertFalse(PlayerMediaSourceFactory.shouldUseParallelHttpRanges(uri, "video/mp4", enabled = false, nativeUsenet = false))
        assertFalse(PlayerMediaSourceFactory.shouldUseParallelHttpRanges(uri, MimeTypes.APPLICATION_MPD, enabled = true, nativeUsenet = false))
        assertFalse(PlayerMediaSourceFactory.shouldUseParallelHttpRanges(uri, MimeTypes.APPLICATION_M3U8, enabled = true, nativeUsenet = false))
    }

    @Test
    fun `media segment 404 with an alternative prefers another HLS track`() {
        assertTrue(
            shouldPreferAlternativeHlsTrack(
                responseCode = 404,
                dataType = C.DATA_TYPE_MEDIA,
                alternativeTrackAvailable = true
            )
        )
    }

    @Test
    fun `manifest errors and missing alternatives do not trigger rendition fallback`() {
        assertFalse(
            shouldPreferAlternativeHlsTrack(
                responseCode = 404,
                dataType = C.DATA_TYPE_MANIFEST,
                alternativeTrackAvailable = true
            )
        )
        assertFalse(
            shouldPreferAlternativeHlsTrack(
                responseCode = 404,
                dataType = C.DATA_TYPE_MEDIA,
                alternativeTrackAvailable = false
            )
        )
    }

    @Test
    fun `inferMimeType prefers response content type for manifest urls without extension`() {
        val mimeType = PlayerMediaSourceFactory.inferMimeType(
            url = "https://example.com/playback?id=42",
            filename = null,
            responseHeaders = mapOf("Content-Type" to "application/vnd.apple.mpegurl; charset=UTF-8")
        )

        assertEquals(MimeTypes.APPLICATION_M3U8, mimeType)
    }

    @Test
    fun `inferMimeType trusts declared hls type over a generic content type`() {
        val mimeType = PlayerMediaSourceFactory.inferMimeType(
            url = "https://example.com/m.php?v=abc",
            filename = null,
            responseHeaders = mapOf("Content-Type" to "text/html; charset=UTF-8"),
            declaredType = "hls"
        )

        assertEquals(MimeTypes.APPLICATION_M3U8, mimeType)
    }

    @Test
    fun `inferMimeType ignores declared types it does not know`() {
        val mimeType = PlayerMediaSourceFactory.inferMimeType(
            url = "https://example.com/video.mkv",
            filename = null,
            declaredType = "direct"
        )

        assertEquals(MimeTypes.VIDEO_MATROSKA, mimeType)
    }

    @Test
    fun `inferMimeType uses content disposition filename when content type is missing`() {
        val mimeType = PlayerMediaSourceFactory.inferMimeType(
            url = "https://example.com/download?id=42",
            filename = null,
            responseHeaders = mapOf("Content-Disposition" to "attachment; filename=manifest.mpd")
        )

        assertEquals(MimeTypes.APPLICATION_MPD, mimeType)
    }

    @Test
    fun `inferMimeType ignores generic playlist path without manifest evidence`() {
        val mimeType = PlayerMediaSourceFactory.inferMimeType(
            url = "https://example.com/api/playlist/stream",
            filename = null
        )

        assertNull(mimeType)
    }

    @Test
    fun `inferMimeType recognizes explicit format query values`() {
        val mimeType = PlayerMediaSourceFactory.inferMimeType(
            url = "https://example.com/playback?format=m3u8",
            filename = null
        )

        assertEquals(MimeTypes.APPLICATION_M3U8, mimeType)
    }

    @Test
    fun `inferMimeType recognizes percent encoded DASH MIME query values`() {
        for (key in listOf("format", "mime", "mime_type", "content_type", "type")) {
            val url = "https://example.com/playback?$key=application%2Fdash%2Bxml"
            assertEquals(
                url,
                MimeTypes.APPLICATION_MPD,
                PlayerMediaSourceFactory.inferMimeType(url = url, filename = null)
            )
        }
    }

    @Test
    fun `inferMimeType preserves literal MIME plus signs and tolerates invalid escapes`() {
        assertEquals(
            MimeTypes.APPLICATION_MPD,
            PlayerMediaSourceFactory.inferMimeType(
                url = "https://example.com/playback?mime=application/dash+xml",
                filename = null
            )
        )
        assertNull(
            PlayerMediaSourceFactory.inferMimeType(
                url = "https://example.com/playback?mime=%ZZ",
                filename = null
            )
        )
    }

    @Test
    fun `normalizeMimeType recognizes redirected matroska file responses`() {
        val mimeType = PlayerMediaSourceFactory.normalizeMimeType("video/x-matroska")

        assertEquals(MimeTypes.VIDEO_MATROSKA, mimeType)
    }

    @Test
    fun `inferMimeType uses filename star content disposition for octet stream responses`() {
        val mimeType = PlayerMediaSourceFactory.inferMimeType(
            url = "https://example.com/extract?id=42",
            filename = null,
            responseHeaders = mapOf(
                "Content-Type" to "application/octet-stream",
                "Content-Disposition" to "attachment; filename*=UTF-8''episode-04.mkv"
            )
        )

        assertEquals(MimeTypes.VIDEO_MATROSKA, mimeType)
    }

    @Test
    fun `inferMimeType prefers URL extension for adaptive formats even if headers specify different type`() {
        val mimeType = PlayerMediaSourceFactory.inferMimeType(
            url = "https://example.com/stream.m3u8",
            filename = null,
            responseHeaders = mapOf("Content-Type" to "video/mp4")
        )

        assertEquals(MimeTypes.APPLICATION_M3U8, mimeType)
    }

    @Test
    fun `inferMimeType prefers filename extension for adaptive formats even if headers specify different type`() {
        val mimeType = PlayerMediaSourceFactory.inferMimeType(
            url = "https://example.com/download?id=42",
            filename = "movie.mpd",
            responseHeaders = mapOf("Content-Type" to "video/mp4")
        )

        assertEquals(MimeTypes.APPLICATION_MPD, mimeType)
    }

    @Test
    fun `inferMimeType recognizes playlist endpoints with numeric or token ids as HLS`() {
        val urls = listOf(
            "https://example.com/playlist/759755?token=mock_token_123&expires=1788170323&h=1&lang=it",
            "https://example.com/playlist/123456",
            "https://example.com/playlist/a1b2c3d4e5f6?h=1",
            "https://example.com/hls/759755",
            "https://example.com/manifest/abc123456",
            "https://example.com/master/stream99",
            "https://example.com/live/stream.m3u",
            "https://example.com/playback?protocol=hls"
        )

        for (url in urls) {
            val mimeType = PlayerMediaSourceFactory.inferMimeType(
                url = url,
                filename = null
            )
            assertEquals("Expected HLS mimeType for $url", MimeTypes.APPLICATION_M3U8, mimeType)
        }
    }

    @Test
    fun `normalizePlaybackRequest converts URL userinfo to authorization header`() {
        val userInfo = "test-user:test-pass"
        val request = PlayerMediaSourceFactory.normalizePlaybackRequest(
            url = "https://" + userInfo + "@webdav.example.org/movies/title.mkv?download=1",
            headers = mapOf("Range" to "bytes=0-1")
        )

        assertEquals("https://webdav.example.org/movies/title.mkv?download=1", request.url)
        assertEquals(userInfo.basicAuthHeader(), request.headers["Authorization"])
        assertFalse(request.headers.containsKey("Range"))
    }

    @Test
    fun `normalizePlaybackRequest strips URL userinfo without replacing explicit authorization`() {
        val explicitAuth = "explicit:value".basicAuthHeader()
        val request = PlayerMediaSourceFactory.normalizePlaybackRequest(
            url = "https://" + "test-user:test-pass" + "@webdav.example.org/movies/title.mkv",
            headers = mapOf("Authorization" to explicitAuth)
        )

        assertEquals("https://webdav.example.org/movies/title.mkv", request.url)
        assertEquals(explicitAuth, request.headers["Authorization"])
    }

    @Test
    fun `normalizePlaybackRequest preserves encoded path query and fragment when stripping userinfo`() {
        val userInfo = "user:p@ss"
        val request = PlayerMediaSourceFactory.normalizePlaybackRequest(
            url = "https://" + userInfo.replace("@", "%40") + "@webdav.example.org/files/Show%2FSeason%201/Episode%2001.mkv?name=a%2Fb#frag%2Fment",
            headers = emptyMap()
        )

        assertEquals(
            "https://webdav.example.org/files/Show%2FSeason%201/Episode%2001.mkv?name=a%2Fb#frag%2Fment",
            request.url
        )
        assertEquals(userInfo.basicAuthHeader(), request.headers["Authorization"])
    }

    @Test
    fun `normalizePlaybackRequest strips userinfo containing a literal at sign`() {
        val userInfo = "user:p@ss"
        val request = PlayerMediaSourceFactory.normalizePlaybackRequest(
            url = "https://" + userInfo + "@webdav.example.org/files/title.mkv",
            headers = emptyMap()
        )

        assertEquals("https://webdav.example.org/files/title.mkv", request.url)
        assertEquals(userInfo.basicAuthHeader(), request.headers["Authorization"])
    }

    @Test
    fun `isLoopbackUrl returns true for engine and local proxy loopback streams`() {
        assertTrue(PlayerMediaSourceFactory.isLoopbackUrl("http://127.0.0.1:51234/stream/movie.mkv"))
        assertTrue(PlayerMediaSourceFactory.isLoopbackUrl("http://localhost:51234/stream/movie.mkv"))
        assertTrue(PlayerMediaSourceFactory.isLoopbackUrl("http://[::1]:51234/stream/movie.mkv"))
        assertTrue(PlayerMediaSourceFactory.isLoopbackUrl("http://127.0.0.1:8080/stream/video.mkv?token=abc"))
    }

    @Test
    fun `isLoopbackUrl returns false for external and non-loopback urls`() {
        assertFalse(PlayerMediaSourceFactory.isLoopbackUrl("https://debrid.example.com/stream/movie.mkv"))
        assertFalse(PlayerMediaSourceFactory.isLoopbackUrl("http://192.168.1.100:8091/stream?link=123"))
        assertFalse(PlayerMediaSourceFactory.isLoopbackUrl(""))
    }

    private fun String.basicAuthHeader(): String =
        "Basic " + Base64.getEncoder().encodeToString(toByteArray(Charsets.UTF_8))
}
