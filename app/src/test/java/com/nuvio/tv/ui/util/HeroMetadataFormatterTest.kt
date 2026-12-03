package com.nuvio.tv.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeroMetadataFormatterTest {

    @Test
    fun `numeric inputs are forwarded to localized duration formatting`() {
        val minutes = mutableListOf<Int>()
        for (value in listOf("125", "90 min", "45", "120")) {
            assertEquals("localized", formatHeroRuntime(value) { minutes.add(it); "localized" })
        }
        assertEquals(listOf(125, 90, 45, 120), minutes)
    }

    /**
     * TMDB answers with 0, not null, for a title whose length it does not know yet. That used to
     * reach the screen as a literal "0m" beside the genre.
     */
    @Test
    fun `returns null for a zero runtime`() {
        assertNull(formatHeroRuntime("0"))
        assertNull(formatHeroRuntime("0 min"))
        assertNull(formatHeroRuntime("0h 0m"))
    }

    @Test
    fun `returns null for a missing runtime`() {
        assertNull(formatHeroRuntime(null))
        assertNull(formatHeroRuntime("   "))
    }

    @Test
    fun `passes through text it cannot read as minutes`() {
        assertEquals("unknown", formatHeroRuntime("unknown"))
    }
}
