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
        suspend fun <T> phase(name: String, action: suspend () -> T): T {
            android.util.Log.i("C18Lab","journal phase=$name")
            return try {
                withTimeout(8000) { action() }
            } catch (e: TimeoutCancellationException) {
                throw AssertionError("Timed out during journal phase $name", e)
            }
        }
        // Cold startup may invalidate a provisional guest generation. Acquire all
        // owners together after initialisation. Never switch owners during a write.
        val owners = phase("initial") {
            // A fresh, signed-out AVD begins with provisional guest generation zero.
            // AuthManager invalidates it when startup confirms the signed-out state.
            var session = factory.liveSessions.state.first { it.generation > 0 }
            check(session.account == "guest")
            while (!tools.allowed(session.scope(41))) {
                delay(30)
                val current = factory.liveSessions.state.value
                if (current != session) check(!tools.allowed(session.scope(41)))
                session = current
            }
            (41..43).map { session.scope(it) }
        }
        val first = owners.first()
        val stale = first.copy(generation=first.generation-1)
        check(!tools.allowed(stale) && tools.start(stale,"test",ToolStage.MEDIA)==null)
        check(!tools.recording(stale, false).await())
        val store = factory.get(first.profile,"tv_tools")
        val recordingKey = androidx.datastore.preferences.core.booleanPreferencesKey("record_"+first.binding)
        try {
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
            phase("persist") {
                tools.observe(first).first { it.second.incidents.size==1 && it.second.addons.size==1 }
            }
            for (other in owners.drop(1)) {
                check(tools.options(other).first()==PlayerToolsOptions())
                check(tools.observe(other).first().second==ToolHistory())
            }
            val log = com.nuvio.tv.ui.screens.settings.syntheticLog()
            val version = tools.revision
            val epoch = tools.logRevision
            phase("C28 log") {
                check(tools.saveLog(stale, log, version, epoch) == null)
                check(tools.saveLog(first, log, version, epoch)?.await() == true)
                check(tools.readLogs(first).single().end == null)
                check(tools.readLogs(owners.last()).isEmpty())
                check(tools.readLogs(stale).isEmpty())
                val end = log.copy(sequence = 2, end = "EXIT")
                check(tools.saveLog(first, end, version, epoch)?.await() == true)
                check(tools.saveLog(first, log, version, epoch)?.await() == false)
                check(tools.readLogs(first).single().end == "EXIT")
                check(!tools.clearLogs(stale).await())
                check(tools.clearLogs(first).await())
                check(tools.saveLog(first, end, version, epoch) == null)
                check(tools.readLogs(first).isEmpty())
                check(tools.observe(first).first().second.incidents.size == 1)
            }
            phase("pause") {
                val saved = tools.recording(first, false)
                check(!tools.allowed(first))
                check(saved.await())
                check(store.data.first()[recordingKey] == false)
                check(tools.saveLog(first, log, tools.revision, tools.logRevision) == null)
                tools.observe(first).first { !it.first }
                check(factory.liveSessions.state.value.scope(first.profile) == first)
            }
            check(tools.start(first,"test",ToolStage.MEDIA)==null)
            phase("clearIssues") {
                check(!tools.clear(stale, true).await())
                check(tools.clear(first, true).await())
                check(factory.liveSessions.state.value.scope(first.profile) == first)
                tools.observe(first).first { it.second.incidents.isEmpty() }
            }
            check(tools.observe(first).first().second.addons.single().outcome==ToolOutcome.EMPTY)
            phase("clearAddons") {
                check(!tools.clear(stale, false).await())
                check(tools.clear(first, false).await())
                check(factory.liveSessions.state.value.scope(first.profile) == first)
                tools.observe(first).first { it.second==ToolHistory() }
            }
            phase("resume") {
                check(tools.recording(first, true).await())
                check(store.data.first()[recordingKey] == true)
                while (!tools.allowed(first)) delay(20)
            }
            check(factory.usageMeter.enabled.value)
            check(factory.liveSessions.state.value.scope(41)==first)
            android.util.Log.i("C18Lab","journal phase=complete profiles=3 staleRejected=true")
        } finally {
            store.edit { it.clear() }
        }
        Unit
    }
}
