package com.nuvio.tv.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import java.time.LocalDate

/** Only the writer thread touches the database. Closed visits fold into one row per day. */
internal class PlaybackUsageDb(context: Context, name: String = "playback_usage.db") :
    SQLiteOpenHelper(context, java.io.File(context.noBackupFilesDir, name).absolutePath, null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE coverage(owner TEXT PRIMARY KEY, since INTEGER, gap INTEGER)")
        db.execSQL("CREATE TABLE active(id TEXT PRIMARY KEY, lastBatch INTEGER)")
        db.execSQL("""CREATE TABLE ledger(owner TEXT, day TEXT, id TEXT, media INTEGER, failed INTEGER,
            partial INTEGER, PRIMARY KEY(owner,day,id))""")
        db.execSQL("""CREATE TABLE history(id TEXT UNIQUE, owner TEXT, started INTEGER, title TEXT,
            addon TEXT, live INTEGER, bytes INTEGER, played INTEGER, attempts INTEGER, partial INTEGER,
            measured INTEGER, position INTEGER PRIMARY KEY AUTOINCREMENT)""")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        db.transaction {
            val abandoned = rawQuery("SELECT id FROM active", null).use {
                buildList { while (it.moveToNext()) add(it.getString(0)) }
            }
            for (id in abandoned) {
                execSQL("UPDATE ledger SET partial=1 WHERE id=?", arrayOf(id))
                execSQL("UPDATE history SET partial=1 WHERE id=?", arrayOf(id))
                compact(id)
            }
        }
    }

    private fun SQLiteDatabase.compact(id: String) {
        execSQL("""INSERT OR REPLACE INTO ledger
            SELECT a.owner,a.day,'',a.media+ifnull(b.media,0),a.failed+ifnull(b.failed,0),
            max(a.partial,ifnull(b.partial,0)) FROM ledger a LEFT JOIN ledger b
            ON b.owner=a.owner AND b.day=a.day AND b.id='' WHERE a.id=?""", arrayOf(id))
        delete("ledger", "id=?", arrayOf(id))
        delete("active", "id=?", arrayOf(id))
    }

    fun start(batch: UsageBatch) = writableDatabase.transaction {
        execSQL("INSERT OR IGNORE INTO coverage VALUES(?,?,0)", arrayOf<Any>(batch.scope, batch.item.started))
        execSQL("INSERT OR IGNORE INTO active VALUES(?,0)", arrayOf(batch.item.id))
        saveInside(batch, false)
    }

    fun save(batch: UsageBatch, finish: Boolean = false) = writableDatabase.transaction {
        saveInside(batch, finish)
    }

    private fun SQLiteDatabase.saveInside(batch: UsageBatch, finish: Boolean) {
        val item = batch.item
        val owner = batch.scope
        val id = item.id
        val previous = rawQuery("SELECT lastBatch FROM active WHERE id=?", arrayOf(id)).use {
            if (it.moveToFirst()) it.getLong(0) else return
        }
        if (previous >= batch.sequence) return
        for ((day, count) in batch.days) {
            execSQL("INSERT OR REPLACE INTO ledger VALUES(?,?,?,?,?,?)", arrayOf<Any>(owner, day.toString(), id,
                if (batch.confirmed) count else 0L, if (batch.confirmed) 0L else count, item.partial))
        }
        if (batch.confirmed && !batch.hidden) {
            execSQL("""INSERT OR REPLACE INTO history VALUES(?,?,?,?,?,?,?,?,?,?,?,
                (SELECT position FROM history WHERE id=?))""", arrayOf<Any>(id, owner, item.started, item.title,
                item.source, item.live, item.bytes, item.played, item.attempts, item.partial, item.measured, id))
            execSQL("""DELETE FROM history WHERE owner=? AND position NOT IN
                (SELECT position FROM history WHERE owner=? ORDER BY started DESC,position DESC LIMIT 10)""",
                arrayOf(owner,owner))
        }
        execSQL("UPDATE active SET lastBatch=? WHERE id=?", arrayOf<Any>(batch.sequence,id))
        if (finish) {
            compact(id)
            delete("ledger", "id='' AND day<?", arrayOf(LocalDate.now().minusMonths(13).withDayOfMonth(1).toString()))
        }
    }

    fun gap() = writableDatabase.execSQL("UPDATE coverage SET gap=1")

    fun clear(owner: String, titlesOnly: Boolean) = writableDatabase.transaction {
        val args = arrayOf(owner)
        delete("history", "owner=?", args)
        if (!titlesOnly) {
            delete("active", "id IN (SELECT id FROM ledger WHERE owner=?)", args)
            delete("ledger", "owner=?", args)
            delete("coverage", "owner=?", args)
        }
    }

    fun clearProfiles(profile: Int?) {
        val owners = writableDatabase.rawQuery("SELECT owner FROM coverage", null).use {
            buildList { while (it.moveToNext()) add(it.getString(0)) }
        }
        owners.filter { profile == null || it.startsWith("$profile:") }.forEach { clear(it, false) }
    }

    fun report(owner: String): UsageReport {
        val db = readableDatabase
        val args = arrayOf(owner)
        val coverage = db.rawQuery("SELECT since,gap FROM coverage WHERE owner=?", args).use {
            if (it.moveToFirst()) it.getLong(0) to (it.getInt(1) != 0) else null
        }
        val days = db.rawQuery("""SELECT day,sum(media),sum(failed),max(partial) FROM ledger
            WHERE owner=? GROUP BY day""", args).use {
            buildList {
                while (it.moveToNext()) add(UsageDay(LocalDate.parse(it.getString(0)),
                    it.getLong(1), it.getLong(2), it.getInt(3) != 0))
            }
        }
        val items = db.rawQuery("SELECT * FROM history WHERE owner=? ORDER BY started DESC,position DESC", args).use {
            buildList {
                while (it.moveToNext()) add(UsageItem(it.getString(0),it.getLong(2),it.getString(3),
                    it.getString(4),it.getInt(5)!=0,it.getLong(6),it.getLong(7),it.getInt(8),
                    it.getInt(9)!=0,it.getInt(10)!=0))
            }
        }
        return UsageReport(coverage?.first, days, items, coverage?.second == true)
    }
}
