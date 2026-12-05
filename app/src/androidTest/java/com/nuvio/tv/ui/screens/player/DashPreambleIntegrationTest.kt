package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class DashPreambleIntegrationTest {
    @Test
    fun completeDashManifestsAreAcceptedByParserAndPrefixProbe() {
        val finalUri = Uri.parse("https://edge.example/video/stream?signature=fixture")
        val mpd = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" mediaPresentationDuration="PT4S">
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <Representation id="fixture" bandwidth="128000">
                    <BaseURL>media.mp4</BaseURL>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val declaration = "<?xml version=\"1.0\"?>"
        for (preamble in listOf(
            "$declaration<!-- comment --><?fixture value?>",
            "$declaration<!DOCTYPE MPD SYSTEM \"fixture>name.dtd\">",
            "$declaration<!DOCTYPE MPD [<!-- ]> --><!ENTITY local \"x>y\">]><?fixture value?>"
        )) {
            val bytes = "$preamble$mpd".toByteArray()
            val parsed = DashManifestParser().parse(finalUri, ByteArrayInputStream(bytes))
            assertEquals(1, parsed.periodCount)
            val representation = parsed.getPeriod(0).adaptationSets.single().representations.single()
            assertEquals("https://edge.example/video/media.mp4", representation.baseUrls.single().url)

            val prefix = ByteArrayInputStream(bytes)
            val mime = ManifestPrefix().probeMimeType { buffer, offset, count ->
                prefix.read(buffer, offset, minOf(count, 3))
            }
            assertEquals(MimeTypes.APPLICATION_MPD, mime)
        }
    }
}
