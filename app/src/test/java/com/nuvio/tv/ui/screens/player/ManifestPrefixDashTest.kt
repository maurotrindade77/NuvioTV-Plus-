package com.nuvio.tv.ui.screens.player

import android.net.Uri
import android.util.Pair
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.dash.manifest.Period
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ManifestPrefixDashTest {
    @Test
    fun `the packaged DASH parser accepts a fragmented detector fixture with XML instructions`() {
        val uri = mockk<Uri> { every { this@mockk.toString() } returns "https://fixture.example/load" }
        val preamble = "<?xml version=\"1.0\"?>\n<!-- site -->\n<?fixture mode=\"a>b\"?>\n"
        val root = """<MPD xmlns="urn:mpeg:dash:schema:mpd:2011" mediaPresentationDuration="PT1S">
            <Period id="sample" start="PT0S" duration="PT1S"/></MPD>"""
        mockkStatic(Pair::class)
        try {
            every { Pair.create<Any, Any>(any(), any()) } answers {
                // android.util.Pair is a stub on the JVM. Run the real Media3 parser and XML reader.
                Pair<Any, Any>(null, null).apply {
                    Pair::class.java.getField("first").set(this, firstArg<Period>())
                    Pair::class.java.getField("second").set(this, secondArg<Long>())
                }
            }
            val manifests = listOf(
                "",
                "<!DOCTYPE MPD>\n",
                "<!DOCTYPE MPD [<!-- local declaration --><!ENTITY local \"xy\">]>\n"
            ).map { "$preamble$it$root" }
            manifests.forEach { assertEquals(1, DashManifestParser().parse(uri, it.byteInputStream()).periodCount) }
            // The JVM XML reader ends this subset early. The detector must scan the
            // full comment and quoted value to find the root regardless of that limit.
            val detectorOnly = "$preamble<!DOCTYPE MPD [<!-- ]> --><!ENTITY local \"x>y\">]>\n$root"
            (manifests + detectorOnly).forEach { manifest ->
                val body = manifest.byteInputStream()
                assertEquals(MimeTypes.APPLICATION_MPD, ManifestPrefix().probeMimeType { bytes, offset, length ->
                    body.read(bytes, offset, minOf(1, length))
                })
            }
        } finally {
            unmockkStatic(Pair::class)
        }
    }

    @Test
    fun `a long incomplete XML preamble consumes only the probe budget`() {
        val body = ("<?fixture " + "x".repeat(1024) + "?><MPD />").byteInputStream()
        val prefix = ManifestPrefix()
        assertNull(prefix.probeMimeType(body::read))
        assertEquals(512, prefix.size)
        for (notDash in listOf(
            "<html><mpd /></html>",
            "{\"value\":\"<MPD/>\"}",
            "<!DOCTYPE MPD SYSTEM \"https://fixture.invalid/external.dtd\"><MPD/>",
            "<!DOCTYPE MPD [<!ENTITY ext SYSTEM 'https://fixture.invalid/external.dtd'>]><MPD/>",
            "<!DOCTYPE MPD [<!ENTITY fixture '<MPD/>'>",
        )) {
            assertNull(ManifestPrefix().probeMimeType(notDash.byteInputStream()::read))
        }
        val hls = "\uFEFF \t#EXTM3U\r\n#EXT-X-TARGETDURATION:4\r\n".byteInputStream()
        assertEquals(MimeTypes.APPLICATION_M3U8, ManifestPrefix().probeMimeType { bytes, offset, length ->
            hls.read(bytes, offset, minOf(1, length))
        })
    }
}
