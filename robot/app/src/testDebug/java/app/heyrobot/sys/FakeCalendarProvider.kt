// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.sys

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/**
 * polish-rem-6-test: the phone's calendar as rows, for what Robot leaves there: events and their Reminders rows (the
 * alerts), each table by its path, a row by the id on its URI. A selection is read as clauses joined by AND, each
 * `column = ?` or `column = value`; one it can't read picks nothing and is kept in [unread], which the tests name when
 * they fail, so a fault of this fake reads apart from one of Robot's.
 */
class FakeCalendarProvider : ContentProvider() {
    val events = LinkedHashMap<Long, MutableMap<String, Any?>>()
    val reminders = LinkedHashMap<Long, MutableMap<String, Any?>>()
    val unread = mutableListOf<String>()
    private var next = 100L

    override fun onCreate() = true
    override fun getType(uri: Uri): String? = null
    private fun table(uri: Uri): LinkedHashMap<Long, MutableMap<String, Any?>>? = when (uri.pathSegments.firstOrNull()) {
        "events" -> events; "reminders" -> reminders; else -> null.also { unread += "table ${uri.path}" }
    }
    private fun id(uri: Uri): Long? = uri.pathSegments.getOrNull(1)?.toLongOrNull()

    private fun pick(uri: Uri, selection: String?, args: Array<String>?): List<Pair<Long, MutableMap<String, Any?>>> {
        val t = table(uri) ?: return emptyList()
        val byId = id(uri)
        var rows = t.entries.filter { byId == null || it.key == byId }.map { it.key to it.value }
        if (selection.isNullOrBlank()) return rows
        var a = 0
        for (clause in selection.split(Regex("""\s+(?i:AND)\s+"""))) {
            val m = Regex("""^\(?\s*(\w+)\s*=\s*(\?|'[^']*'|-?\d+)\s*\)?$""").find(clause.trim())
            if (m == null) { unread += "${uri.pathSegments.firstOrNull()}: $selection"; return emptyList() }
            val (col, raw) = m.destructured
            val want = if (raw == "?") args?.getOrNull(a++) else raw.trim('\'')
            rows = rows.filter { it.second[col]?.toString() == want }
        }
        return rows
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
        val hits = pick(uri, selection, args)
        val cols = projection ?: hits.firstOrNull()?.second?.keys?.toTypedArray() ?: arrayOf("_id")
        return MatrixCursor(cols).apply { hits.forEach { (_, r) -> addRow(cols.map { r[it] }) } }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        val t = table(uri) ?: return null
        val id = next++
        t[id] = mutableMapOf<String, Any?>("_id" to id).apply { values?.keySet()?.forEach { put(it, values.get(it)) } }
        return ContentUris.withAppendedId(uri, id)
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int {
        val hits = pick(uri, selection, args)
        hits.forEach { (_, r) -> values?.keySet()?.forEach { r[it] = values.get(it) } }
        return hits.size
    }

    override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int {
        val hits = pick(uri, selection, args)
        hits.forEach { (k, _) -> table(uri)?.remove(k) }
        return hits.size
    }
}
