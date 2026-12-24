package app.ios.messages.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import app.ios.messages.security.SecureStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class TrashItem(
    val id: String,
    val address: String,
    val name: String,
    val snippet: String,
    val deletedAt: Long,
    val count: Int
)

/**
 * "Recently Deleted": SMS threads are copied here before deletion and kept for 30 days.
 *
 * Stored in a small SQLite database: one row per deleted thread. The list screen only reads the short sealed header
 * of each row; the messages of a thread (one sealed JSON blob) are decrypted only when that thread is restored, so
 * opening the screen or deleting one more thread no longer re-reads and re-encrypts every deleted message.
 * The old trash.json (whole trash in one sealed file) is imported once and removed after a successful import.
 */
object TrashStore {
    private const val DAY = 24L * 60 * 60 * 1000
    private const val KEEP_DAYS = 30
    private const val CHUNK = 500_000

    private class Helper(context: Context) : SQLiteOpenHelper(context, "trash.db", null, 1) {
        override fun onConfigure(db: SQLiteDatabase) {
            super.onConfigure(db)
            db.enableWriteAheadLogging()
            runCatching { db.execSQL("PRAGMA synchronous=NORMAL") }
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE trash(id TEXT PRIMARY KEY, at INTEGER NOT NULL, count INTEGER NOT NULL, " +
                    "meta TEXT NOT NULL, data TEXT NOT NULL)"
            )
            db.execSQL("CREATE INDEX trash_by_time ON trash(at)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    }

    @Volatile private var helper: Helper? = null
    @Volatile private var imported = false

    private fun db(ctx: Context): SQLiteDatabase {
        val h = helper ?: synchronized(this) { helper ?: Helper(ctx.applicationContext).also { helper = it } }
        return h.writableDatabase
    }

    private fun legacyFile(ctx: Context) = File(ctx.filesDir, "trash.json")

    private fun meta(address: String, name: String, snippet: String): String =
        SecureStore.seal(JSONObject().put("address", address).put("name", name).put("snippet", snippet).toString())

    private fun insertRow(db: SQLiteDatabase, id: String, at: Long, address: String, name: String, snippet: String, msgs: JSONArray) {
        val v = ContentValues().apply {
            put("id", id)
            put("at", at)
            put("count", msgs.length())
            put("meta", meta(address, name, snippet))
            put("data", SecureStore.seal(msgs.toString()))
        }
        db.insertWithOnConflict("trash", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** One-time import of the old single-file trash. An unreadable file is left alone (never mistaken for empty). */
    private fun importLegacy(ctx: Context, db: SQLiteDatabase) {
        if (imported) return
        val f = legacyFile(ctx)
        if (!f.exists()) { imported = true; return }
        val txt = runCatching { f.readText() }.getOrNull() ?: return
        if (txt.isBlank()) { f.delete(); imported = true; return }
        val plain = SecureStore.open(txt)
        if (plain.isEmpty()) return
        val all = runCatching { JSONArray(plain) }.getOrNull() ?: return
        db.beginTransaction()
        try {
            for (i in 0 until all.length()) {
                val o = all.optJSONObject(i) ?: continue
                val msgs = o.optJSONArray("msgs") ?: continue
                insertRow(
                    db, o.optString("id").ifEmpty { java.util.UUID.randomUUID().toString() }, o.optLong("at"),
                    o.optString("address"), o.optString("name"), o.optString("snippet"), msgs
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        f.delete()
        imported = true
    }

    private fun open(ctx: Context): SQLiteDatabase = db(ctx).also { importLegacy(ctx, it) }

    fun daysLeft(item: TrashItem): Int =
        (KEEP_DAYS - (System.currentTimeMillis() - item.deletedAt) / DAY).toInt().coerceIn(0, KEEP_DAYS)

    @Synchronized
    fun list(ctx: Context): List<TrashItem> {
        val db = open(ctx)
        db.delete("trash", "at < ?", arrayOf((System.currentTimeMillis() - KEEP_DAYS * DAY).toString()))
        val out = ArrayList<TrashItem>()
        db.rawQuery("SELECT id, at, count, meta FROM trash ORDER BY at DESC", null).use { c ->
            while (c.moveToNext()) {
                val m = runCatching { JSONObject(SecureStore.open(c.getString(3))) }.getOrNull() ?: JSONObject()
                out += TrashItem(
                    c.getString(0), m.optString("address"), m.optString("name"), m.optString("snippet"),
                    c.getLong(1), c.getInt(2)
                )
            }
        }
        return out
    }

    /** Copies the SMS of a thread into the trash. Returns false when there is nothing restorable (e.g. MMS only). */
    @Synchronized
    fun put(ctx: Context, threadId: Long, name: String): Boolean = runCatching {
        val msgs = JSONArray()
        var address = ""
        var snippet = ""
        ctx.contentResolver.query(
            Uri.parse("content://sms"),
            arrayOf("address", "body", "date", "date_sent", "type", "read"),
            "thread_id=?", arrayOf(threadId.toString()), "date ASC"
        )!!.use { c ->
            while (c.moveToNext()) {
                val type = c.getInt(4)
                if (type != 1 && type != 2 && type != 5) continue
                if (address.isEmpty()) address = c.getString(0) ?: ""
                snippet = c.getString(1) ?: ""
                msgs.put(
                    JSONObject()
                        .put("a", c.getString(0) ?: "")
                        .put("b", c.getString(1) ?: "")
                        .put("d", c.getLong(2))
                        .put("s", c.getLong(3))
                        .put("t", type)
                        .put("r", c.getInt(5))
                )
            }
        }
        if (msgs.length() == 0) return@runCatching true
        insertRow(
            open(ctx), java.util.UUID.randomUUID().toString(), System.currentTimeMillis(),
            address, name.ifBlank { address }, snippet, msgs
        )
        true
    }.getOrDefault(false)

    private fun readData(db: SQLiteDatabase, id: String): String? {
        val total = db.rawQuery("SELECT length(data) FROM trash WHERE id=?", arrayOf(id))
            .use { if (it.moveToFirst()) it.getInt(0) else return null }
        val out = StringBuilder(total)
        var from = 1
        while (from <= total) {
            db.rawQuery("SELECT substr(data, $from, $CHUNK) FROM trash WHERE id=?", arrayOf(id))
                .use { if (it.moveToFirst()) out.append(it.getString(0)) else return null }
            from += CHUNK
        }
        return out.toString()
    }

    @Synchronized
    fun purge(ctx: Context, id: String) {
        open(ctx).delete("trash", "id=?", arrayOf(id))
    }

    /**
     * Puts the messages back into the system SMS store (needs the default SMS app role). Messages the provider
     * refused stay in the trash, so a partly failed restore never throws them away.
     */
    @Synchronized
    fun restore(ctx: Context, id: String): Int {
        val db = open(ctx)
        val sealed = readData(db, id) ?: return 0
        val msgs = runCatching { JSONArray(SecureStore.open(sealed)) }.getOrNull() ?: return 0
        val cr = ctx.contentResolver
        var added = 0
        val failed = JSONArray()
        for (i in 0 until msgs.length()) {
            val m = msgs.optJSONObject(i) ?: continue
            val t = m.optInt("t", 1)
            val uri = when (t) {
                1 -> "content://sms/inbox"
                2 -> "content://sms/sent"
                else -> "content://sms/failed"
            }
            val v = ContentValues().apply {
                put("address", m.optString("a"))
                put("body", m.optString("b"))
                put("date", m.optLong("d"))
                put("date_sent", m.optLong("s", 0L))
                put("read", 1)
                put("seen", 1)
                put("type", t)
            }
            val ok = try {
                cr.insert(Uri.parse(uri), v) != null
            } catch (_: Exception) {
                false
            }
            if (ok) added++ else failed.put(m)
        }
        if (failed.length() == 0) {
            db.delete("trash", "id=?", arrayOf(id))
        } else if (added > 0) {
            val v = ContentValues().apply {
                put("count", failed.length())
                put("data", SecureStore.seal(failed.toString()))
            }
            db.update("trash", v, "id=?", arrayOf(id))
        }
        return added
    }

    @Synchronized
    fun purgeAll(ctx: Context) {
        open(ctx).delete("trash", null, null)
    }

    @Synchronized
    fun restoreAll(ctx: Context): Int {
        val db = open(ctx)
        val ids = ArrayList<String>()
        db.rawQuery("SELECT id FROM trash", null).use { while (it.moveToNext()) ids += it.getString(0) }
        var added = 0
        for (id in ids) added += restore(ctx, id)
        return added
    }
}
