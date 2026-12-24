package app.ios.messages.data

import android.Manifest
import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Telephony
import android.telephony.SmsManager

/** Thin wrapper over the Telephony provider. Column names are literals on purpose. */
class SmsRepository(private val ctx: Context) {

    private val cr get() = ctx.contentResolver
    private val attachmentLabel: String by lazy { app.ios.messages.Lang.wrap(ctx).getString(app.ios.messages.R.string.snippet_attachment) }
    private val smsUri: Uri = Uri.parse("content://sms")
    private val contactCache get() = com.iosuite.core.ContactCache.get(ctx)

    private fun has(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun canRead() = has(Manifest.permission.READ_SMS)
    fun isDefault(): Boolean {
        val role = runCatching {
            val rm = ctx.getSystemService(android.app.role.RoleManager::class.java)
            rm.isRoleAvailable(android.app.role.RoleManager.ROLE_SMS) && rm.isRoleHeld(android.app.role.RoleManager.ROLE_SMS)
        }.getOrDefault(false)
        return role || Telephony.Sms.getDefaultSmsPackage(ctx) == ctx.packageName
    }
    /**
     * Delta-syncs the shared contact cache. Cheap when nothing changed (fingerprint check inside the cache).
     * The full comparison of the guard is not run here: the cache schedules it itself on resume and on a timer.
     * Returns true when the mirror changed.
     */
    fun syncContacts(): Boolean = contactCache.sync()

    /** Bumped by the cache every time its content changed; compare with the value seen at the last reload. */
    fun contactsVersion(): Int = contactCache.version

    /** Cache-only lookup: safe on the main thread. Returns null when the name is unknown or not loaded yet. */
    fun cachedName(address: String): String? = contactCache.peek(address)?.name

    fun cachedPhoto(address: String): String? = contactCache.peek(address)?.thumb

    fun contactName(address: String): String? = if (has(Manifest.permission.READ_CONTACTS)) contactCache.find(address)?.name else null

    fun contactPhoto(address: String): String? = if (has(Manifest.permission.READ_CONTACTS)) contactCache.find(address)?.thumb else null

    /** Main-thread friendly: cache hit, else one indexed query. */
    fun quickName(address: String): String? = contactName(address)

    fun conversations(): List<Conversation> {
        if (!canRead()) return emptyList()
        val fast = try { fastConversations() } catch (e: Exception) { null }
        val list = if (!fast.isNullOrEmpty()) fast else slowConversations()
        return withSubIds(list)
    }

    /** thread -> (date of the newest message when we looked, SIM of that message). */
    private val subCache = HashMap<Long, Pair<Long, Int>>()

    /**
     * Tags each thread with the SIM of its newest message (needs the sub_id column).
     * Old code scanned the whole SMS table on every refresh; now each thread is queried once and
     * again only when its newest-message date changed.
     */
    private var simCountAt = 0L
    private var simCount = 0

    /** More than one SIM is active (or unknown because the phone permission is missing). One query per thread is skipped otherwise. */
    private fun multiSim(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (simCountAt == 0L || now - simCountAt > 30_000L) {
            simCount = runCatching { Sims.list(ctx).size }.getOrDefault(0)
            simCountAt = now
        }
        return simCount > 1 || (simCount == 0 && !has(Manifest.permission.READ_PHONE_STATE))
    }

    private fun withSubIds(list: List<Conversation>): List<Conversation> {
        if (list.isEmpty() || !multiSim()) return list
        return try {
            val stale = HashMap<Long, Long>()
            synchronized(subCache) {
                for (c in list) if (c.threadId >= 0 && subCache[c.threadId]?.first != c.date) stale[c.threadId] = c.date
            }
            if (stale.size > SUB_BULK_MIN) loadSubs(stale)
            val out = ArrayList<Conversation>(list.size)
            for (c in list) {
                if (c.threadId < 0) { out += c; continue }
                val cached = synchronized(subCache) { subCache[c.threadId] }
                val sid = if (cached != null && cached.first == c.date) cached.second else {
                    var found = -1
                    cr.query(
                        smsUri, arrayOf("sub_id"), "thread_id=?", arrayOf(c.threadId.toString()),
                        "date DESC LIMIT 1"
                    )?.use { q -> if (q.moveToFirst()) found = q.getInt(0) }
                    synchronized(subCache) { subCache[c.threadId] = c.date to found }
                    found
                }
                out += if (sid >= 0) c.copy(subId = sid) else c
            }
            out
        } catch (_: Exception) {
            list
        }
    }

    private fun loadSubs(wanted: HashMap<Long, Long>) {
        cr.query(smsUri, arrayOf("thread_id", "sub_id"), null, null, "date DESC")?.use { q ->
            var scanned = 0
            while (wanted.isNotEmpty() && scanned < SUB_SCAN_LIMIT && q.moveToNext()) {
                scanned++
                val tid = q.getLong(0)
                val date = wanted.remove(tid) ?: continue
                val sub = q.getInt(1)
                synchronized(subCache) { subCache[tid] = date to sub }
            }
            if (scanned < SUB_SCAN_LIMIT) {
                synchronized(subCache) { wanted.forEach { (tid, date) -> subCache[tid] = date to -1 } }
            }
        }
    }

    /** Uses the thread table (one row per conversation) instead of scanning every SMS. */
    private fun fastConversations(): List<Conversation> {
        val addrs = HashMap<Long, String>()
        cr.query(Uri.parse("content://mms-sms/canonical-addresses"), arrayOf("_id", "address"), null, null, null)
            ?.use { c -> while (c.moveToNext()) addrs[c.getLong(0)] = c.getString(1) ?: "" }
        val unread = HashMap<Long, Int>()
        cr.query(smsUri, arrayOf("thread_id"), "read=0 AND type=1", null, null)
            ?.use { c -> while (c.moveToNext()) { val t = c.getLong(0); unread[t] = (unread[t] ?: 0) + 1 } }
        try {
            cr.query(Uri.parse("content://mms"), arrayOf("thread_id"), "read=0 AND msg_box=1 AND m_type=132", null, null)
                ?.use { c -> while (c.moveToNext()) { val t = c.getLong(0); unread[t] = (unread[t] ?: 0) + 1 } }
        } catch (_: Exception) {
        }
        val out = ArrayList<Conversation>()
        cr.query(
            Uri.parse("content://mms-sms/conversations?simple=true"),
            arrayOf("_id", "date", "recipient_ids", "snippet"),
            null, null, "date DESC"
        )?.use { c ->
            while (c.moveToNext()) {
                val tid = c.getLong(0)
                val list = (c.getString(2) ?: "").trim().split(" ")
                    .mapNotNull { it.toLongOrNull() }.mapNotNull { addrs[it] }
                if (list.isEmpty()) continue
                val names = list.map { contactName(it) }
                out += Conversation(
                    tid, list[0], list.indices.joinToString(", ") { names[it] ?: list[it] },
                    (c.getString(3) ?: "").ifBlank { attachmentLabel }, c.getLong(1), unread[tid] ?: 0,
                    names[0] != null,
                    photo = if (list.size == 1) contactPhoto(list[0]) else null
                )
            }
        }
        return out
    }

    /**
     * One conversation (snippet, date, unread count, name, photo) without touching the others.
     * Null when the thread cannot be read this way: the caller then falls back to a full reload.
     */
    fun conversation(threadId: Long): Conversation? {
        if (!canRead() || threadId < 0) return null
        return try {
            var recipients: List<Long> = emptyList()
            var date = 0L
            var snippet = ""
            var found = false
            cr.query(
                Uri.parse("content://mms-sms/conversations?simple=true"),
                arrayOf("_id", "date", "recipient_ids", "snippet"),
                "_id=?", arrayOf(threadId.toString()), null
            )?.use { c ->
                if (c.moveToFirst()) {
                    found = true
                    date = c.getLong(1)
                    recipients = (c.getString(2) ?: "").trim().split(" ").mapNotNull { it.toLongOrNull() }
                    snippet = c.getString(3) ?: ""
                }
            }
            if (!found || recipients.isEmpty()) return null
            val addrs = ArrayList<String>()
            cr.query(
                Uri.parse("content://mms-sms/canonical-addresses"), arrayOf("_id", "address"),
                "_id IN (" + recipients.joinToString(",") + ")", null, null
            )?.use { c -> while (c.moveToNext()) c.getString(1)?.let { addrs += it } }
            if (addrs.isEmpty()) return null
            var unread = 0
            cr.query(smsUri, arrayOf("_id"), "thread_id=? AND read=0 AND type=1", arrayOf(threadId.toString()), null)
                ?.use { unread += it.count }
            try {
                cr.query(
                    Uri.parse("content://mms"), arrayOf("_id"),
                    "thread_id=? AND read=0 AND msg_box=1 AND m_type=132", arrayOf(threadId.toString()), null
                )?.use { unread += it.count }
            } catch (_: Exception) {
            }
            val first = addrs[0]
            val list = Conversation(
                threadId, first, addrs.joinToString(", ") { contactName(it) ?: it },
                snippet.ifBlank { attachmentLabel }, date, unread,
                contactName(first) != null,
                photo = if (addrs.size == 1) contactPhoto(first) else null
            )
            withSubIds(listOf(list)).firstOrNull()
        } catch (_: Exception) {
            null
        }
    }

    private fun slowConversations(): List<Conversation> {
        val map = LinkedHashMap<Long, Conversation>()
        val unread = HashMap<Long, Int>()
        cr.query(
            smsUri,
            arrayOf("thread_id", "address", "body", "date", "type", "read"),
            null, null, "date DESC"
        )?.use { c ->
            val iT = c.getColumnIndexOrThrow("thread_id")
            val iA = c.getColumnIndexOrThrow("address")
            val iB = c.getColumnIndexOrThrow("body")
            val iD = c.getColumnIndexOrThrow("date")
            val iType = c.getColumnIndexOrThrow("type")
            val iRead = c.getColumnIndexOrThrow("read")
            while (c.moveToNext()) {
                val tid = c.getLong(iT)
                if (c.getInt(iType) == TYPE_INBOX && c.getInt(iRead) == 0) {
                    unread[tid] = (unread[tid] ?: 0) + 1
                }
                if (!map.containsKey(tid)) {
                    val addr = c.getString(iA) ?: ""
                    map[tid] = Conversation(
                        tid, addr, contactName(addr) ?: addr,
                        c.getString(iB) ?: "", c.getLong(iD), 0,
                        contactName(addr) != null,
                        photo = contactPhoto(addr)
                    )
                }
            }
        }
        return map.values.map { it.copy(unread = unread[it.threadId] ?: 0) }
    }

    /**
     * Phone numbers of the address book for the contact picker. Served from the shared cache (which is delta-synced),
     * so a contact edit no longer re-reads the whole provider. Null = temporarily unavailable: the caller keeps the
     * list it already has instead of showing an empty one.
     */
    fun contacts(): List<Contact>? {
        if (!has(Manifest.permission.READ_CONTACTS)) return emptyList()
        contactCache.rows()?.let { rows -> return rows.map { Contact(it.contactId, it.name, it.number, it.thumb) } }
        // Cache not built yet (first run): one direct query.
        val out = ArrayList<Contact>()
        val seen = HashSet<String>()
        return try {
            val c = cr.query(
                Phone.CONTENT_URI,
                arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME, Phone.NUMBER, Phone.PHOTO_THUMBNAIL_URI),
                null, null, Phone.DISPLAY_NAME + " COLLATE LOCALIZED ASC"
            ) ?: return null
            c.use {
                while (it.moveToNext()) {
                    val name = it.getString(1) ?: continue
                    val num = it.getString(2) ?: continue
                    val key = it.getLong(0).toString() + "|" + num.filter { ch -> ch.isDigit() }.takeLast(9)
                    if (seen.add(key)) out += Contact(it.getLong(0), name, num.trim(), it.getString(3))
                }
            }
            out
        } catch (_: Exception) {
            null
        }
    }

