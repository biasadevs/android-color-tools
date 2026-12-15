package dev.local.batteryview

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class Store private constructor(context: Context) : SQLiteOpenHelper(context, "history.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE state(t INTEGER PRIMARY KEY, known INTEGER NOT NULL, screen INTEGER NOT NULL, " +
                "plugged INTEGER NOT NULL, level INTEGER NOT NULL, full INTEGER NOT NULL, off INTEGER NOT NULL, gap_screen INTEGER NOT NULL)"
        )
        db.execSQL("CREATE TABLE app(start INTEGER NOT NULL, pkg TEXT NOT NULL, end INTEGER NOT NULL, PRIMARY KEY(start, pkg)) WITHOUT ROWID")
        db.execSQL("CREATE TABLE meta(k TEXT PRIMARY KEY, v INTEGER NOT NULL) WITHOUT ROWID")
    }

    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) = Unit

    private fun meta(key: String): Long? =
        readableDatabase.rawQuery("SELECT v FROM meta WHERE k=?", arrayOf(key)).use { if (it.moveToFirst()) it.getLong(0) else null }

    private fun SQLiteDatabase.setMeta(key: String, v: Long) =
        execSQL("INSERT OR REPLACE INTO meta VALUES(?,?)", arrayOf<Any>(key, v))

    /** How far saved battery data and app usage reach. */
    val savedEnd: Long? get() = meta("end")
    val appsEnd: Long? get() = meta("apps_end")

    /** Replaces everything the log covers, in one transaction. */
    fun save(log: ParsedLog, screenOnIn: (Long, Long) -> Long) = writableDatabase.run {
        beginTransactionNonExclusive()
        try {
            val rows = Merge.rows(savedEnd, log, screenOnIn)
            delete("state", "t>=?", arrayOf(log.start.toString()))
            compileStatement("INSERT OR REPLACE INTO state VALUES(?,?,?,?,?,?,?,?)").use { q ->
                for (s in rows) {
                    q.bindLong(1, s.t)
                    q.bindLong(2, if (s.known) 1 else 0)
                    q.bindLong(3, if (s.screen) 1 else 0)
                    q.bindLong(4, if (s.plugged) 1 else 0)
                    q.bindLong(5, s.level.toLong())
                    q.bindLong(6, if (s.full) 1 else 0)
                    q.bindLong(7, if (s.off) 1 else 0)
                    q.bindLong(8, s.gapScreenMs)
                    q.executeInsert()
                }
            }
            setMeta("end", log.end)
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
    }

    /** Same rule for app usage: [sessions] replace saved ones starting at or after [from]. */
    fun saveApps(sessions: List<AppSession>, from: Long, end: Long) = writableDatabase.run {
        beginTransactionNonExclusive()
        try {
            delete("app", "start>=?", arrayOf(from.toString()))
            for (s in sessions) execSQL("INSERT OR REPLACE INTO app VALUES(?,?,?)", arrayOf<Any>(s.start, s.pkg, s.end))
            setMeta("apps_end", end)
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
    }

    fun timeline(): Timeline = readableDatabase
        .rawQuery("SELECT t,known,screen,plugged,level,full,off,gap_screen FROM state ORDER BY t", null).use { c ->
            val out = ArrayList<State>(c.count)
            while (c.moveToNext()) out.add(
                State(c.getLong(0), c.getInt(1) == 1, c.getInt(2) == 1, c.getInt(3) == 1, c.getInt(4), c.getInt(5) == 1, c.getInt(6) == 1, c.getLong(7))
            )
            Timeline(out, savedEnd ?: 0)
        }

    fun sessions(a: Long, b: Long): List<AppSession> = readableDatabase
        .rawQuery("SELECT pkg,start,end FROM app WHERE start<? AND end>?", arrayOf(b.toString(), a.toString())).use { c ->
            List(c.count) { c.moveToNext(); AppSession(c.getString(0), c.getLong(1), c.getLong(2)) }
        }

    companion object {
        @Volatile private var instance: Store? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: Store(context.applicationContext).also { instance = it }
        }
    }
}
