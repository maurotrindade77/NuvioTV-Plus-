package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.PlayerPreference
import org.junit.Assert.*
import org.junit.Test

class C22SearchTest {
    @Test fun accentsAndVisibility() {
        assertEquals("diagnostico",searchKey(" Diagnóstico "))
        assertEquals("audio",searchKey("ÁUDIO"))
        val categories = setOf(SettingsCategory.PLAYBACK)
        val settings = PlayerSettings()
        assertFalse(SearchSetting.DNS.available(settings,categories))
        assertFalse(SearchSetting.AUDIO.available(settings.copy(playerPreference=PlayerPreference.EXTERNAL),categories))
        val diagnostics = SearchSetting.entries.filter { "diagnostico" in it.terms }
        assertEquals(listOf(SearchSetting.LIVE,SearchSetting.ATTEMPTS),diagnostics)
        assertTrue(SearchSetting.entries.none { it.available(settings,emptySet()) })
    }
}
