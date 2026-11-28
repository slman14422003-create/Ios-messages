package app.ios.messages

import android.app.Activity
import android.app.Service
import app.ios.messages.data.Mms
import java.io.File
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.provider.Telephony
import android.widget.Toast
import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import app.ios.messages.data.SmsRepository

internal object Work {
    /** Incoming SMS only. Must never queue behind sent-status updates or anything else. */
    private val incoming = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT)
            r.run()
        }, "msg-incoming").apply { isDaemon = true }
    }

    /** Sent / failed status updates of outgoing SMS (keeps their own order, separate from incoming). */
    private val status = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "msg-status").apply { isDaemon = true }
    }
    private val pool = java.util.concurrent.Executors.newFixedThreadPool(2) { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "msg-work").apply { isDaemon = true }
    }

    fun incoming(block: () -> Unit) {
        incoming.execute(block)
    }

    /** Runs [block] on the work pool and waits at most [timeoutMs]; null when it did not finish in time. */
    fun <T> call(timeoutMs: Long, block: () -> T): T? {
        val f = pool.submit(java.util.concurrent.Callable<T> { block() })
        return try {
            f.get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (e: Throwable) {
            f.cancel(true)
            null
        }
    }

    fun status(block: () -> Unit) {
        status.execute(block)
    }

    fun run(block: () -> Unit) {
        pool.execute(block)
    }
}

/** The SIM an incoming broadcast arrived on (-1 when the system does not say). */
internal fun subIdOf(intent: Intent): Int {
    val a = intent.getIntExtra("subscription", -1)
    if (a >= 0) return a
    return intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", -1)
}

/** Incoming SMS (only delivered here while we are the default SMS app). */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val t0 = android.os.SystemClock.elapsedRealtime()
        // The Telephony provider insert can be slow: never block the main thread inside a receiver.
        val pending = goAsync()
        val app = context.applicationContext
        Work.incoming {
            try {
                handle(app, intent, t0)
            } catch (e: Throwable) {
                android.util.Log.e("IosMessages", "receiver failed", e)
            } finally {
                pending.finish()
                // Housekeeping (contact sync, sounds, auto-resend) never competes with the notification.
                Startup.deferred(app, delayMs = 5_000L)
            }
        }
    }

    private fun handle(context: Context, intent: Intent, t0: Long) {
        android.os.Trace.beginSection("sms.handle")
        try {
            val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent)
            if (msgs.isNullOrEmpty()) return
            val address = msgs[0].displayOriginatingAddress ?: return
            if (app.ios.messages.data.Blocking.isBlocked(context, address)) return
            val body = msgs.joinToString("") { it.displayMessageBody ?: "" }
            val sub = subIdOf(intent)
            val whenMs = System.currentTimeMillis()
            val repo = SmsRepository(context)
            val stored = repo.storeIncoming(address, body, whenMs, msgs[0].timestampMillis, sub)
            val t1 = android.os.SystemClock.elapsedRealtime()
            // Stored or not, the user is told right away. A message that could not be stored yet is kept
            // in the pending queue and written to the provider as soon as it accepts writes.
            if (!stored.ok) {
                app.ios.messages.data.PendingInbox.add(context, address, body, whenMs, msgs[0].timestampMillis, sub)
                app.ios.messages.data.PendingInbox.schedule(context)
            }
            Notifier.show(context, address, body, sub, stored.threadId, whenMs)
            if (stored.threadId != null) AppState.incoming.tryEmit(stored.threadId)
            else AppState.incoming.tryEmit(-1L)
            val t2 = android.os.SystemClock.elapsedRealtime()
            val sinceProc = t2 - android.os.Process.getStartElapsedRealtime()
            android.util.Log.i(
                "IosMsgTiming",
                "sms stored=${stored.ok} insert=${t1 - t0}ms notify=${t2 - t1}ms total=${t2 - t0}ms " +
                    "processAge=${sinceProc}ms ${if (sinceProc - (t2 - t0) < 1500) "COLD" else "WARM"}"
            )
        } finally {
            android.os.Trace.endSection()
        }
    }
}

class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val data = intent.getByteArrayExtra("data") ?: return
        val sub = subIdOf(intent)
        val pending = goAsync()
        Work.run {
            try {
                Mms.download(context.applicationContext, data, sub)
            } catch (_: Throwable) {
            } finally {
                pending.finish()
            }
        }
    }
}

class MmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("mms_id", -1L)
        if (id < 0) return
        val ok = resultCode == Activity.RESULT_OK
        val file = intent.getStringExtra("file")
        val app = context.applicationContext
        val pending = goAsync()
        Work.run {
            try {
                Mms.setBox(app, id, if (ok) 2 else 5)
                file?.let { File(it).delete() }
            } catch (e: Throwable) {
                android.util.Log.e("IosMessages", "receiver failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}

class MmsDownloadedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            handle(context, intent)
        } catch (e: Throwable) {
            android.util.Log.e("IosMessages", "receiver failed", e)
        }
    }

    private fun handle(context: Context, intent: Intent) {
        val path = intent.getStringExtra("file") ?: return
        val from = intent.getStringExtra("from") ?: ""
        val ok = resultCode == Activity.RESULT_OK
        val sub = intent.getIntExtra("sub_id", -1)
        val pending = goAsync()
        Work.run {
            try {
                Mms.onDownloaded(context, path, from, ok, sub)?.let { Notifier.show(context, it.first, it.second, sub) }
            } catch (_: Throwable) {
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * Required by the default-SMS-app role: "respond via message" (for example declining a call with a text from
 * the dialer). It used to be an empty stub, so those quick replies were silently dropped.
 */
class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val i = intent
        val to = i?.data?.schemeSpecificPart?.substringBefore('?')?.trim().orEmpty()
        val text = i?.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        if (i == null || to.isEmpty() || text.isEmpty() ||
            i.action != android.telephony.TelephonyManager.ACTION_RESPOND_VIA_MESSAGE
        ) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val app = applicationContext
        val sub = subIdOf(i)
        Work.run {
            try {
                val repo = SmsRepository(app)
                for (target in to.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }) {
                    try {
                        repo.send(target, text, sub)
                    } catch (e: Throwable) {
                        android.util.Log.e("IosMessages", "respond via message failed", e)
                    }
                }
            } finally {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }
}

/** Radio answered for an outgoing SMS: flip the outbox row to sent / failed. */
class SmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("sms_id", -1L)
        if (id < 0) return
        val ok = resultCode == Activity.RESULT_OK
        val app = context.applicationContext
        val pending = goAsync()
        Work.status {
            try {
                handle(app, intent, id, ok)
            } catch (e: Throwable) {
                android.util.Log.e("IosMessages", "receiver failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private fun handle(context: Context, intent: Intent, id: Long, ok: Boolean) {
        val cr = context.contentResolver
        val uri = Uri.parse("content://sms/$id")
        try {
            if (ok) {
                cr.update(uri, ContentValues().apply { put("type", SmsRepository.TYPE_SENT) }, "type=4", null)
            } else {
                cr.update(uri, ContentValues().apply { put("type", SmsRepository.TYPE_FAILED) }, null, null)
                val address = intent.getStringExtra("address") ?: return
                Notifier.showFailed(context, address, intent.getIntExtra("sub_id", -1))
            }
        } catch (_: Exception) {
        }
    }
}

/** "Copy code" action on verification-code notifications. */
class CopyCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            handle(context, intent)
        } catch (e: Throwable) {
            android.util.Log.e("IosMessages", "receiver failed", e)
        }
    }

    private fun handle(context: Context, intent: Intent) {
        val code = intent.getStringExtra("code") ?: return
        val cm = context.getSystemService(ClipboardManager::class.java)
        val clip = ClipData.newPlainText("Verification code", code)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        cm.setPrimaryClip(clip)
        Toast.makeText(context, Lang.wrap(context).getString(R.string.code_copied), Toast.LENGTH_SHORT).show()
        context.getSystemService(android.app.NotificationManager::class.java)
            .cancel(intent.getIntExtra("notif_id", 0))
    }
}

class MarkReadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            handle(context, intent)
        } catch (e: Throwable) {
            android.util.Log.e("IosMessages", "receiver failed", e)
        }
    }

    private fun handle(context: Context, intent: Intent) {
        val tid = intent.getLongExtra("thread_id", -1L)
        val address = intent.getStringExtra("address") ?: return
        val pending = goAsync()
        Work.run {
            try {
                if (tid >= 0) SmsRepository(context).markRead(tid)
                Notifier.cancel(context, address)
            } catch (_: Throwable) {
            } finally {
                pending.finish()
            }
        }
    }
}

class NotificationDismissedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            handle(context, intent)
        } catch (e: Throwable) {
            android.util.Log.e("IosMessages", "receiver failed", e)
        }
    }

    private fun handle(context: Context, intent: Intent) {
        intent.getStringExtra("address")?.let {
            Notifier.acknowledgeMissed(context, it)
            Notifier.forget(it)
        }
    }
}

class ReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            handle(context, intent)
        } catch (e: Throwable) {
            android.util.Log.e("IosMessages", "receiver failed", e)
        }
    }

    private fun handle(context: Context, intent: Intent) {
        val address = intent.getStringExtra("address") ?: return
        val text = android.app.RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(Notifier.KEY_REPLY)?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        val sub = intent.getIntExtra("sub_id", -1)
        val tid = intent.getLongExtra("thread_id", -1L)
        val pending = goAsync()
        Work.run {
            var ok = true
            try {
                val repo = SmsRepository(context)
                repo.send(address, text, sub)
                if (tid >= 0) repo.markRead(tid)
            } catch (_: Throwable) {
                ok = false
            }
            try {
                Notifier.showReplyResult(context, address, text, ok)
            } finally {
                pending.finish()
            }
        }
    }
}
