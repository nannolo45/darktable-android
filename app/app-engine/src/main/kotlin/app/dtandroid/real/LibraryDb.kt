// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.dtandroid.library.Sql
import app.dtandroid.library.SqlRow

/**
 * Brief P8a: the library index's database on Android's SQLite (plain SQLiteOpenHelper: Room is not a dependency of the
 * app). The tables are made by [app.dtandroid.library.LibraryIndex] itself, the same SQL the JVM tests run.
 */
class LibraryDb(ctx: Context, name: String = "library.db") : SQLiteOpenHelper(ctx.applicationContext, name, null, 1), Sql {
    override fun onCreate(db: SQLiteDatabase) {}
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    private val db: SQLiteDatabase get() = writableDatabase

    private fun strings(args: List<Any?>): Array<String?> = args.map { it?.toString() }.toTypedArray()

    override fun exec(sql: String, args: List<Any?>) {
        if (args.isEmpty()) { db.execSQL(sql); return }
        db.execSQL(sql, args.map { a -> when (a) { is Int -> a.toLong(); else -> a } }.toTypedArray())
    }

    override fun <T> query(sql: String, args: List<Any?>, row: (SqlRow) -> T): List<T> =
        db.rawQuery(sql, strings(args)).use { c ->
            val r = Row(c)
            val out = ArrayList<T>(c.count)
            while (c.moveToNext()) out += row(r)
            out
        }

    override fun <T> transaction(block: () -> T): T {
        val d = db
        d.beginTransaction()
        try {
            val v = block()
            d.setTransactionSuccessful()
            return v
        } finally {
            d.endTransaction()
        }
    }

    private class Row(val c: Cursor) : SqlRow {
        override fun string(i: Int): String? = if (c.isNull(i)) null else c.getString(i)
        override fun long(i: Int): Long? = if (c.isNull(i)) null else c.getLong(i)
        override fun double(i: Int): Double? = if (c.isNull(i)) null else c.getDouble(i)
    }
}
