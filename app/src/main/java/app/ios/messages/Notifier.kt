package app.ios.messages

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.content.LocusId
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.net.Uri
import android.provider.Settings
import java.util.concurrent.ConcurrentHashMap
import app.ios.messages.data.Otp
import app.ios.messages.data.Prefs
import app.ios.messages.data.SimInfo
import app.ios.messages.data.Sims
import app.ios.messages.data.SmsRepository
import com.iosuite.core.SuiteBridge
import com.iosuite.core.SuiteNotif

/**
 * Notifications are fully owned by Android: the app creates normal channels (messages, verification codes,
 * delivery problems) and never overrides sound, vibration, pop-up, lock-screen visibility or Do Not Disturb.
 * Everything the user wants to change lives in the system's notification settings for this app.
 */
private object SharedRepo {
    @Volatile private var repo: SmsRepository? = null

    fun get(ctx: Context): SmsRepository =
        repo ?: synchronized(this) { repo ?: SmsRepository(ctx.applicationContext).also { repo = it } }
}

object Notifier {
    const val KEY_REPLY = "reply_text"
    const val CH_MESSAGES = "messages_v5"
    const val CH_CODES = "codes_v5"
    const val CH_FAILED = "failed_v3"
    private const val GROUP = "app.ios.messages.GROUP"
    private const val SUMMARY_ID = 0x5A11
    private const val MAX_LINES = 8

    /** Conversation key -> recent lines. The key ignores "+966", spaces and dashes (same person = one notification). */
    private val history = HashMap<String, ArrayList<Pair<String, Long>>>()

    @Volatile private var channelsReady = false

    /** Ids of the conversation notifications this app has posted and that are still showing (no binder call needed to ask). */
    private val posted: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    @Volatile private var seeded = false

    private var simsAt = 0L
    private var simsCache: List<SimInfo> = emptyList()

    /** SIM list for the "SIM 2" sub-text: cached for 30 s so a burst of messages does not hit the telephony binder each time. */
    private fun simsCached(ctx: Context): List<SimInfo> = synchronized(this) {
        val now = System.currentTimeMillis()
        if (now - simsAt > 30_000L) {
            simsCache = runCatching { Sims.list(ctx) }.getOrDefault(emptyList())
            simsAt = now
        }
        simsCache
    }

    /** One-time (per process) look at what is already on screen, so a restarted process still knows its own notifications. */
    private fun seedPosted(nm: NotificationManager) {
        if (seeded) return
        synchronized(this) {
            if (seeded) return
            runCatching {
                nm.activeNotifications.forEach { if (it.id != SUMMARY_ID && it.notification.group == GROUP) posted.add(it.id) }
            }
            seeded = true
        }
    }

    private val shortcutAt = HashMap<String, Long>()
    private const val SHORTCUT_GAP_MS = 30L * 60L * 1000L

    /** Same number written two ways must map to the same notification id. */
    private fun nid(address: String): Int = Prefs.keyOf(address).hashCode()

