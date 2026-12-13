package app.ios.messages.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Incoming SMS that the Telephony provider refused to store. The text is kept in a private file (the radio has
 * already delivered it and will not send it again) and written to the provider as soon as it accepts writes.
 */
object PendingInbox {
    private const val FILE = "pending_inbox.json"
    private const val JOB_ID = 0x1B0C

    private fun file(ctx: Context) = File(ctx.filesDir, FILE)

    @Synchronized
    private fun read(ctx: Context): JSONArray {
        val f = file(ctx)
        if (!f.exists()) return JSONArray()
        return try {
            // Sealed at rest like the drafts; a file written by an older version (plain JSON) is read as it is.
            val plain = app.ios.messages.security.SecureStore.open(f.readText())
            if (plain.isEmpty()) throw java.io.IOException("pending inbox unreadable")
            JSONArray(plain)
        } catch (e: Exception) {
            // Never let the next write silently replace a file we could not read: keep it aside.
            runCatching { f.renameTo(File(ctx.filesDir, "$FILE.bad")) }
            JSONArray()
        }
    }

    @Synchronized
    private fun write(ctx: Context, a: JSONArray) {
        val f = file(ctx)
        if (a.length() == 0) { f.delete(); return }
        val tmp = File(ctx.filesDir, "$FILE.tmp")
        val sealed = app.ios.messages.security.SecureStore.seal(a.toString())
        tmp.writeText(sealed)
        if (!tmp.renameTo(f)) { f.writeText(sealed); tmp.delete() }
    }

    @Synchronized
    fun add(ctx: Context, address: String, body: String, whenMs: Long, sentMs: Long, sub: Int) {
        val a = read(ctx)
        a.put(JSONObject().put("a", address).put("b", body).put("d", whenMs).put("s", sentMs).put("u", sub))
        write(ctx, a)
    }

    fun count(ctx: Context): Int = read(ctx).length()

    /** Tries to store every waiting message. Returns how many are still waiting. */
    @Synchronized
    fun drain(ctx: Context): Int {
        val a = read(ctx)
        if (a.length() == 0) return 0
        val repo = SmsRepository(ctx)
        if (!repo.isDefault()) return a.length()
        val left = JSONArray()
        var stored = false
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val addr = o.optString("a")
            if (addr.isEmpty()) continue
            val d = o.optLong("d", System.currentTimeMillis())
            val r = repo.storeIncoming(addr, o.optString("b"), d, o.optLong("s", d), o.optInt("u", -1))
            if (r.ok) stored = true else left.put(o)
        }
        write(ctx, left)
        if (stored) app.ios.messages.AppState.incoming.tryEmit(-1L)
        if (left.length() == 0) cancel(ctx)
        return left.length()
    }

    /** Retry later even if this process dies: system job with exponential back-off, no network needed. */
    fun schedule(ctx: Context) {
        runCatching {
            val js = ctx.getSystemService(JobScheduler::class.java) ?: return
            val info = JobInfo.Builder(JOB_ID, ComponentName(ctx, PendingSmsJob::class.java))
                .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setMinimumLatency(5_000L)
                .setPersisted(false)
                .build()
            js.schedule(info)
        }
    }

    private fun cancel(ctx: Context) {
        runCatching { ctx.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID) }
    }
}

class PendingSmsJob : JobService() {
    @Volatile private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        worker = Thread({
            val left = runCatching { PendingInbox.drain(app) }.getOrDefault(1)
            jobFinished(params, left > 0) // true = reschedule with the back-off
        }, "msg-pending").also { it.start() }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}
