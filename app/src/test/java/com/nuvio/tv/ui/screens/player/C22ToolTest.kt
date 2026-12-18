package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.local.*
import org.junit.Assert.*
import org.junit.Test

class C22ToolTest {
    @Test fun noShortcutsByDefaultAndNoConflictingAssignments() {
        val defaults = PlayerToolsOptions()
        for (code in 0..300) assertNull(defaults.shortcut(code,false))
        val key = Shortcut(OptionalButton.BLUE)
        assertFalse(defaults.copy(mark=key,stats=key).valid())
        val map = defaults.copy(mark=key,stats=key.copy(hold=true))
        assertTrue(map.valid())
        assertEquals(PlayerTool.MARK,map.shortcut(key.button.code,false))
        assertEquals(PlayerTool.STATS,map.shortcut(key.button.code,true))
        for (code in listOf(4,19,20,21,22,23,85,126,127)) assertNull(map.shortcut(code,true))
        assertFalse(map.copy(hidden=setOf(PlayerTool.STATS)).visible().contains(PlayerTool.STATS))
        assertEquals(PlayerTool.MARK,map.move(PlayerTool.MARK).order[1])
        assertEquals(PlayerTool.SPEED,defaults.order.first())
    }
}