    fun messages(threadId: Long): List<Message> {
        if (!canRead()) return emptyList()
        var out = ArrayList<Message>()
        try {
            smsMessages(threadId, true, out)
        } catch (e: Exception) {
            // Some devices have no sub_id column.
            out = ArrayList()
            smsMessages(threadId, false, out)
        }
        try {
            try {
                mmsMessages(threadId, true, out)
            } catch (e: Exception) {
                mmsMessages(threadId, false, out)
            }
        } catch (_: Exception) {
        }
        // Each source is cut to its newest rows. When one source hit its cap, rows of the other source that are older
        // than the oldest row it returned would sit in the thread with a hole before them: drop those.
        val smsRows = out.filter { it.id >= 0 }
        val mmsRows = out.filter { it.id < 0 }
        var floor = Long.MIN_VALUE
        if (smsRows.size >= SMS_WINDOW) floor = maxOf(floor, smsRows.minOf { it.date })
        if (mmsRows.size >= MMS_WINDOW) floor = maxOf(floor, mmsRows.minOf { it.date })
        if (floor != Long.MIN_VALUE) out.removeAll { it.date < floor }
        out.sortBy { it.date }
        return out
    }

    /** Newest [limit] text messages of a thread, oldest first: a cheap query for the long-press preview. */
    fun recentSms(threadId: Long, limit: Int): List<Message> {
        if (!canRead()) return emptyList()
        var out = ArrayList<Message>()
        try {
            smsMessages(threadId, true, out, limit)
        } catch (e: Exception) {
            out = ArrayList()
            smsMessages(threadId, false, out, limit)
        }
        out.sortBy { it.date }
        return out
    }

