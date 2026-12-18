package com.nuvio.tv.ui.screens.player

import android.view.KeyEvent
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.NuvioApplication
import com.nuvio.tv.data.local.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Test

class C22LocalToolsTest {
    @Test fun shortcutsCommitOnceOnReleaseAndYieldToPanels() {
        val key = OptionalButton.GREEN
        val settings = PlayerToolsOptions(mark=Shortcut(key),stats=Shortcut(key,hold=true))
        val actions = mutableListOf<PlayerTool>()
        val buttons = ToolButtons()
        fun event(down: Boolean, ms: Long, repeat: Int = 0, blocked: Boolean = false, code: Int = key.code) =
            buttons.handle(settings,KeyEvent(100L,100L+ms,if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
                code,repeat),blocked) { actions.add(it) }
        check(event(true,0) && event(false,20))
        check(!event(false,22))
        check(event(true,0) && event(true,500,1) && event(true,600,2))
        check(actions == listOf(PlayerTool.MARK))
        check(event(false,android.view.ViewConfiguration.getLongPressTimeout()+1000L))
        check(event(true,0) && !event(false,20,blocked=true) && !event(false,30))
        for (code in listOf(KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) {
            check(!event(true,0,code=code) && !event(false,100,code=code))
        }
        check(actions == listOf(PlayerTool.MARK,PlayerTool.STATS))
    }
    @Test fun collectionAndClearingAreScoped() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NuvioApplication
        val factory = app.profileStores.get()
        val tools = factory.tvTools
        val owners = (41..43).map { factory.liveSessions.state.value.scope(it) }
        val first = owners.first()
        val store = factory.get(first.profile,"tv_tools")
        try {
            withTimeout(8000) { while (!tools.allowed(first)) delay(30) }
            val key = stringPreferencesKey("controls_"+first.binding)
            store.edit { it[key] = "invalid" }
            check(tools.options(first).first()==PlayerToolsOptions())
            val settings = PlayerToolsOptions(mark=Shortcut(OptionalButton.GREEN),dimWatched=true)
            tools.update(first,settings)
            check(tools.options(first).first()==settings)
            val observation = checkNotNull(tools.start(first,"test",ToolStage.SOURCES))
            observation(ToolOutcome.EMPTY)
            observation(ToolOutcome.OK)
            tools.save(first,TvIncident("one",System.currentTimeMillis(),"MARK",true,emptyList()),tools.revision)
            withTimeout(8000) {
                tools.observe(first).first { it.second.incidents.size==1 && it.second.addons.size==1 }
            }
            for (other in owners.drop(1)) {
                check(tools.options(other).first()==PlayerToolsOptions())
                check(tools.observe(other).first().second==ToolHistory())
            }
            tools.recording(first,false)
            withTimeout(8000) { tools.observe(first).first { !it.first } }
            check(tools.start(first,"test",ToolStage.MEDIA)==null)
            tools.clear(first,true)
            withTimeout(8000) { tools.observe(first).first { it.second.incidents.isEmpty() } }
            check(tools.observe(first).first().second.addons.single().outcome==ToolOutcome.EMPTY)
            tools.clear(first,false)
            withTimeout(8000) { tools.observe(first).first { it.second==ToolHistory() } }
            tools.recording(first,true)
            withTimeout(8000) { while (!tools.allowed(first)) delay(20) }
            check(factory.usageMeter.enabled.value)
        } finally {
            store.edit { it.clear() }
        }
        Unit
    }
}
