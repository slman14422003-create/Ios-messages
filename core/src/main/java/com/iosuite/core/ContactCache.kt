package com.iosuite.core

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Small on-disk mirror of the address book (name, photo, numbers) used by every app of the suite.
 *
 * - Lookups are served from memory, then SQLite; the contacts provider is only touched by [sync].
 * - [sync] is a delta: it first compares a cheap fingerprint (newest update + newest deletion, two LIMIT 1 queries)
 *   with the one stored after the last sync and returns at once when nothing moved; otherwise it asks the provider only
 *   for contacts whose CONTACT_LAST_UPDATED_TIMESTAMP is newer than the last sync, learns about deletions from
 *   ContactsContract.DeletedContacts, and re-reads the numbers of the changed contacts only. The full id scan
 *   ([reconcile]) is only a safety net that runs at most every [RECONCILE_EVERY_MS].
 * - A provider failure (null cursor / exception) never empties the mirror: the transaction is rolled back and the
 *   sync is retried quietly with a back-off.
 * - One ContentObserver per process ([watch]) with one shared debounce window; everything in the process that wants
 *   to know about address-book changes subscribes with [addListener] instead of registering its own observer.
 * - Each app keeps its own copy in its own private storage (apps cannot share a file without a provider).
 */
class ContactCache private constructor(private val app: Context) {

    class Entry(
        val contactId: Long,
        val lookupKey: String?,
        val name: String,
        val thumb: String?,
        val photo: String?,
        val updated: Long,
    )

    /** One phone number of one contact, as stored in the mirror (the contact picker of Messages reads these). */
    class Row(val contactId: Long, val name: String, val number: String, val thumb: String?)

    /**
     * What a sync changed. [touched] = ids of contacts that were added or edited (with or without a phone number),
     * [deleted] = ids that disappeared, [full] = the mirror was rebuilt from scratch (ids are then not listed).
     */
    class Delta(val touched: Set<Long>, val deleted: Set<Long>, val full: Boolean)

    private class Helper(context: Context) : SQLiteOpenHelper(context, "iosuite_contacts.db", null, 1) {
        override fun onConfigure(db: SQLiteDatabase) {
            super.onConfigure(db)
            db.enableWriteAheadLogging()
            // With WAL, NORMAL is crash-safe for the database file and skips an fsync on every commit: the mirror can
            // always be rebuilt from the provider, so a sync no longer waits on the disk.
            runCatching { db.execSQL("PRAGMA synchronous=NORMAL") }
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE contacts(contact_id INTEGER PRIMARY KEY, lookup_key TEXT, name TEXT NOT NULL, " +
                    "thumb TEXT, photo TEXT, updated INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE numbers(key TEXT NOT NULL, contact_id INTEGER NOT NULL, number TEXT NOT NULL, " +
                    "PRIMARY KEY(key, contact_id))"
            )
            db.execSQL("CREATE INDEX numbers_by_contact ON numbers(contact_id)")
            db.execSQL("CREATE TABLE meta(k TEXT PRIMARY KEY, v TEXT)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            db.execSQL("DROP TABLE IF EXISTS numbers")
            db.execSQL("DROP TABLE IF EXISTS contacts")
            db.execSQL("DROP TABLE IF EXISTS meta")
            onCreate(db)
        }
    }

    private val db: SQLiteDatabase by lazy { Helper(app).writableDatabase }
    private val thumbDir: File by lazy { File(app.cacheDir, "contact_thumbs").also { it.mkdirs() } }
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "contact-cache").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val NONE = Any()

