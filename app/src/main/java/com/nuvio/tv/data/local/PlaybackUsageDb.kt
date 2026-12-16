package com.nuvio.tv.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import java.time.LocalDate

/** SQLiteOpenHelper wraps schema creation and upgrades in a transaction. */
internal class PlaybackUsageDb(context: Context, name: String = "playback_usage.db",
    private val now: () -> Long = System::currentTimeMillis,
    private val migrationCheck: () -> Unit = {},
) :
    SQLiteOpenHelper(context, java.io.File(context.noBackupFilesDir, name).absolutePath, null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE coverage(owner TEXT PRIMARY KEY, since INTEGER, gap INTEGER)")
        db.execSQL("CREATE TABLE active(id TEXT PRIMARY KEY, lastBatch INTEGER)")
        db.execSQL("""CREATE TABLE ledger(owner TEXT, day TEXT, id TEXT, media INTEGER, failed INTEGER,
            partial INTEGER, PRIMARY KEY(owner,day,id))""")
        db.execSQL("""CREATE TABLE history(id TEXT UNIQUE, owner TEXT, started INTEGER, title TEXT,
            addon TEXT, live INTEGER, bytes INTEGER, played INTEGER, attempts INTEGER, partial INTEGER,
            measured INTEGER, position INTEGER PRIMARY KEY AUTOINCREMENT)""")
        onUpgrade(db, 1, 2)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        check(oldVersion == 1 && newVersion == 2)
        db.execSQL("ALTER TABLE history ADD COLUMN observed INTEGER")
        db.execSQL("ALTER TABLE history ADD COLUMN reason TEXT NOT NULL DEFAULT 'LEGACY'")
        db.execSQL("ALTER TABLE history ADD COLUMN episode INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE history SET measured=0 WHERE bytes=0")
        db.execSQL("ALTER TABLE ledger ADD COLUMN pending INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE ledger ADD COLUMN abandoned INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE ledger ADD COLUMN reason TEXT NOT NULL DEFAULT 'NONE'")
        db.execSQL("UPDATE ledger SET reason='LEGACY' WHERE partial=1")
        db.execSQL("ALTER TABLE active ADD COLUMN ordinal INTEGER")
        db.execSQL("ALTER TABLE active ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE TABLE sequence(value INTEGER NOT NULL)")
        db.execSQL("INSERT INTO sequence SELECT coalesce(max(position),0) FROM history")
        db.execSQL("CREATE TABLE gaps(owner TEXT NOT NULL,start INTEGER NOT NULL,stop INTEGER,reason TEXT NOT NULL)")
        db.execSQL("CREATE INDEX gap_scope ON gaps(owner,stop)")
        db.execSQL("INSERT INTO gaps SELECT owner,since,?,'LEGACY' FROM coverage WHERE gap=1", arrayOf(now()))
        db.execSQL("UPDATE coverage SET gap=0")
        // v1 stored unconfirmed bytes under failed even while still active.
        db.execSQL("UPDATE ledger SET pending=failed, failed=0 WHERE id IN (SELECT id FROM active)")
        migrationCheck()
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        db.transaction {
            val abandoned = rawQuery("SELECT id FROM active", null).use {
                buildList { while (it.moveToNext()) add(it.getString(0)) }
            }
            for (id in abandoned) {
                execSQL("""UPDATE ledger SET partial=1,reason='INTERRUPTED'
                    WHERE id=? AND day=(SELECT max(day) FROM ledger WHERE id=?)""", arrayOf(id,id))
                execSQL("UPDATE ledger SET abandoned=abandoned+pending,pending=0 WHERE id=?", arrayOf(id))
                execSQL("UPDATE history SET partial=1,reason='INTERRUPTED' WHERE id=?", arrayOf(id))
                compact(id)
            }
        }
    }

    /** Reconcile a completed SharedPreferences commit, including a crash before SQLite commit. */
    fun reconcile(enabled: Boolean, changed: Long) = writableDatabase.transaction {
        val open = rawQuery("SELECT start FROM gaps WHERE owner='' AND stop IS NULL", null).use {
            if (it.moveToFirst()) it.getLong(0) else null
        }
        if (open == null && !enabled) {
            execSQL("INSERT INTO gaps VALUES('',?,NULL,'PAUSED')", arrayOf(changed))
        } else if (open != null && enabled) {
            if (changed < open) {
                execSQL("UPDATE gaps SET start=?,stop=?,reason='CLOCK' WHERE owner='' AND stop IS NULL", arrayOf(changed,open))
            } else {
                execSQL("UPDATE gaps SET stop=? WHERE owner='' AND stop IS NULL", arrayOf(changed))
            }
        }
        execSQL("DELETE FROM gaps WHERE stop<=start")
        // Only calendar-day queries are supported. Only merge adjacent pauses, retaining exact open and closed endpoints.
        val day = java.time.Instant.ofEpochMilli(changed).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val midnight = day.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val args = arrayOf(midnight.toString(),changed.toString())
        val ranges = rawQuery("""SELECT rowid,start,stop FROM gaps WHERE owner='' AND reason='PAUSED'
            AND start>=? AND stop<=? ORDER BY start""",args).use {
            buildList { while (it.moveToNext()) add(Triple(it.getLong(0),it.getLong(1),it.getLong(2))) }
        }
        for (i in 1 until ranges.size) {
            val previous = ranges[i-1]
            val current = ranges[i]
            if (previous.third == current.second) {
                execSQL("UPDATE gaps SET stop=? WHERE rowid=?",arrayOf(current.third,previous.first))
                delete("gaps","rowid=?",arrayOf(current.first.toString()))
                break
            }
        }
        prune()
    }

    private fun SQLiteDatabase.prune() {
        val zone = java.time.ZoneId.systemDefault()
        val cutoff = java.time.Instant.ofEpochMilli(now()).atZone(zone).toLocalDate().minusMonths(13).withDayOfMonth(1)
        delete("ledger", "id='' AND day<?", arrayOf(cutoff.toString()))
        delete("gaps", "stop<?", arrayOf(cutoff.atStartOfDay(zone).toInstant().toEpochMilli().toString()))
    }

    private fun SQLiteDatabase.compact(id: String) {
        execSQL("""INSERT OR REPLACE INTO ledger
            SELECT a.owner,a.day,'',a.media+ifnull(b.media,0),a.failed+ifnull(b.failed,0),
            max(a.partial,ifnull(b.partial,0)),0,a.abandoned+ifnull(b.abandoned,0),
            CASE WHEN a.partial=1 THEN a.reason ELSE ifnull(b.reason,'NONE') END
            FROM ledger a LEFT JOIN ledger b
            ON b.owner=a.owner AND b.day=a.day AND b.id='' WHERE a.id=?""", arrayOf(id))
        delete("ledger", "id=?", arrayOf(id))
        delete("active", "id=?", arrayOf(id))
    }

    fun start(batch: UsageBatch, finish: Boolean = false) = writableDatabase.transaction {
        execSQL("INSERT OR IGNORE INTO coverage VALUES(?,?,0)", arrayOf<Any>(batch.scope, batch.item.started))
        execSQL("UPDATE sequence SET value=value+1")
        execSQL("INSERT OR IGNORE INTO active(id,lastBatch,ordinal) SELECT ?,0,value FROM sequence", arrayOf(batch.item.id))
        saveInside(batch, finish)
    }

    fun save(batch: UsageBatch, finish: Boolean = false) = writableDatabase.transaction {
        saveInside(batch, finish)
    }

    private fun SQLiteDatabase.saveInside(batch: UsageBatch, finish: Boolean) {
        val item = batch.item
        val owner = batch.scope
        val id = item.id
        val ordinal = rawQuery("SELECT lastBatch,ordinal,hidden FROM active WHERE id=?", arrayOf(id)).use {
            if (!it.moveToFirst() || it.getLong(0) >= batch.sequence) return
            if (it.getInt(2) == 1) null else it.getLong(1)
        }
        for ((day, count) in batch.days) {
            val issue = batch.issues[day] ?: if (batch.confirmed && !item.measured) UsageReason.MISSING else UsageReason.NONE
            execSQL("INSERT OR REPLACE INTO ledger VALUES(?,?,?,?,?,?,?,?,?)", arrayOf<Any>(owner, day.toString(), id,
                if (batch.confirmed) count else 0L, if (finish && !batch.confirmed) count else 0L,
                issue != UsageReason.NONE, if (!finish && !batch.confirmed) count else 0L, 0L, issue.name))
        }
        if (batch.confirmed && !batch.hidden && ordinal != null) {
            execSQL("""INSERT OR REPLACE INTO history VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                arrayOf<Any?>(id, owner, item.started, item.title, item.source, item.live, item.bytes, item.played,
                    item.attempts, item.partial, item.measured, ordinal, item.observedMs, item.reason.name, item.episode))
            execSQL("""DELETE FROM history WHERE owner=? AND position NOT IN
                (SELECT position FROM history WHERE owner=? ORDER BY started DESC,position DESC LIMIT 10)""",
                arrayOf(owner,owner))
        }
        execSQL("UPDATE active SET lastBatch=? WHERE id=?", arrayOf<Any>(batch.sequence,id))
        if (finish) {
            compact(id)
            prune()
        }
    }

    private fun SQLiteDatabase.erase(owner: String, titlesOnly: Boolean) {
        val args = arrayOf(owner)
        delete("history", "owner=?", args)
        if (titlesOnly) {
            execSQL("UPDATE active SET hidden=1 WHERE id IN (SELECT id FROM ledger WHERE owner=?)", args)
        } else {
            delete("active", "id IN (SELECT id FROM ledger WHERE owner=?)", args)
            delete("ledger", "owner=?", args)
            delete("coverage", "owner=?", args)
            delete("gaps", "owner=?", args)
        }
    }

    fun clear(owner: String, titlesOnly: Boolean) = writableDatabase.transaction { erase(owner,titlesOnly) }

    fun clearProfiles(profile: Int?) = writableDatabase.transaction {
        val owners = rawQuery("SELECT owner FROM coverage", null).use {
            buildList { while (it.moveToNext()) add(it.getString(0)) }
        }
        owners.filter { profile == null || it.startsWith("$profile:") }.forEach { erase(it,false) }
    }

    fun report(owner: String): UsageReport = readableDatabase.transaction(exclusive = false) {
        val args = arrayOf(owner)
        val since = rawQuery("SELECT since FROM coverage WHERE owner=?", args).use {
            if (it.moveToFirst()) it.getLong(0) else null
        }
        val intervals = rawQuery("SELECT start,stop,reason FROM gaps WHERE owner='' OR owner=? ORDER BY start", args).use {
            buildList {
                while (it.moveToNext()) add(UsageGap(it.getLong(0), if (it.isNull(1)) Long.MAX_VALUE else it.getLong(1),
                    UsageReason.valueOf(it.getString(2))))
            }
        }
        val days = rawQuery("""SELECT day,sum(media),sum(failed),max(partial),sum(pending),sum(abandoned),
            max(nullif(reason,'NONE')) FROM ledger WHERE owner=? GROUP BY day""", args).use {
            buildList {
                while (it.moveToNext()) add(UsageDay(LocalDate.parse(it.getString(0)),
                    it.getLong(1), it.getLong(2), it.getInt(3) != 0, it.getLong(4), it.getLong(5),
                    it.getString(6)?.let(UsageReason::valueOf) ?: UsageReason.NONE))
            }
        }
        val items = rawQuery("SELECT * FROM history WHERE owner=? ORDER BY started DESC,position DESC", args).use {
            buildList {
                while (it.moveToNext()) add(UsageItem(it.getString(0),it.getLong(2),usageLabel(it.getString(3)),
                    usageLabel(it.getString(4)),it.getInt(5)!=0,it.getLong(6),it.getLong(7),it.getInt(8),
                    it.getInt(9)!=0,it.getInt(10)!=0, if (it.isNull(12)) null else it.getLong(12),
                    UsageReason.valueOf(it.getString(13)), it.getInt(14)!=0))
            }
        }
        UsageReport(since, days, items, false, intervals, now())
    }
}
