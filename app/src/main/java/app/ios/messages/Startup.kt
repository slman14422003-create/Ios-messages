package app.ios.messages

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.ios.messages.data.AutoResend
import app.ios.messages.data.PendingInbox
import com.iosuite.core.ContactCache
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Work that is useful but never needed to show a notification: contact observer + first sync, sound decoding,
 * auto-resend registration. It used to run inside Application.onCreate, i.e. before every cold-start SMS
 * broadcast. Now it runs once per process, off the main thread, after the app screen opens or a few seconds after
 * the receiver is done.
 */
object Startup {
    private val started = AtomicBoolean(false)
    private val scheduled = AtomicBoolean(false)

    fun deferred(ctx: Context, delayMs: Long = 0L) {
        if (started.get()) return
        val app = ctx.applicationContext
        if (delayMs <= 0L) {
            run(app)
        } else if (scheduled.compareAndSet(false, true)) {
            Handler(Looper.getMainLooper()).postDelayed({ run(app) }, delayMs)
        }
    }

    private fun run(app: Context) {
        if (!started.compareAndSet(false, true)) return
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            runCatching { ContactCache.get(app).watch() }
            runCatching { Sounds.warmUp(app) }
            runCatching { AutoResend.start(app) }
            // Anything an earlier process could not write to the message store.
            runCatching { PendingInbox.drain(app) }
        }, "msg-startup").start()
    }
}