    private fun smsMessages(threadId: Long, withSub: Boolean, out: MutableList<Message>, limit: Int = SMS_WINDOW) {
        val cols = if (withSub) arrayOf("_id", "body", "date", "type", "read", "sub_id")
        else arrayOf("_id", "body", "date", "type", "read")
        cr.query(
            smsUri, cols,
            "thread_id=?", arrayOf(threadId.toString()), "date DESC LIMIT $limit"
        )?.use { c ->
            while (c.moveToNext()) {
                val type = c.getInt(3)
                out += Message(
                    id = c.getLong(0),
                    body = c.getString(1) ?: "",
                    date = c.getLong(2),
                    mine = type != TYPE_INBOX,
                    read = c.getInt(4) != 0,
                    subId = if (withSub) c.getInt(5) else -1,
                    failed = type == TYPE_FAILED,
                    sending = type == TYPE_OUTBOX || type == TYPE_QUEUED
                )
            }
        }
    }

    private class MmsRow(val id: Long, val date: Long, val box: Int, val read: Int, val sub: Int)

    private fun mmsMessages(threadId: Long, withSub: Boolean, out: MutableList<Message>) {
        val mmsCols = if (withSub) arrayOf("_id", "date", "msg_box", "read", "sub_id")
        else arrayOf("_id", "date", "msg_box", "read")
        val rows = ArrayList<MmsRow>()
        cr.query(
            Uri.parse("content://mms"),
            mmsCols,
            "thread_id=? AND (m_type=128 OR m_type=132)", arrayOf(threadId.toString()), "date DESC LIMIT $MMS_WINDOW"
        )?.use { c ->
            while (c.moveToNext()) {
                rows += MmsRow(c.getLong(0), c.getLong(1), c.getInt(2), c.getInt(3), if (withSub) c.getInt(4) else -1)
            }
        }
        if (rows.isEmpty()) return
        // One query for the parts of all messages (was: one query per message = up to 100 round trips).
        val texts = HashMap<Long, ArrayList<String>>()
        val images = HashMap<Long, ArrayList<String>>()
        cr.query(
            Uri.parse("content://mms/part"),
            arrayOf("mid", "_id", "ct", "text"),
            "mid IN (" + rows.joinToString(",") { it.id.toString() } + ")", null, "_id ASC"
        )?.use { pc ->
            while (pc.moveToNext()) {
                val mid = pc.getLong(0)
                val ct = pc.getString(2) ?: ""
                when {
                    ct == "text/plain" -> pc.getString(3)?.let { texts.getOrPut(mid) { ArrayList() } += it }
                    ct.startsWith("image/") -> images.getOrPut(mid) { ArrayList() } += "content://mms/part/" + pc.getLong(1)
                }
            }
        }
        for (r in rows) {
            out += Message(
                id = -r.id,
                body = (texts[r.id] ?: emptyList<String>()).joinToString("\n"),
                date = r.date * 1000L,
                mine = r.box != 1,
                read = r.read != 0,
                images = images[r.id] ?: emptyList(),
                subId = r.sub,
                failed = r.box == 5,
                sending = r.box == 4
            )
        }
    }