    private fun open(ctx: Context, address: String): PendingIntent {
        val open = Intent(ctx, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse("smsto:" + Uri.encode(address))
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            ctx, nid(address), open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    @Volatile private var channelsCheckedAt = 0L

    fun ensureChannels(ctx: Context): NotificationManager {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val now = android.os.SystemClock.elapsedRealtime()
        if (channelsReady && now - channelsCheckedAt < 60_000L) return nm
        if (channelsReady && nm.getNotificationChannel(CH_MESSAGES) != null) {
            channelsCheckedAt = now
            return nm
        }
        val lc = Lang.wrap(ctx)
        val prefs = Prefs(ctx)
        if (prefs.notifChannelVersion < 5) {
            // Older builds left one channel behind for every sound / vibration / pop-up combination.
            val keep = setOf(CH_MESSAGES, CH_CODES, CH_FAILED)
            nm.notificationChannels.forEach { ch ->
                val legacy = ch.id.startsWith("messages") || ch.id.startsWith("codes") ||
                    ch.id.startsWith("quiet") || ch.id.startsWith("failed")
                if (ch.id !in keep && legacy) runCatching { nm.deleteNotificationChannel(ch.id) }
            }
            prefs.notifChannelVersion = 5
        }
        // createNotificationChannel on an existing channel only refreshes its name / description,
        // which keeps them in the app language while leaving the user's own sound / vibration choices alone.
        SuiteNotif.ensureGroup(lc)
        nm.createNotificationChannel(messageChannel(CH_MESSAGES, lc.getString(R.string.messages), lc.getString(R.string.ch_messages_desc), lc))
        nm.createNotificationChannel(messageChannel(CH_CODES, lc.getString(R.string.ch_codes), lc.getString(R.string.ch_codes_desc), lc))
        nm.createNotificationChannel(
            SuiteNotif.inGroup(NotificationChannel(CH_FAILED, lc.getString(R.string.ch_failed), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = lc.getString(R.string.ch_failed_desc)
                setShowBadge(false)
            })
        )
        channelsReady = true
        channelsCheckedAt = now
        return nm
    }

    /** Starting values only: from then on the user's choice in Android settings wins. */
    private fun messageChannel(id: String, name: String, desc: String, lc: Context): NotificationChannel =
        SuiteNotif.inGroup(NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH)).apply {
            description = desc
            // The system's own default notification tone: it follows whatever tone the user picks in Android settings,
            // and the user can still change sound / vibration / pop-up for this channel there.
            setSound(
                Settings.System.DEFAULT_NOTIFICATION_URI,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            enableVibration(true)
            enableLights(true)
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

    private fun allowed(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Opens Android's own notification settings page for this app (sound, pop-up, lock screen, Do Not Disturb...). */
    fun systemSettingsIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)

    /** Opens the system page of one channel (messages / codes) straight on its sound, vibration and pop-up options. */
    fun channelSettingsIntent(ctx: Context, channelId: String = CH_MESSAGES): Intent =
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, channelId)

    fun show(
        ctx: Context, address: String, body: String, subId: Int = -1, knownThread: Long? = null,
        whenMs: Long = System.currentTimeMillis()
    ) {
        if (!allowed(ctx)) return
        val prefs = Prefs(ctx)
        val repo = SharedRepo.get(ctx)
        val tid = knownThread ?: runCatching { repo.threadIdFor(address) }.getOrNull()
        if (tid != null && tid in prefs.muted) return
        // The conversation is on screen right now: the message is already visible (and gets marked read).
        if (AppState.foreground && AppState.openKey == prefs.key(address)) return

        // Post first: only what is already in memory is used for the title and photo (no database, no provider).
        // Name and photo are resolved afterwards and the notification is refreshed silently.
        val quick = repo.cachedName(address)
        val key0 = prefs.key(address)
        val firstOfConversation = synchronized(history) { history[key0].isNullOrEmpty() }
        post(ctx, address, body, subId, tid, quick ?: address, repo.cachedPhoto(address), append = true, alert = true, msgTime = whenMs, seedHistory = false)
        if (MissedState.get(ctx, prefs.key(address)) != null) {
            // The missed call is now part of this notification: the Phone app drops its own.
            SuiteBridge.send(ctx, SuiteBridge.PKG_PHONE, SuiteBridge.ACTION_ABSORBED) { putExtra(SuiteBridge.EXTRA_NUMBER, address) }
        }
        if (quick == null || firstOfConversation) {
            Work.run {
                val full = runCatching { repo.contactName(address) }.getOrNull() ?: quick ?: address
                if (nid(address) !in posted) return@run
                post(ctx, address, body, subId, tid, full, runCatching { repo.contactPhoto(address) }.getOrNull(), append = false, alert = false, msgTime = whenMs, seedHistory = true)
            }
        }
    }

    private fun post(
        ctx: Context, address: String, body: String, subId: Int, tid: Long?,
        title: String, photo: String?, append: Boolean, alert: Boolean,
        msgTime: Long = System.currentTimeMillis(),
        seedHistory: Boolean = false
    ) {
        val prefs = Prefs(ctx)
        val repo = SharedRepo.get(ctx)
        val nm = ensureChannels(ctx)
        seedPosted(nm)
        val lc = Lang.wrap(ctx)
        val id = nid(address)
        val code = Otp.extract(body)
        val key = prefs.key(address)

        // Fresh process: earlier unread lines are rebuilt from the message store. That query is skipped on the
        // first (alerting) post so the notification is never waiting for the provider; the silent follow-up
        // post merges the lines in afterwards. The query runs outside the lock.
        val historyEmpty = synchronized(history) { history[key].isNullOrEmpty() }
        val doSeed = seedHistory || (!append && historyEmpty)
        val seed = if (doSeed && tid != null && tid >= 0) runCatching { repo.recentUnread(tid, MAX_LINES) }.getOrNull() else null
        val lines = synchronized(history) {
            val l = history.getOrPut(key) { ArrayList() }
            seed?.forEach { sl -> if (l.none { it.first == sl.first && it.second == sl.second }) l.add(sl) }
            if (seed != null) l.sortBy { it.second }
            // Two identical texts are two messages. The only thing that must not be added twice is the very same
            // message (same text AND same store timestamp), which a process restart can read back from the provider.
            if (append && l.none { it.first == body && it.second == msgTime }) l.add(body to msgTime)
            if (l.isEmpty()) l.add(body to msgTime)
            l.sortBy { it.second }
            while (l.size > MAX_LINES) l.removeAt(0)
            ArrayList(l)
        }
        // A missed call from the same number (reported by the Phone app) shows up as one more line of the same conversation.
        val allLines = (lines + MissedState.lines(ctx, key)).sortedBy { it.second }.takeLast(MAX_LINES)

        val photoIcon = avatar(ctx, photo)
        val sender = Person.Builder().setName(title).setKey(key).apply { if (photoIcon != null) setIcon(photoIcon) }.build()
        val shortcutId = "chat_" + key
        val nowMs = System.currentTimeMillis()
        val pushShortcut = synchronized(shortcutAt) {
            val last = shortcutAt[shortcutId] ?: 0L
            if (nowMs - last > SHORTCUT_GAP_MS) { shortcutAt[shortcutId] = nowMs; true } else false
        }
        if (pushShortcut) publishShortcut(ctx, shortcutId, title, sender, photoIcon, address)
        val style = SuiteNotif.messagingStyle(SuiteNotif.me(lc), sender, allLines.map { SuiteNotif.Line(it.first, it.second) })

        // What the lock screen shows when the user keeps "hide sensitive content" on in Android settings.
        val public = Notification.Builder(ctx, if (code != null) CH_CODES else CH_MESSAGES)
            .setSmallIcon(SuiteNotif.smallIcon).setColor(SuiteNotif.ACCENT)
            .setContentTitle(lc.getString(R.string.messages))
            .setContentText(lc.getString(R.string.notif_new_message))
            .build()

        val b = Notification.Builder(ctx, if (code != null) CH_CODES else CH_MESSAGES)
            .setSmallIcon(SuiteNotif.smallIcon).setColor(SuiteNotif.ACCENT)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(style)
            .setContentIntent(open(ctx, address))
            .setDeleteIntent(dismissed(ctx, address))
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setGroup(GROUP)
            .setAutoCancel(true)
            .setWhen(allLines.last().second)
            .setShowWhen(true)
            .setOnlyAlertOnce(!alert)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setShortcutId(shortcutId)
            .setLocusId(LocusId(shortcutId))

        if (subId >= 0) {
            val sims = simsCached(ctx)
            if (sims.size > 1) sims.firstOrNull { it.subId == subId }?.let { b.setSubText(it.label) }
        }

        if (code != null) {
            val copy = PendingIntent.getBroadcast(
                ctx, id,
                Intent(ctx, CopyCodeReceiver::class.java)
                    .putExtra("code", code)
                    .putExtra("notif_id", id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            b.addAction(Notification.Action.Builder(null, lc.getString(R.string.notif_copy_code, code), copy).build())
        }

        if (tid != null) {
            val read = PendingIntent.getBroadcast(
                ctx, id xor 0x1111,
                Intent(ctx, MarkReadReceiver::class.java)
                    .putExtra("thread_id", tid)
                    .putExtra("address", address)
                    .putExtra("notif_id", id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            b.addAction(
                Notification.Action.Builder(null, lc.getString(R.string.mark_as_read), read)
                    .setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ)
                    .build()
            )
        }

        if (repo.isDefault()) {
            val input = RemoteInput.Builder(KEY_REPLY).setLabel(lc.getString(R.string.notif_reply_hint)).build()
            val reply = PendingIntent.getBroadcast(
                ctx, id xor 0x2222,
                Intent(ctx, ReplyReceiver::class.java)
                    .putExtra("address", address)
                    .putExtra("sub_id", subId)
                    .putExtra("thread_id", tid ?: -1L)
                    .putExtra("notif_id", id),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val action = Notification.Action.Builder(null, lc.getString(R.string.notif_reply), reply)
                .addRemoteInput(input)
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
                .setAllowGeneratedReplies(true)
                .build()
            b.addAction(action)
        }

        try {
            nm.notify(id, b.build())
            posted.add(id)
            if (alert) postSummary(ctx, nm)
        } catch (e: Throwable) {
            android.util.Log.e("IosMessages", "notify failed", e)
        }
    }

    private val avatarCache = object : LinkedHashMap<String, Icon>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Icon>?): Boolean = size > 24
    }

    private fun avatar(ctx: Context, photo: String?): Icon? {
        if (photo.isNullOrEmpty()) return null
        synchronized(avatarCache) { avatarCache[photo]?.let { return it } }
        val made = decodeAvatar(ctx, photo)
        if (made != null) synchronized(avatarCache) { avatarCache[photo] = made }
        return made
    }

    fun clearAvatars() = synchronized(avatarCache) { avatarCache.clear() }

    private fun decodeAvatar(ctx: Context, photo: String): Icon? {
        return runCatching {
            val uri = Uri.parse(photo)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 128 && bounds.outHeight / (sample * 2) >= 128) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?.let { Icon.createWithBitmap(it) }
        }.getOrNull()
    }

    private fun publishShortcut(ctx: Context, id: String, title: String, person: Person, icon: Icon?, address: String) {
        runCatching {
            val sm = ctx.getSystemService(ShortcutManager::class.java) ?: return@runCatching
            val intent = Intent(ctx, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(Uri.parse("smsto:" + Uri.encode(address)))
            val info = ShortcutInfo.Builder(ctx, id)
                .setShortLabel(title)
                .setLongLived(true)
                .setPerson(person)
                .setIntent(intent)
                .apply { if (icon != null) setIcon(icon) }
                .build()
            sm.pushDynamicShortcut(info)
        }
    }

    private fun dismissed(ctx: Context, address: String): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, nid(address) xor 0x3333,
            Intent(ctx, NotificationDismissedReceiver::class.java).putExtra("address", address),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    @Volatile private var summaryCount = 0

    private fun postSummary(ctx: Context, nm: NotificationManager) {
        val active = posted.size
        if (active < 2) {
            if (active == 0 && summaryCount != 0) nm.cancel(SUMMARY_ID)
            summaryCount = 0
            return
        }
        if (active == summaryCount) return
        summaryCount = active
        val lc = Lang.wrap(ctx)
        val label = lc.getString(R.string.notif_conversations, active)
        val open = PendingIntent.getActivity(
            ctx, SUMMARY_ID, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val summary = Notification.Builder(ctx, CH_MESSAGES)
            .setSmallIcon(SuiteNotif.smallIcon).setColor(SuiteNotif.ACCENT)
            .setContentTitle(lc.getString(R.string.messages))
            .setContentText(label)
            .setStyle(Notification.InboxStyle().setSummaryText(label))
            .setGroup(GROUP)
            .setGroupSummary(true)
            .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()
        nm.notify(SUMMARY_ID, summary)
    }

    fun forget(address: String) {
        synchronized(history) { history.remove(Prefs.keyOf(address)) }
        posted.remove(nid(address))
    }

    /** Reading (or dismissing) the merged conversation also reads the missed call in the Phone app. */
    fun acknowledgeMissed(ctx: Context, address: String) {
        val key = Prefs.keyOf(address)
        val rec = MissedState.get(ctx, key) ?: return
        MissedState.clear(ctx, key)
        SuiteBridge.send(ctx, SuiteBridge.PKG_PHONE, SuiteBridge.ACTION_READ_STATE) {
            putExtra(SuiteBridge.EXTRA_KIND, SuiteBridge.KIND_MISSED_READ)
            putExtra(SuiteBridge.EXTRA_NUMBER, rec.number)
        }
    }

    /** Phone reported a missed call: if this number already has a notification here, fold the call into it. */
    fun mergeMissed(ctx: Context, number: String): Boolean {
        if (!allowed(ctx)) return false
        val nm = ensureChannels(ctx)
        seedPosted(nm)
        if (nid(number) !in posted) return false
        val repo = SharedRepo.get(ctx)
        val key = Prefs.keyOf(number)
        val tid = runCatching { repo.threadIdFor(number) }.getOrNull()
        post(
            ctx, number, MissedState.text(ctx, key), -1, tid,
            runCatching { repo.contactName(number) }.getOrNull() ?: number,
            runCatching { repo.contactPhoto(number) }.getOrNull(),
            append = false, alert = true
        )
        return true
    }

    /** Rebuilds an existing conversation notification (e.g. after its missed-call line was cleared in the Phone app). */
    fun repost(ctx: Context, address: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        seedPosted(nm)
        if (nid(address) !in posted) return
        val repo = SharedRepo.get(ctx)
        val last = synchronized(history) { history[Prefs.keyOf(address)]?.lastOrNull()?.first }.orEmpty()
        post(
            ctx, address, last, -1, runCatching { repo.threadIdFor(address) }.getOrNull(),
            runCatching { repo.contactName(address) }.getOrNull() ?: address,
            runCatching { repo.contactPhoto(address) }.getOrNull(),
            append = false, alert = false
        )
    }

    fun cancel(ctx: Context, address: String) {
        acknowledgeMissed(ctx, address)
        forget(address)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.cancel(nid(address))
        cleanSummary(nm)
    }

    /** Removes the notifications of conversations that are now fully read (read in the app, on another device, or by another app). */
    fun syncRead(ctx: Context, readAddresses: List<String>) {
        if (readAddresses.isEmpty()) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        seedPosted(nm)
        if (posted.isEmpty()) return
        var changed = false
        readAddresses.forEach { a ->
            val id = nid(a)
            if (posted.remove(id)) {
                acknowledgeMissed(ctx, a)
                nm.cancel(id)
                synchronized(history) { history.remove(Prefs.keyOf(a)) }
                changed = true
            }
        }
        if (changed) cleanSummary(nm)
    }

    fun cancelAll(ctx: Context) {
        synchronized(history) { history.clear() }
        posted.clear()
        ctx.getSystemService(NotificationManager::class.java).cancelAll()
    }

    private fun cleanSummary(nm: NotificationManager) {
        if (posted.isEmpty()) {
            summaryCount = 0
            nm.cancel(SUMMARY_ID)
        }
    }

    fun showReplyResult(ctx: Context, address: String, sentText: String, ok: Boolean) {
        val nm = ensureChannels(ctx)
        if (ok) {
            forget(address)
            nm.cancel(nid(address))
            cleanSummary(nm)
        } else {
            showFailed(ctx, address, -1)
        }
    }

    fun showFailed(ctx: Context, address: String, subId: Int) {
        if (!allowed(ctx)) return
        val nm = ensureChannels(ctx)
        val lc = Lang.wrap(ctx)
        val title = SharedRepo.get(ctx).contactName(address) ?: address
        val sims = simsCached(ctx)
        val other = sims.firstOrNull { it.subId != subId }
        val text = if (other != null) lc.getString(R.string.failed_retry_sim, other.label)
        else lc.getString(R.string.failed_retry)
        val n = Notification.Builder(ctx, CH_FAILED)
            .setSmallIcon(SuiteNotif.smallIcon).setColor(SuiteNotif.ACCENT)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open(ctx, address))
            .setCategory(Notification.CATEGORY_ERROR)
            .setAutoCancel(true)
            .build()
        nm.notify(nid(address) xor 0x5EED, n)
    }
}
