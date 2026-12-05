package com.nuvio.tv.ui.screens.player

import androidx.media3.common.MimeTypes
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ManifestPrefixDashTest {
    @Test
    fun acceptsDashPreamblesWithSingleByteReads() {
        val preambles = listOf(
            "<?xml version=\"1.0\"?><!-- comment --><?fixture value?>",
            "<!DOCTYPE MPD SYSTEM \"fixture>name.dtd\">",
            "<!DOCTYPE MPD [<!-- ]> --><!ENTITY local \"x>y\">]><?fixture value?>"
        )
        for (preamble in preambles) {
            assertEquals(MimeTypes.APPLICATION_MPD, probe("$preamble<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\"/>"))
        }
    }

    @Test
    fun requiresRootEvidenceWithinTheBoundedPrefix() {
        for (candidate in listOf(
            "<?fixture value",
            "<!DOCTYPE MPD [<!ENTITY fixture '<MPD/>'>",
            "<MPD",
            "<MPDunknown/>",
            "<html><!-- <MPD/> --></html>",
            "{\"value\":\"<MPD/>\"}",
            "fixture <MPD/>",
            "<!--" + "x".repeat(510) + "--><MPD/>"
        )) {
            assertNull(candidate, probe(candidate))
        }
    }

    @Test
    fun preservesBomAndFragmentedHlsRecognition() {
        assertEquals(MimeTypes.APPLICATION_M3U8, probe("\uFEFF \t#EXTM3U\r\n"))
    }

    private fun probe(value: String): String? {
        val input = ByteArrayInputStream(value.toByteArray())
        return ManifestPrefix().probeMimeType { buffer, offset, count ->
            input.read(buffer, offset, minOf(1, count))
        }
    }
}
