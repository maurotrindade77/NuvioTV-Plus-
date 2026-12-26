package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.nuvio.tv.core.network.AppDns
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.NuvioApplication
import kotlinx.coroutines.runBlocking
import org.junit.Test
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import com.nuvio.tv.data.local.*

/** Selected only by the lab's post-reboot am instrument command. */
class C38UpgradeListener : org.junit.runner.notification.RunListener() {
    init { Log.i("C38Boot", "LISTENER") }

    override fun testStarted(description: org.junit.runner.Description) {
        Log.i("C38Boot", "TEST")
    }
}

/** Schema 2 to schema 2 instrumentation. No RunListener writes a preference on this path. */
class C20UpgradeFixture {
    @Test fun preserveInstallation() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val args = InstrumentationRegistry.getArguments()
        val phase = args.getString("phase")
        check(phase in setOf("seed","update","reopen","restart"))
        val requested = PlaybackHttpMode.valueOf(checkNotNull(args.getString("http")))
        val enabled = args.getString("state").toBoolean()
        val preferences = context.getSharedPreferences("playback_meter",0)
        val m = (context.applicationContext as NuvioApplication).profileStores.get().usageMeter
        val owner = "1:fixture:fixture"
        val code = context.packageManager.getPackageInfo(context.packageName,0).longVersionCode
        fun waitFor(predicate: () -> Boolean) {
            val end = SystemClock.elapsedRealtime()+8000
            while (!predicate()) {
                check(SystemClock.elapsedRealtime()<end)
                Thread.sleep(20)
            }
        }
        fun report() = checkNotNull(runBlocking { m.read(owner) })
        val stores = (context.applicationContext as NuvioApplication).profileStores.get()
        val http = DeviceLocalPlayerPreferences(context).playbackHttpMode
        val mode = runBlocking { http.awaitPolicy() }
        val saved = context.getSharedPreferences("upgrade_fixture",0)
        val dns = context.getSharedPreferences("app_network",0)
        val info = context.packageManager.getPackageInfo(context.packageName,android.content.pm.PackageManager.GET_PERMISSIONS)
        val permissions = checkNotNull(info.requestedPermissions).mapIndexed { i, name ->
            name + "=" + (checkNotNull(info.requestedPermissionsFlags)[i] and android.content.pm.PackageInfo.REQUESTED_PERMISSION_GRANTED)
        }.sorted().joinToString(",")
        check(permissions.isNotEmpty())
        if (phase=="seed") {
            check(saved.edit().putString("permissions",permissions).putLong("created",System.currentTimeMillis()).commit())
            check(dns.edit().putBoolean("cloudflare_doh",enabled).commit())
        } else {
            check(saved.getString("permissions",null)==permissions)
            check(dns.getBoolean("cloudflare_doh",!enabled)==enabled)
            check(AppDns.activeCloudflare==enabled)
        }
        val created = saved.getLong("created",0)
        check(created > 0)
        if (phase == "seed") {
            http.save(requested)
            waitFor { http.state.value.policy?.mode == requested }
        } else check(mode.mode == requested)
        runBlocking {
            for (pid in 1..3) {
                val user = LiveSession().scope(pid)
                val account = liveOrigin("synthetic-$pid")
                val binding = LiveScope(pid,account,liveOrigin("binding-$pid"),0)
                val live = stores.get(pid,LiveTvLists.FEATURE)
                val origin = liveOrigin("shared-fixture")
                val channel = LiveChannel(origin,"tv","channel-$pid","Station $pid","Fixture",liveTime())
                val buffer = intPreferencesKey("min_buffer_ms")
                val settings = stores.get(pid,"player_settings")
                val options = PlayerToolsOptions(mark=Shortcut(OptionalButton.entries[pid]),stats=Shortcut(OptionalButton.F2,true))
                val journal = ToolHistory(incidents=listOf(TvIncident("fixture-$pid",created,"test",false,
                    listOf(IncidentLine(23,"PAUSE",1)))))
                val prefs = listOf(
                    Triple("tv_tools","controls_"+binding.binding,Json.encodeToString(options)),
                    Triple("tv_tools","journal_"+binding.binding,Json.encodeToString(journal)),
                    Triple("player_settings","preferred_audio_language",listOf("pt-BR","en","fr")[pid-1]),
                    Triple("addon_preferences","installed_addon_urls_ordered",Json.encodeToString(
                        listOf("https://shared.invalid/manifest.json","https://p$pid.invalid/manifest.json"))),
                    Triple(WATCH_PROGRESS_RECENT_FEATURE,"watch_progress_map",com.google.gson.Gson().toJson(
                        mapOf("fixture-$pid" to com.nuvio.tv.domain.model.WatchProgress("fixture-$pid","movie",
                            "Synthetic $pid",null,null,null,"fixture-$pid",null,null,null,90000L+pid,
                            900000L,1700000000000L+pid))))
                )
                if (phase == "seed") {
                    settings.edit { it[buffer]=30000+pid*1000 }
                    live.edit { p -> check(LiveLocal.edit(p,binding,liveTime()) { it.toggle(channel).watched(channel) }) }
                    for ((feature,k,v) in prefs) stores.get(pid,feature).edit { it[stringPreferencesKey(k)]=v }
                }
                check(settings.data.first()[buffer] == 30000+pid*1000)
                val data = live.data.first()
                check(LiveLocal.read(data,user,liveTime()).lists.favorites.isEmpty())
                val lists = LiveLocal.read(data,binding,liveTime()).lists
                check(lists.favorites.single().id == channel.id && lists.recent.single().id == channel.id)
                for ((feature,k,v) in prefs) check(stores.get(pid,feature).data.first()[stringPreferencesKey(k)] == v)
            }
        }
        Log.i("C18Lab","migration profiles=3 shared=1 recent=3 favorites=3 resume=3 http=$requested isolated=3 dns=$enabled permissions=ok buffer=3 controls=3 journal=3")
        if (phase == "seed") {
            check(code==1122L && !preferences.contains("enabled"))
            waitFor { m.enabled.value }
            val hidden = checkNotNull(m.begin("hidden","Hidden"))
            hidden.receive(600,System.currentTimeMillis())
            hidden.playing(true,false,SystemClock.elapsedRealtime())
            m.checkpoint(hidden,true)
            waitFor { runBlocking { m.read("hidden") }?.items?.size==1 }
            m.clear("hidden",true)
            waitFor { runBlocking { m.read("hidden") }?.items?.isEmpty()==true }
            repeat(11) { i ->
                val visit = checkNotNull(m.begin(owner,"Title $i"))
                visit.receive(1000,System.currentTimeMillis())
                visit.playing(true,false,SystemClock.elapsedRealtime())
                Thread.sleep(20)
                m.checkpoint(visit,true)
            }
            waitFor { report().days.sumOf { it.bytes }==11000L && report().items.size==10 }
            val previous = m.version.value
            m.setEnabled(enabled)
            waitFor { m.version.value>previous && preferences.contains("enabled") &&
                preferences.getBoolean("enabled",!enabled)==enabled && m.enabled.value==enabled }
            check(context.getSharedPreferences("upgrade_fixture",0).edit().putBoolean("seed",true).commit())
        } else {
            check(code==1123L)
            check(context.getSharedPreferences("upgrade_fixture",0).getBoolean("seed",false))
            check(preferences.getBoolean("enabled",!enabled)==enabled)
            // Wait for the actual cold-start decision without writing any setting.
            waitFor { m.version.value > 0 }
            check(m.enabled.value==enabled && !m.unavailable.value)
            val data = report()
            check(data.items.size==10)
            check(data.days.sumOf { it.bytes }==11000L)
            if (phase=="reopen" && enabled) {
                val active = checkNotNull(m.begin("cold","Cold"))
                active.receive(1500,System.currentTimeMillis())
                active.playing(true,false,SystemClock.elapsedRealtime())
                m.checkpoint(active,true)
                waitFor { runBlocking { m.read("cold") }?.items?.singleOrNull()?.bytes==1500L }
            }
            if (!enabled) {
                val inactive = checkNotNull(m.begin(owner,"Paused"))
                inactive.receive(1500,System.currentTimeMillis())
                inactive.playing(true,false,SystemClock.elapsedRealtime())
                m.checkpoint(inactive,true)
                check(inactive.snapshot(SystemClock.elapsedRealtime()).item.bytes==0L)
            }
        }
        val hiddenReport = checkNotNull(runBlocking { m.read("hidden") })
        check(hiddenReport.items.isEmpty() && hiddenReport.days.sumOf { it.bytes } == 600L)
        val observed = report().items.map { checkNotNull(it.observedMs) }.sorted().joinToString(",")
        val store = context.getSharedPreferences("upgrade_fixture",0)
        if (phase=="seed") check(store.edit().putString("observed",observed).commit())
        check(observed == store.getString("observed",null))
        val file = java.io.File(context.noBackupFilesDir,"playback_usage.db")
        val schema = android.database.sqlite.SQLiteDatabase.openDatabase(file.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use { it.version }
        check(schema == 2)
        Log.i("C18Lab","upgrade=$phase schema=$schema code=$code persisted=$enabled actual=${m.enabled.value} count=${report().items.size} bytes=${report().days.sumOf { it.bytes }}")
    }
}
