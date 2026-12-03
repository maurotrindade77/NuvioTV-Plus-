package com.nuvio.tv.ui.util

import java.util.Locale
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.assertEquals

class HeroRuntimeLocaleTest {
    private val previousLocale = Locale.getDefault()
    @Before fun selectLocale() = Locale.setDefault(Locale.US)
    @After fun restoreLocale() = Locale.setDefault(previousLocale)

    @Test
    fun `formats hours and minutes`() {
        assertEquals("2h 5m", formatHeroRuntime("125"))
        assertEquals("1h 30m", formatHeroRuntime("90 min"))
        assertEquals("45m", formatHeroRuntime("45"))
    }

    @Test
    fun `drops the minute part when a runtime is whole hours`() {
        assertEquals("2h", formatHeroRuntime("120"))
    }

}