    class Stored(val ok: Boolean, val threadId: Long?)

    /**
     * Writes one incoming SMS to the provider. Up to three attempts (the provider can be busy right after boot or
     * while it migrates); never throws. [Stored.ok] is false only when the message is NOT in the store.
     */
    fun storeIncoming(address: String, body: String, whenMs: Long, sentMs: Long, subId: Int): Stored {
        val v = ContentValues().apply {
            put("address", address)
            put("body", body)
            put("date", whenMs)
            put("date_sent", sentMs)
            put("read", 0)
            put("seen", 0)
            put("type", TYPE_INBOX)
            if (subId >= 0) put("sub_id", subId)
        }
        var row: Uri? = null
        for (attempt in 0 until 3) {
            row = try {
                cr.insert(Uri.parse("content://sms/inbox"), v)
            } catch (e: Exception) {
                android.util.Log.w("IosMessages", "sms insert attempt ${attempt + 1} failed", e)
                null
            }
            if (row != null) break
            if (attempt < 2) try { Thread.sleep(150L shl attempt) } catch (_: InterruptedException) { break }
        }
        if (row == null) return Stored(false, null)
        var tid: Long? = null
        try {
            cr.query(row, arrayOf("thread_id"), null, null, null)?.use {
                if (it.moveToFirst()) tid = it.getLong(0).takeIf { t -> t >= 0 }
            }
        } catch (_: Exception) {
        }
        return Stored(true, tid)
    }

