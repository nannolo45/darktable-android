// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.Types

/** Brief P8a: the index's [Sql] on the SQLite JDBC driver, for the JVM tests (the app uses Android's SQLite). */
class JdbcSql(url: String = "jdbc:sqlite::memory:") : Sql, AutoCloseable {
    val connection: Connection = DriverManager.getConnection(url)
    private var depth = 0

    private fun bind(st: java.sql.PreparedStatement, args: List<Any?>) {
        for ((i, a) in args.withIndex()) when (a) {
            null -> st.setNull(i + 1, Types.NULL)
            is String -> st.setString(i + 1, a)
            is Int -> st.setLong(i + 1, a.toLong())
            is Long -> st.setLong(i + 1, a)
            is Double -> st.setDouble(i + 1, a)
            else -> error("unsupported argument ${a::class}")
        }
    }

    override fun exec(sql: String, args: List<Any?>) {
        connection.prepareStatement(sql).use { st -> bind(st, args); st.execute() }
    }

    override fun <T> query(sql: String, args: List<Any?>, row: (SqlRow) -> T): List<T> =
        connection.prepareStatement(sql).use { st ->
            bind(st, args)
            st.executeQuery().use { rs ->
                val r = Row(rs)
                val out = ArrayList<T>()
                while (rs.next()) out += row(r)
                out
            }
        }

    override fun <T> transaction(block: () -> T): T {
        if (depth++ > 0) try { return block() } finally { depth-- }
        connection.autoCommit = false
        try {
            val v = block()
            connection.commit()
            return v
        } catch (e: Throwable) {
            connection.rollback()
            throw e
        } finally {
            connection.autoCommit = true
            depth--
        }
    }

    override fun close() = connection.close()

    private class Row(val rs: ResultSet) : SqlRow {
        override fun string(i: Int): String? = rs.getString(i + 1)
        override fun long(i: Int): Long? = rs.getLong(i + 1).takeIf { !rs.wasNull() }
        override fun double(i: Int): Double? = rs.getDouble(i + 1).takeIf { !rs.wasNull() }
    }
}
