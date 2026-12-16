package com.nuvio.tv.ui.screens.player

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteFullException
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.data.local.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class C20PlaybackUsageAndroidTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = UUID.randomUUID().toString()
    private val file get() = File(app.noBackupFilesDir,name)
    private val now = System.currentTimeMillis()
    private fun eventually(block: () -> Boolean) {
        val end = SystemClock.elapsedRealtime()+12000
        while (!block()) {
            check(SystemClock.elapsedRealtime()<end) { "Writer timeout" }
            Thread.sleep(20)
        }
    }

    private fun legacy() {
        SQLiteDatabase.openOrCreateDatabase(file,null).use { db ->
            db.execSQL("CREATE TABLE coverage(owner TEXT PRIMARY KEY, since INTEGER, gap INTEGER)")
            db.execSQL("CREATE TABLE active(id TEXT PRIMARY KEY, lastBatch INTEGER)")
            db.execSQL("""CREATE TABLE ledger(owner TEXT, day TEXT, id TEXT, media INTEGER, failed INTEGER,
                partial INTEGER, PRIMARY KEY(owner,day,id))""")
            db.execSQL("""CREATE TABLE history(id TEXT UNIQUE, owner TEXT, started INTEGER, title TEXT,
                addon TEXT, live INTEGER, bytes INTEGER, played INTEGER, attempts INTEGER, partial INTEGER,
                measured INTEGER, position INTEGER PRIMARY KEY AUTOINCREMENT)""")
            for (owner in listOf("1:A:a","1:B:b","1:guest:guest")) {
                db.execSQL("INSERT INTO coverage VALUES(?,?,?)",arrayOf<Any>(owner,now-100000,owner=="1:A:a"))
                db.execSQL("INSERT INTO ledger VALUES(?,?,'',11000000000,7,?)",
                    arrayOf<Any>(owner,java.time.LocalDate.now().toString(),owner=="1:B:b"))
                for (n in 1..10) db.execSQL("INSERT INTO history VALUES(?,?,?,'Test','Lab',1,1000000000,100,3,0,1,NULL)",
                    arrayOf<Any>("$owner-$n",owner,now-100+n))
            }
            db.execSQL("INSERT INTO active VALUES('late',1)")
            db.execSQL("INSERT INTO ledger VALUES('1:A:a',?,'late',0,17,0)",arrayOf(java.time.LocalDate.now().toString()))
            db.version=1
        }
    }

    @Test fun migrationRollsBackAndReopensTwice() {
        legacy()
        val failure = runCatching {
            PlaybackUsageDb(app,name,migrationCheck={ throw SQLiteFullException("fixture") }).use { it.writableDatabase }
        }.exceptionOrNull()
        assertTrue(failure is SQLiteFullException)
        SQLiteDatabase.openOrCreateDatabase(file,null).use { db ->
            assertEquals(1,db.version)
            db.rawQuery("SELECT count(*) FROM history",null).use { it.moveToFirst(); assertEquals(30,it.getInt(0)) }
        }
        repeat(2) {
            PlaybackUsageDb(app,name,now={ now }).use { db ->
                assertEquals(2,db.writableDatabase.version)
                val a = db.report("1:A:a")
                val b = db.report("1:B:b")
                assertEquals(10,a.items.size)
                assertEquals("1:A:a-10",a.items.first().id)
                assertEquals(3,a.items.first().attempts)
                assertNull(a.items.first().mbps)
                assertEquals(11000000000L,a.days.single().bytes)
                assertEquals(7L,a.days.single().failed)
                assertEquals(17L,a.days.single().abandoned)
                assertEquals(UsageGap(now-100000,now,UsageReason.LEGACY),a.intervals.single())
                assertTrue(b.days.single().partial)
                assertTrue(b.intervals.isEmpty())
                assertEquals(10,db.report("1:guest:guest").items.size)
            }
        }
    }

    @Test fun concurrentNetworkAndSessionRate() {
        val visit = UsageVisit("test","A & B",now)
        visit.attempt("Lab",true)
        PlaybackUsageDb(app,name).use { db ->
            db.start(visit.snapshot(0))
            val threads = List(2) { Thread { repeat(6000) { visit.receive(1000,now) } }.apply { start() } }
            threads.forEach { it.join() }
            db.save(visit.snapshot(3000))
            val row = db.report("test").days.single()
            assertEquals(0L,row.failed)
            assertEquals(12000000L,row.pending)
            visit.playing(true,false,4000)
            db.save(visit.snapshot(12000,true),true)
        }
        PlaybackUsageDb(app,name).use { db ->
            val report = db.report("test")
            assertEquals(0L,report.days.single().pending)
            val item = report.items.single()
            assertEquals("A & B",item.title)
            assertEquals(12000000L,item.bytes)
            assertEquals(12000L,item.observedMs)
            assertEquals(8000L,item.played)
            assertEquals(8.0,item.mbps!!,0.0)
        }
    }

    @Test fun stableOrderAndHiddenVisit() {
        PlaybackUsageDb(app,name).use { db ->
            for (same in listOf(true,false)) {
                val owner = "scope-$same"
                val visits = List(11) { i ->
                    val at = if (same) now else now+i
                    UsageVisit(owner,"Test",at,"$owner-$i").apply {
                        receive(10,at)
                        playing(true,false,1)
                        db.start(snapshot(2))
                        if (i>0) db.save(snapshot(3,true),true)
                    }
                }
                val old = visits.first()
                old.receive(3,now)
                db.save(old.snapshot(5))
                assertEquals((10 downTo 1).map { "$owner-$it" },db.report(owner).items.map { it.id })
                db.clear(owner,true)
                old.receive(7,now)
                db.save(old.snapshot(6,true),true)
                assertTrue(db.report(owner).items.isEmpty())
                assertEquals(120L,db.report(owner).days.single().bytes)
            }
        }
    }

    @Test fun pauseSurvivesProcessAndEndsExactly() {
        PlaybackUsageDb(app,name,now={ now }).use { db ->
            db.start(UsageVisit("test","A",now-1000).snapshot(0))
            db.reconcile(false,now-200)
        }
        PlaybackUsageDb(app,name,now={ now }).use { db ->
            db.reconcile(false,now-100)
            assertEquals(Long.MAX_VALUE,db.report("test").intervals.single().end)
            db.reconcile(true,now)
            db.reconcile(false,now)
            db.reconcile(true,now)
            assertEquals(UsageGap(now-200,now,UsageReason.PAUSED),db.report("test").intervals.single())
        }
    }

    @Test fun titleErasureAndPausedColdStart() {
        val prefs = app.getSharedPreferences(name,0)
        check(prefs.edit().putBoolean("enabled",false).commit())
        val meter = PlaybackUsageMeter(app,databaseName=name,preferencesName=name)
        eventually { meter.ready.value }
        val v = checkNotNull(meter.begin("test","T"))
        v.receive(500,now)
        v.playing(true,true,SystemClock.elapsedRealtime())
        meter.checkpoint(v)
        assertEquals(0L,v.snapshot(SystemClock.elapsedRealtime()).item.bytes)
        assertEquals(0L,meter.transactions)
        meter.setEnabled(true)
        eventually { meter.enabled.value }
        v.receive(200,System.currentTimeMillis())
        meter.checkpoint(v)
        fun report() = runBlocking { meter.read("test") }
        eventually { report()?.items?.singleOrNull()?.bytes == 200L }
        assertNull(report()!!.items.single().mbps)
        meter.clear("test",true)
        eventually { report()?.items?.isEmpty()==true }
        v.receive(30,System.currentTimeMillis())
        meter.checkpoint(v,true)
        eventually { report()?.days?.sumOf { it.bytes }==230L }
        assertTrue(report()!!.items.isEmpty())
    }

    @Test fun coalescedPressureAndDiskRetry() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val fail = AtomicBoolean(true)
        val meter = PlaybackUsageMeter(app, databaseName=name, preferencesName=name, beforeWrite={
            if (fail.compareAndSet(true,false)) {
                entered.countDown()
                check(release.await(8,TimeUnit.SECONDS))
                throw SQLiteFullException("synthetic")
            }
        })
        eventually { meter.ready.value && meter.enabled.value }
        val visit = checkNotNull(meter.begin("a","Title"))
        check(entered.await(8,TimeUnit.SECONDS))
        visit.playing(true,true,SystemClock.elapsedRealtime())
        repeat(2048) {
            visit.receive(1,now)
            meter.checkpoint(visit)
        }
        meter.setEnabled(false)
        meter.checkpoint(visit,true)
        release.countDown()
        fun report() = runBlocking { meter.read("a") }
        eventually { !meter.enabled.value && report()?.items?.singleOrNull()?.bytes == 2048L }
        assertEquals(2048L,report()!!.days.single().bytes)
        assertTrue(meter.transactions in 1..3)
        android.util.Log.i("C18Lab","blocked=2048 recovered=2048 queueMs=${meter.maxDelay} writes=${meter.transactions}")
        meter.clear("a",false) { false }
        meter.setEnabled(true)
        eventually { meter.enabled.value }
        assertEquals(1,report()!!.items.size)
        meter.clear("a",false)
        eventually { report()?.since == null }
        meter.checkpoint(visit,true)
        assertTrue(report()!!.items.isEmpty())
    }
}