    fun threadIdFor(address: String): Long = Telephony.Threads.getOrCreateThreadId(ctx, address)

    /** Sends an SMS through [subId] (or the system default when -1). */
    fun send(address: String, body: String, subId: Int = -1, replaces: Long? = null) {
        val sm = Sims.manager(ctx, subId)
        val parts = sm.divideMessage(body)
        // The default SMS app writes the message itself: first as "outbox", then the sent-receiver
        // flips it to "sent" or "failed" when the radio answers.
        var rowId = -1L
        if (isDefault()) {
            val v = ContentValues().apply {
                put("address", address)
                put("body", body)
                put("date", System.currentTimeMillis())
                put("read", 1)
                put("type", TYPE_OUTBOX)
                if (subId >= 0) put("sub_id", subId)
            }
            rowId = try {
                cr.insert(Uri.parse("content://sms/outbox"), v)?.let { ContentUris.parseId(it) } ?: -1L
            } catch (_: Exception) {
                -1L
            }
        }
        if (rowId >= 0 && replaces != null) deleteMessage(replaces)
        val sentIntents = ArrayList<PendingIntent?>()
        for (i in parts.indices) {
            sentIntents += if (rowId >= 0) {
                PendingIntent.getBroadcast(
                    ctx,
                    (rowId * 16 + i).toInt(),
                    Intent(ctx, app.ios.messages.SmsSentReceiver::class.java)
                        .putExtra("sms_id", rowId)
                        .putExtra("address", address)
                        .putExtra("sub_id", subId),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            } else null
        }
        try {
            if (parts.size > 1) {
                sm.sendMultipartTextMessage(address, null, parts, sentIntents, null)
            } else {
                sm.sendTextMessage(address, null, body, sentIntents.firstOrNull(), null)
            }
        } catch (e: Exception) {
            if (rowId >= 0) setType(rowId, TYPE_FAILED)
            throw e
        }
    }

    fun setType(id: Long, type: Int) {
        try {
            cr.update(Uri.parse("content://sms/$id"), ContentValues().apply { put("type", type) }, null, null)
        } catch (_: Exception) {
        }
    }

    fun sendMms(address: String, body: String, image: Uri?, subId: Int = -1) {
        Mms.send(ctx, address, body, image, subId)
    }

    fun markRead(threadId: Long) {
        if (!isDefault()) return
        val v = ContentValues().apply { put("read", 1); put("seen", 1) }
        try {
            cr.update(smsUri, v, "thread_id=? AND read=0", arrayOf(threadId.toString()))
        } catch (_: Exception) {
        }
        try {
            cr.update(Uri.parse("content://mms"), v, "thread_id=? AND read=0", arrayOf(threadId.toString()))
        } catch (_: Exception) {
        }
    }

    /** Newest unread incoming SMS of a thread, oldest first: (body, time). Used to rebuild a notification after the process restarted. */
    fun recentUnread(threadId: Long, limit: Int): List<Pair<String, Long>> {
        if (!canRead()) return emptyList()
        val out = ArrayList<Pair<String, Long>>()
        try {
            cr.query(
                smsUri, arrayOf("body", "date"), "thread_id=? AND read=0 AND type=1", arrayOf(threadId.toString()),
                "date DESC LIMIT $limit"
            )?.use { c -> while (c.moveToNext()) out += (c.getString(0) ?: "") to c.getLong(1) }
        } catch (_: Exception) {
        }
        out.reverse()
        return out
    }

    /** Marks the newest incoming message of the thread as unread (iOS "Mark as Unread"). */
    fun markUnread(threadId: Long) {
        if (!isDefault()) return
        try {
            var id = -1L
            cr.query(
                smsUri, arrayOf("_id"), "thread_id=? AND type=1", arrayOf(threadId.toString()), "date DESC LIMIT 1"
            )?.use { if (it.moveToFirst()) id = it.getLong(0) }
            if (id >= 0) {
                val v = ContentValues().apply { put("read", 0); put("seen", 0) }
                cr.update(smsUri, v, "_id=?", arrayOf(id.toString()))
            }
        } catch (_: Exception) {
        }
    }

    /** "Keep Messages": removes anything older than [days] days. Only runs as the default SMS app. */
    fun deleteOlderThan(days: Int) {
        if (days <= 0 || !isDefault()) return
        val cutoff = System.currentTimeMillis() - days * 24L * 60 * 60 * 1000
        try {
            cr.delete(smsUri, "date < ?", arrayOf(cutoff.toString()))
        } catch (_: Exception) {
        }
        try {
            cr.delete(Uri.parse("content://mms"), "date < ?", arrayOf((cutoff / 1000).toString()))
        } catch (_: Exception) {
        }
    }

    fun deleteThread(threadId: Long) {
        if (!isDefault()) return
        try {
            cr.delete(Uri.parse("content://mms-sms/conversations/$threadId"), null, null)
        } catch (_: Exception) {
        }
    }

    fun deleteMessage(id: Long) {
        if (!isDefault()) return
        try {
            if (id < 0) cr.delete(Uri.parse("content://mms/${-id}"), null, null)
            else cr.delete(Uri.parse("content://sms/$id"), null, null)
        } catch (_: Exception) {
        }
    }

    companion object {
        const val TYPE_INBOX = 1
        const val TYPE_SENT = 2
        const val TYPE_OUTBOX = 4
        const val TYPE_FAILED = 5
        const val TYPE_QUEUED = 6
        private const val SMS_WINDOW = 300
        private const val MMS_WINDOW = 100
        private const val SUB_BULK_MIN = 8
        private const val SUB_SCAN_LIMIT = 20_000
    }
}
