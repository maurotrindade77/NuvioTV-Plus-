package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.NuvioApplication
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Schema 2 to schema 2 instrumentation. No RunListener writes a preference on this path. */
class C20UpgradeFixture {
    @Test fun preserveInstallation() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val args = InstrumentationRegistry.getArguments()
        val phase = args.getString("phase")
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
        if (phase == "seed") {
            check(code==1105L && !preferences.contains("enabled"))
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
            check(code==1106L)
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