    private val memory = object : LinkedHashMap<String, Any>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Any>?): Boolean = size > 512
    }

    @Volatile var version = 0
        private set

    @Volatile private var readyFlag: Boolean? = null
    @Volatile private var watching = false
    private val queued = AtomicBoolean(false)
    private val callbacks = ArrayList<() -> Unit>()
    private val listeners = CopyOnWriteArrayList<(Delta) -> Unit>()
    @Volatile private var failures = 0
    private var firstPendingAt = 0L

    private fun canRead() = app.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    private fun meta(key: String): String? =
        db.rawQuery("SELECT v FROM meta WHERE k=?", arrayOf(key)).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun setMeta(key: String, value: String) {
        db.execSQL("INSERT OR REPLACE INTO meta(k, v) VALUES(?, ?)", arrayOf(key, value))
    }

    /** True once a first full sync finished: until then lookups fall back to a live provider query. */
    fun ready(): Boolean {
        readyFlag?.let { return it }
        val r = runCatching { meta("since") != null }.getOrDefault(false)
        if (r) readyFlag = true
        return r
    }

    /** Name / photo of the contact owning [number], or null. Safe on any thread. */
    fun find(number: String): Entry? {
        if (number.none { it.isDigit() }) return null
        val key = PhoneKey.of(number)
        synchronized(memory) {
            val hit = memory[key]
            if (hit != null) return if (hit === NONE) null else hit as Entry
        }
        if (!ready()) return live(number)
        val v = version
        val found = runCatching { queryDb(key) }.getOrNull()
        // A sync that committed while we were reading bumps [version]: never store an answer from the old snapshot.
        synchronized(memory) { if (v == version) memory[key] = found ?: NONE }
        return found
    }

    fun name(number: String): String? = find(number)?.name

    /** Memory-only lookup (no disk, no provider): safe on the main thread. Null when not loaded yet or unknown. */
    fun peek(number: String): Entry? = synchronized(memory) {
        val hit = memory[PhoneKey.of(number)]
        if (hit == null || hit === NONE) null else hit as Entry
    }

    private fun queryDb(key: String): Entry? =
        db.rawQuery(
            "SELECT c.contact_id, c.lookup_key, c.name, c.thumb, c.photo, c.updated FROM numbers n " +
                "JOIN contacts c ON c.contact_id = n.contact_id WHERE n.key=? LIMIT 1",
            arrayOf(key)
        ).use {
            if (it.moveToFirst()) Entry(it.getLong(0), it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getLong(5))
            else null
        }

    /** Used only before the first sync finished (or without permission): one quick PhoneLookup query. */
    private fun live(number: String): Entry? {
        if (!canRead()) return null
        return runCatching {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            app.contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.PhoneLookup.CONTACT_ID,
                    ContactsContract.PhoneLookup.LOOKUP_KEY,
                    ContactsContract.PhoneLookup.DISPLAY_NAME,
                    ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI,
                    ContactsContract.PhoneLookup.PHOTO_URI,
                ),
                null, null, null
            )?.use {
                if (it.moveToFirst()) {
                    val name = it.getString(2)?.takeIf { n -> n.isNotBlank() } ?: return@use null
                    Entry(it.getLong(0), it.getString(1), name, it.getString(3), it.getString(4), 0L)
                } else null
            }
        }.getOrNull()
    }

    /** Small JPEG kept on disk next to the cache: decoded from the provider once, then read from the file. */
    fun bitmap(entry: Entry, px: Int = 128): Bitmap? {
        val file = File(thumbDir, "${entry.contactId}_${entry.updated}_$px.jpg")
        if (file.exists()) {
            BitmapFactory.decodeFile(file.path)?.let { return it }
        }
        val src = entry.photo ?: entry.thumb ?: return null
        val bmp = runCatching {
            val uri = Uri.parse(src)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= px && bounds.outHeight / (sample * 2) >= px) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull() ?: return null
        runCatching {
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        }
        return bmp
    }

    /** Cache rows for every phone number (name order of the device locale). Null until the first sync finished. */
    fun rows(): List<Row>? {
        if (!ready()) return null
        return try {
            db.rawQuery(
                "SELECT c.contact_id, c.name, n.number, c.thumb FROM numbers n " +
                    "JOIN contacts c ON c.contact_id = n.contact_id " +
                    "ORDER BY c.name COLLATE LOCALIZED ASC, c.contact_id ASC",
                null
            ).use { c ->
                val out = ArrayList<Row>(c.count)
                while (c.moveToNext()) out += Row(c.getLong(0), c.getString(1), c.getString(2), c.getString(3))
                out
            }
        } catch (_: Exception) {
            null
        }
    }

    /** A cursor or an exception: a provider that answers null is a failure, never "no contacts". */
    private fun query(
        uri: Uri, projection: Array<String>, selection: String? = null, args: Array<String>? = null, sort: String? = null,
    ): Cursor = app.contentResolver.query(uri, projection, selection, args, sort)
        ?: throw IllegalStateException("contacts provider unavailable")

    private fun countOf(uri: Uri, selection: String?): Int =
        query(uri, arrayOf(ContactsContract.Contacts._ID), selection, null, null).use { it.count }

    private fun newestOf(uri: Uri, column: String): Long =
        query(uri, arrayOf(column), null, null, "$column DESC LIMIT 1").use { if (it.moveToFirst()) it.getLong(0) else 0L }

    /**
     * Two LIMIT 1 queries (newest contact update, newest deletion). Equal to the value stored after the last sync =
     * nothing to do. Null when it cannot be computed (no permission, provider refuses the sort order): the caller
     * then simply runs the delta query, which is indexed and small.
     */
    fun fingerprint(): String? {
        if (!canRead()) return null
        return try {
            val updated = newestOf(ContactsContract.Contacts.CONTENT_URI, ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP)
            val deleted = newestOf(ContactsContract.DeletedContacts.CONTENT_URI, ContactsContract.DeletedContacts.CONTACT_DELETED_TIMESTAMP)
            val all = countOf(ContactsContract.Contacts.CONTENT_URI, null)
            val withPhone = countOf(ContactsContract.Contacts.CONTENT_URI, ContactsContract.Contacts.HAS_PHONE_NUMBER + "=1")
            "$updated:$deleted:$all:$withPhone"
        } catch (_: Exception) {
            null
        }
    }

    private fun parseIds(s: String?): Set<Long> =
        if (s.isNullOrEmpty()) emptySet() else s.split(',').mapNotNull { it.toLongOrNull() }.toHashSet()

    /**
     * Delta sync. Returns true when something in the mirror changed. Call off the main thread.
     * Skipped entirely when the fingerprint is unchanged. Listeners get the ids that changed.
     */
    @Synchronized
    fun sync(): Boolean {
        if (!canRead()) return false
        val since = runCatching { meta("since")?.toLongOrNull() }.getOrNull()
        val full = since == null
        // Taken before reading, so a change that lands while we read is seen by the next sync.
        val fp = fingerprint()
        if (!full && fp != null && fp == runCatching { meta("fp") }.getOrNull()) return false
        val now = System.currentTimeMillis()
        val touched = LinkedHashSet<Long>()
        val deleted = LinkedHashSet<Long>()
        try {
            db.beginTransaction()
            try {
                val phoneIds = ArrayList<Long>()
                val dropIds = ArrayList<Long>()
                val seenAtSince: Set<Long> = if (full) emptySet() else parseIds(meta("sinceIds"))
                var newest = since ?: 0L
                val newestIds = HashSet<Long>(seenAtSince)
                if (full) {
                    db.execSQL("DELETE FROM numbers")
                    db.execSQL("DELETE FROM contacts")
                }
                val insert = db.compileStatement(
                    "INSERT OR REPLACE INTO contacts(contact_id, lookup_key, name, thumb, photo, updated) VALUES(?,?,?,?,?,?)"
                )
                // Every contact updated since the last sync, with or without a number: one that lost its last number
                // must leave the mirror, and the apps that list number-less contacts need to hear about it.
                query(
                    ContactsContract.Contacts.CONTENT_URI,
                    arrayOf(
                        ContactsContract.Contacts._ID,
                        ContactsContract.Contacts.LOOKUP_KEY,
                        ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                        ContactsContract.Contacts.PHOTO_THUMBNAIL_URI,
                        ContactsContract.Contacts.PHOTO_URI,
                        ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP,
                        ContactsContract.Contacts.HAS_PHONE_NUMBER,
                    ),
                    if (full) null else ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP + ">=?",
                    if (full) null else arrayOf(since.toString()),
                    ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP + " ASC"
                ).use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val ts = c.getLong(5)
                        // The inclusive ">=" returns the newest contact again: skip the ones already processed.
                        if (!full && ts == since && id in seenAtSince) continue
                        if (ts > newest) {
                            newest = ts
                            newestIds.clear()
                        }
                        if (ts == newest) newestIds += id
                        if (!full) touched += id
                        if (c.getInt(6) == 1) {
                            insert.clearBindings()
                            insert.bindLong(1, id)
                            c.getString(1)?.let { insert.bindString(2, it) } ?: insert.bindNull(2)
                            insert.bindString(3, c.getString(2) ?: "")
                            c.getString(3)?.let { insert.bindString(4, it) } ?: insert.bindNull(4)
                            c.getString(4)?.let { insert.bindString(5, it) } ?: insert.bindNull(5)
                            insert.bindLong(6, ts)
                            insert.executeInsert()
                            phoneIds += id
                        } else {
                            dropIds += id
                        }
                    }
                }
                if (full) {
                    writeNumbers(null)
                } else if (phoneIds.isNotEmpty() || dropIds.isNotEmpty()) {
                    deleteNumbers(phoneIds + dropIds)
                    if (dropIds.isNotEmpty()) deleteContacts(dropIds)
                    writeNumbers(phoneIds)
                }

                // Deletions come from the provider's own log: no full id scan needed.
                var newestDeleted = if (full) 0L else (meta("delSince")?.toLongOrNull() ?: 0L)
                if (full) {
                    newestDeleted = newestOf(ContactsContract.DeletedContacts.CONTENT_URI, ContactsContract.DeletedContacts.CONTACT_DELETED_TIMESTAMP)
                } else {
                    query(
                        ContactsContract.DeletedContacts.CONTENT_URI,
                        arrayOf(ContactsContract.DeletedContacts.CONTACT_ID, ContactsContract.DeletedContacts.CONTACT_DELETED_TIMESTAMP),
                        ContactsContract.DeletedContacts.CONTACT_DELETED_TIMESTAMP + ">?",
                        arrayOf(newestDeleted.toString()), null
                    ).use { c ->
                        while (c.moveToNext()) {
                            deleted += c.getLong(0)
                            newestDeleted = maxOf(newestDeleted, c.getLong(1))
                        }
                    }
                    if (deleted.isNotEmpty()) deleteContacts(deleted.toList())
                }

                // Safety net only: merges / account removals the logs above could miss. Not on every delta.
                val lastReconcile = if (full) now else (meta("reconciled")?.toLongOrNull() ?: 0L)
                val lastSynced = meta("syncedAt")?.toLongOrNull() ?: 0L
                val due = !full && (touched.isNotEmpty() || now - lastReconcile > RECONCILE_EVERY_MS || now - lastSynced > DELETION_LOG_MS)
                if (due) deleted += reconcile()
                if (full || due) setMeta("reconciled", now.toString())

                setMeta("since", newest.toString())
                setMeta("sinceIds", if (newestIds.size <= 2000) newestIds.joinToString(",") else "")
                setMeta("delSince", newestDeleted.toString())
                setMeta("syncedAt", now.toString())
                setMeta("fp", fp ?: "")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: Exception) {
            // Nothing was committed: the mirror keeps its previous content. Try again quietly.
            scheduleRetry()
            return false
        }
        failures = 0
        readyFlag = true
        val changed = full || touched.isNotEmpty() || deleted.isNotEmpty()
        if (changed) {
            if (full) thumbDir.listFiles()?.forEach { it.delete() } else dropThumbs((touched + deleted).toList())
            synchronized(memory) {
                memory.clear()
                version++
            }
            notifyChanged(Delta(touched, deleted, full))
        }
        return changed
    }


    private val contactColumns = arrayOf(
        ContactsContract.Contacts._ID,
        ContactsContract.Contacts.LOOKUP_KEY,
        ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
        ContactsContract.Contacts.PHOTO_THUMBNAIL_URI,
        ContactsContract.Contacts.PHOTO_URI,
        ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP,
        ContactsContract.Contacts.HAS_PHONE_NUMBER,
    )

    /**
     * The guard: compares the whole mirror with the provider (id, timestamp, name, number flag and the numbers of every
     * contact) and repairs every difference, whatever the logs, timestamps or fingerprint said. Returns true when the
     * mirror changed. Call off the main thread.
     */
    @Synchronized
    fun verify(): Boolean {
        if (!canRead() || !ready()) return false
        val changed = LinkedHashSet<Long>()
        val gone = LinkedHashSet<Long>()
        try {
            val stored = HashMap<Long, Long>()
            val storedNames = HashMap<Long, String>()
            db.rawQuery("SELECT contact_id, updated, name FROM contacts", null).use {
                while (it.moveToNext()) {
                    stored[it.getLong(0)] = it.getLong(1)
                    storedNames[it.getLong(0)] = it.getString(2) ?: ""
                }
            }
            val storedNums = HashMap<Long, HashSet<String>>()
            db.rawQuery("SELECT contact_id, key FROM numbers", null).use {
                while (it.moveToNext()) storedNums.getOrPut(it.getLong(0)) { HashSet() } += it.getString(1)
            }
            val liveNums = HashMap<Long, HashSet<String>>()
            query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.NUMBER),
            ).use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(1) ?: continue
                    if (n.none { it.isDigit() }) continue
                    liveNums.getOrPut(c.getLong(0)) { HashSet() } += PhoneKey.of(n)
                }
            }
            val seen = HashSet<Long>()
            query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.Contacts._ID,
                    ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP,
                    ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                    ContactsContract.Contacts.HAS_PHONE_NUMBER,
                ),
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    seen += id
                    val has = c.getInt(3) == 1
                    val known = stored.containsKey(id)
                    if (has) {
                        if (!known || stored[id] != c.getLong(1) || storedNames[id] != (c.getString(2) ?: "") ||
                            storedNums[id] != liveNums[id]
                        ) changed += id
                    } else if (known) {
                        changed += id
                    }
                }
            }
            stored.keys.forEach { if (it !in seen) gone += it }
        } catch (_: Exception) {
            return false
        }
        if (changed.isEmpty() && gone.isEmpty()) return false
        return repair(changed, gone)
    }

    private fun repair(touched: Set<Long>, gone: Set<Long>): Boolean {
        val removed = LinkedHashSet<Long>(gone)
        val edited = LinkedHashSet<Long>(touched)
        try {
            db.beginTransaction()
            try {
                if (gone.isNotEmpty()) deleteContacts(gone.toList())
                val insert = db.compileStatement(
                    "INSERT OR REPLACE INTO contacts(contact_id, lookup_key, name, thumb, photo, updated) VALUES(?,?,?,?,?,?)"
                )
                for (chunk in touched.toList().chunked(300)) {
                    val phoneIds = ArrayList<Long>()
                    val dropIds = ArrayList<Long>()
                    val returned = HashSet<Long>()
                    query(
                        ContactsContract.Contacts.CONTENT_URI, contactColumns,
                        ContactsContract.Contacts._ID + " IN (" + chunk.joinToString(",") + ")", null, null
                    ).use { c ->
                        while (c.moveToNext()) {
                            val id = c.getLong(0)
                            returned += id
                            if (c.getInt(6) == 1) {
                                insert.clearBindings()
                                insert.bindLong(1, id)
                                c.getString(1)?.let { insert.bindString(2, it) } ?: insert.bindNull(2)
                                insert.bindString(3, c.getString(2) ?: "")
                                c.getString(3)?.let { insert.bindString(4, it) } ?: insert.bindNull(4)
                                c.getString(4)?.let { insert.bindString(5, it) } ?: insert.bindNull(5)
                                insert.bindLong(6, c.getLong(5))
                                insert.executeInsert()
                                phoneIds += id
                            } else {
                                dropIds += id
                            }
                        }
                    }
                    deleteNumbers(chunk)
                    if (dropIds.isNotEmpty()) deleteContacts(dropIds)
                    val missing = chunk.filter { it !in returned }
                    if (missing.isNotEmpty()) {
                        deleteContacts(missing)
                        removed += missing
                        edited -= missing.toSet()
                    }
                    if (phoneIds.isNotEmpty()) writeNumbers(phoneIds)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (_: Exception) {
            scheduleRetry()
            return false
        }
        dropThumbs((edited + removed).toList())
        synchronized(memory) {
            memory.clear()
            version++
        }
        notifyChanged(Delta(edited, removed, false))
        return true
    }

    /** Runs on the caller's thread (broadcast receiver, job): the work is finished before the process can be cut. */
    fun syncBlocking(): Boolean {
        val a = runCatching { sync() }.getOrDefault(false)
        val b = runCatching { verify() }.getOrDefault(false)
        return a || b
    }

    /** Checks the address book on the cache's thread; [deep] also runs the full comparison of the guard. */
    fun guardNow(deep: Boolean = false) {
        executor.execute {
            runCatching { sync() }
            if (deep) {
                lastDeep = SystemClock.uptimeMillis()
                runCatching { verify() }
            }
        }
    }

    @Volatile private var lastDeep = 0L
    private var foreground = 0
    private val guardTick = object : Runnable {
        override fun run() {
            guardNow(SystemClock.uptimeMillis() - lastDeep > DEEP_EVERY_MS)
            if (foreground > 0) main.postDelayed(this, GUARD_EVERY_MS)
        }
    }

    private fun startGuard() {
        (app as? Application)?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {
                if (foreground++ == 0) {
                    main.removeCallbacks(guardTick)
                    main.post(guardTick)
                }
            }
            override fun onActivityResumed(a: Activity) {
                guardNow(SystemClock.uptimeMillis() - lastDeep > RESUME_DEEP_MS)
                // Switching between the suite's apps: wake the others now, so the next hop does not start a cold process.
                SuiteBridge.warmPeers(app)
            }
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {
                if (foreground > 0) foreground--
                if (foreground == 0) main.removeCallbacks(guardTick)
            }
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    private fun scheduleRetry() {
        val n = failures++
        if (n >= RETRY_DELAYS_MS.size) return
        main.postDelayed({ syncAsync() }, RETRY_DELAYS_MS[n])
    }

    private fun deleteNumbers(ids: List<Long>) {
        ids.chunked(400).forEach { chunk ->
            db.execSQL("DELETE FROM numbers WHERE contact_id IN (${chunk.joinToString(",")})")
        }
    }

    private fun deleteContacts(ids: List<Long>) {
        ids.chunked(400).forEach { chunk ->
            val list = chunk.joinToString(",")
            db.execSQL("DELETE FROM numbers WHERE contact_id IN ($list)")
            db.execSQL("DELETE FROM contacts WHERE contact_id IN ($list)")
        }
    }

    private fun writeNumbers(ids: List<Long>?) {
        val insert = db.compileStatement("INSERT OR IGNORE INTO numbers(key, contact_id, number) VALUES(?,?,?)")
        fun readRows(selection: String?) {
            query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                ),
                selection, null, null
            ).use { c ->
                while (c.moveToNext()) {
                    val number = c.getString(1) ?: continue
                    if (number.none { it.isDigit() }) continue
                    insert.clearBindings()
                    insert.bindString(1, PhoneKey.of(number))
                    insert.bindLong(2, c.getLong(0))
                    insert.bindString(3, number.trim())
                    insert.executeInsert()
                }
            }
        }
        if (ids == null) {
            readRows(null)
        } else {
            ids.chunked(300).forEach { chunk ->
                readRows(ContactsContract.CommonDataKinds.Phone.CONTACT_ID + " IN (" + chunk.joinToString(",") + ")")
            }
        }
    }

    /**
     * Full id comparison (contacts deleted, or left without numbers, that no log reported). Runs rarely.
     * Returns the ids removed. A provider that does not answer throws: it must never look like "everything is gone".
     */
    private fun reconcile(): List<Long> {
        val live = HashSet<Long>()
        query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID),
            ContactsContract.Contacts.HAS_PHONE_NUMBER + "=1", null, null
        ).use { while (it.moveToNext()) live += it.getLong(0) }
        val stored = ArrayList<Long>()
        db.rawQuery("SELECT contact_id FROM contacts", null).use { while (it.moveToNext()) stored += it.getLong(0) }
        val gone = stored.filter { it !in live }
        if (gone.isNotEmpty()) deleteContacts(gone)
        return gone
    }

    private fun dropThumbs(ids: List<Long>) {
        if (ids.isEmpty()) return
        val names = thumbDir.list() ?: return
        val set = ids.map { "${it}_" }.toHashSet()
        names.forEach { f -> if (set.contains(f.substringBefore('_') + "_")) File(thumbDir, f).delete() }
    }

    /**
     * Runs a delta sync on the cache's own thread; [onChanged] runs on the main thread when something changed.
     * Requests that arrive while one is already queued share it (they would all read the same provider state).
     */
    fun syncAsync(onChanged: (() -> Unit)? = null) {
        if (onChanged != null) synchronized(callbacks) { callbacks += onChanged }
        if (!queued.compareAndSet(false, true)) return
        executor.execute {
            queued.set(false)
            val changed = runCatching { sync() }.getOrDefault(false)
            val pending = synchronized(callbacks) { callbacks.toList().also { callbacks.clear() } }
            if (changed) pending.forEach { main.post(it) }
        }
    }

    /** Immediate sync request (own edit or a peer app's signal): cancels nothing, waits for no debounce window. */
    fun syncNow() {
        syncAsync()
        main.postDelayed({ syncAsync() }, 400L)
        main.postDelayed({ guardNow(true) }, 1_500L)
    }

    /** Called on the main thread after a sync changed the mirror, with the ids that changed. */
    fun addListener(listener: (Delta) -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: (Delta) -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyChanged(delta: Delta) {
        main.post {
            // Photos of the touched contacts are reloaded (the old image stays as a placeholder meanwhile).
            runCatching { AvatarPhotos.onContactsChanged(delta.touched + delta.deleted, delta.full) }
            listeners.forEach { runCatching { it(delta) } }
        }
    }

    /**
     * Keeps the mirror current. This is the only contacts observer of the process: a burst of provider changes becomes
     * one delta sync, started [DEBOUNCE_MS] after the last change (and at the latest [MAX_WAIT_MS] after the first one,
     * so a long contacts sync cannot postpone it forever). Everything else subscribes with [addListener].
     */
    fun watch() {
        if (watching) return
        watching = true
        val run = Runnable {
            firstPendingAt = 0L
            syncAsync()
            main.postDelayed({ guardNow(SystemClock.uptimeMillis() - lastDeep > WATCH_DEEP_MS) }, 1_200L)
        }
        val observer = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) {
                val now = SystemClock.uptimeMillis()
                if (firstPendingAt == 0L) firstPendingAt = now
                main.removeCallbacks(run)
                main.postDelayed(run, if (now - firstPendingAt >= MAX_WAIT_MS) 0L else DEBOUNCE_MS)
            }
        }
        runCatching { app.contentResolver.registerContentObserver(ContactsContract.AUTHORITY_URI, true, observer) }
        runCatching { app.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer) }
        runCatching { app.contentResolver.registerContentObserver(ContactsContract.Data.CONTENT_URI, true, observer) }
        runCatching { startGuard() }
        runCatching { ContactsJobService.schedule(app) }
        syncAsync()
        guardNow(true)
    }

    fun clearMemory() = synchronized(memory) { memory.clear() }

    companion object {
        /** Shared debounce window of the process' single contacts observer. */
        private const val DEBOUNCE_MS = 120L
        private const val MAX_WAIT_MS = 800L
        /** The full id scan is only a safety net. */
        private const val RECONCILE_EVERY_MS = 6L * 60 * 60 * 1000
        /** The provider keeps its deletion log for 30 days; after a longer pause the log cannot be trusted. */
        private const val DELETION_LOG_MS = 25L * 24 * 60 * 60 * 1000
        private val RETRY_DELAYS_MS = longArrayOf(3_000L, 10_000L, 30_000L)
        /** While an activity is visible: cheap fingerprint check every [GUARD_EVERY_MS], full comparison every [DEEP_EVERY_MS]. */
        private const val GUARD_EVERY_MS = 12_000L
        private const val DEEP_EVERY_MS = 120_000L
        /**
         * The full comparison reads every number of the address book. The fingerprint check (4 small queries) already
         * catches adds, edits and removals, so the comparison is only the safety net for merges and odd syncs.
         */
        private const val RESUME_DEEP_MS = 30_000L
        private const val WATCH_DEEP_MS = 20_000L

        @Volatile private var instance: ContactCache? = null

        fun get(context: Context): ContactCache =
            instance ?: synchronized(this) {
                instance ?: ContactCache(context.applicationContext).also { instance = it }
            }
    }
}
