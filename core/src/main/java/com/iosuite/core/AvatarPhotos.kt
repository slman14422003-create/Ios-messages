package com.iosuite.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * One photo loader for the whole suite (Phone, Contacts, Messages).
 *
 * What it fixes compared with the per-app caches it replaces:
 *  - The photo used to be drawn twice: first the initials (or a low-resolution thumbnail), then the real photo popped in.
 *    Now a bitmap that is already known (from the list, or from the tiny preview that travels with a hero hop) is shown
 *    immediately, blurred in proportion to how much it has to be stretched, and it comes into focus when the sharp
 *    decode arrives. One image, one draw, no pop.
 *  - The cache is keyed by contact (not by URI), so the 96 px thumbnail of a list row is the placeholder of the 720 px
 *    photo of the detail screen.
 *  - Decoding is limited to [THREADS] threads and requests nobody waits for any more (rows that scrolled away) are
 *    dropped before they decode. Before, a fast fling started one binder round trip to the contacts provider per row.
 *  - One provider stream per photo instead of two (bounds pass + decode pass read the same bytes).
 */
object AvatarPhotos {
    private const val THREADS = 3
    private const val PREVIEW_PX = 72
    private const val PREVIEW_QUALITY = 72

    /**
     * [px] is the shorter side of the decoded bitmap. [full] is true when it was decoded at the source's own resolution
     * (nothing sharper exists in [source]). [stale] is set when the contact changed: the image stays as a placeholder
     * and is reloaded.
     */
    class Entry(val bitmap: ImageBitmap, val px: Int, val full: Boolean, val source: String) {
        @Volatile
        var stale = false

        fun sharpFor(need: Int, uri: String?): Boolean = !stale && (px >= need || (full && source == uri))
    }

    /** Moves when something was marked stale: composables that show a photo reload it. */
    var generation by mutableIntStateOf(0)
        private set

    private val cache = object : LruCache<String, Entry>((Runtime.getRuntime().maxMemory() / 12).toInt().coerceIn(6 shl 20, 48 shl 20)) {
        override fun sizeOf(key: String, value: Entry): Int = value.bitmap.width * value.bitmap.height * 4
    }
    private val previewBytes = LruCache<String, ByteArray>(64)

    private val contactPhoto = Regex("/contacts/(\\d+)/(?:display_)?photo")

    /** The thumbnail and the display photo of one contact share an entry. */
    fun keyOf(uri: String): String {
        val m = contactPhoto.find(uri) ?: return uri
        return "c:" + m.groupValues[1]
    }

    fun peek(uri: String?): Entry? = if (uri == null) null else cache.get(keyOf(uri))

    private fun put(key: String, e: Entry) {
        synchronized(cache) {
            val old = cache.get(key)
            if (old == null || old.stale || e.px >= old.px) cache.put(key, e)
        }
    }

    // ---- requests -------------------------------------------------------------------------------------------

    private class Req {
        var waiters = 0
        @Volatile var skipped = false
        val done = CompletableDeferred<Entry?>()
    }

    private val lock = Any()
    private val pending = HashMap<String, Req>()
    private val scope = CoroutineScope(
        SupervisorJob() + Executors.newFixedThreadPool(THREADS) { r ->
            Thread(r, "avatar-photos").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
        }.asCoroutineDispatcher()
    )

    private fun bucket(need: Int): Int {
        var b = 64
        while (b < need && b < 2048) b = b shl 1
        return b
    }

    /** Returns an entry that is sharp for [need] px (or as sharp as [uri] can be), decoding it if necessary. */
    suspend fun load(context: Context, uri: String, need: Int): Entry? {
        val key = keyOf(uri)
        cache.get(key)?.let { if (it.sharpFor(need, uri)) return it }
        val app = context.applicationContext
        val pkey = key + "#" + uri + "#" + bucket(need)
        var attempts = 0
        while (attempts++ < 3) {
            var starter = false
            val req: Req
            synchronized(lock) {
                val existing = pending[pkey]
                if (existing != null) {
                    req = existing
                } else {
                    req = Req()
                    pending[pkey] = req
                    starter = true
                }
                req.waiters++
            }
            if (starter) {
                scope.launch {
                    var result: Entry? = null
                    val wanted = synchronized(lock) { req.waiters > 0 }
                    if (wanted) {
                        result = decode(app, uri, bucket(need))
                        if (result != null) put(key, result) else result = cache.get(key)
                    } else {
                        req.skipped = true
                    }
                    synchronized(lock) { pending.remove(pkey) }
                    req.done.complete(result)
                }
            }
            val out = try {
                req.done.await()
            } finally {
                synchronized(lock) { req.waiters-- }
            }
            if (!req.skipped) return out
        }
        return cache.get(key)
    }

    private fun decode(context: Context, uri: String, need: Int): Entry? = try {
        val bytes = context.contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() }
        if (bytes == null || bytes.isEmpty()) {
            null
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= need && bounds.outHeight / (sample * 2) >= need) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            if (bmp == null) null else Entry(bmp.asImageBitmap(), minOf(bmp.width, bmp.height), sample == 1, uri)
        }
    } catch (_: Throwable) {
        null
    }

    // ---- hero hop -------------------------------------------------------------------------------------------

    /** A few KB that let the next screen (maybe in another app) show the photo on its very first frame. */
    fun previewBytes(uri: String?): ByteArray? {
        if (uri == null) return null
        val key = keyOf(uri)
        previewBytes.get(key)?.let { return it }
        val e = cache.get(key) ?: return null
        return try {
            val src = e.bitmap.asAndroidBitmap()
            val side = minOf(PREVIEW_PX, minOf(src.width, src.height))
            val scaled = if (side < minOf(src.width, src.height)) {
                val f = side.toFloat() / minOf(src.width, src.height)
                Bitmap.createScaledBitmap(src, (src.width * f).toInt().coerceAtLeast(1), (src.height * f).toInt().coerceAtLeast(1), true)
            } else {
                src
            }
            val out = ByteArrayOutputStream(4096)
            scaled.compress(Bitmap.CompressFormat.JPEG, PREVIEW_QUALITY, out)
            out.toByteArray().also { previewBytes.put(key, it) }
        } catch (_: Throwable) {
            null
        }
    }

    /** Called by [HeroHost.accept]: the preview becomes the placeholder until the real photo is decoded. */
    fun seedPreview(uri: String?, bytes: ByteArray?) {
        if (uri == null || bytes == null) return
        val key = keyOf(uri)
        val existing = cache.get(key)
        if (existing != null && !existing.stale) return
        val bmp = try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Throwable) {
            null
        } ?: return
        put(key, Entry(bmp.asImageBitmap(), minOf(bmp.width, bmp.height), false, ""))
    }

    // ---- invalidation ---------------------------------------------------------------------------------------

    /** Main thread. The old image stays on screen as a placeholder until the new one is decoded. */
    fun onContactsChanged(touched: Collection<Long>, full: Boolean) {
        if (full) {
            for (e in cache.snapshot().values) e.stale = true
            previewBytes.evictAll()
        } else {
            for (id in touched) {
                cache.get("c:$id")?.stale = true
                previewBytes.remove("c:$id")
            }
        }
        generation++
    }

    fun markAllStale() = onContactsChanged(emptyList(), true)
}

/** What an avatar needs to know to draw itself without flashing. */
@Stable
class AvatarPhotoHandle {
    var entry by mutableStateOf<AvatarPhotos.Entry?>(null)
    var failed by mutableStateOf(false)
}

/**
 * The best photo known right now for [uri] (or null), and loads a sharper one if needed. Cached photos are returned
 * on the first composition, so a row that scrolls back into view never shows initials first.
 */
@Composable
fun rememberAvatarPhoto(uri: String?, px: Int): AvatarPhotoHandle {
    val gen = AvatarPhotos.generation
    val handle = remember(uri, gen) {
        AvatarPhotoHandle().also { it.entry = AvatarPhotos.peek(uri) }
    }
    val e = handle.entry
    if (uri != null && (e == null || !e.sharpFor(px, uri))) {
        val appContext = LocalContext.current.applicationContext
        LaunchedEffect(uri, px, gen) {
            val loaded = AvatarPhotos.load(appContext, uri, px)
            if (loaded != null) handle.entry = loaded else if (handle.entry == null) handle.failed = true
        }
    }
    return handle
}

/**
 * Draws [entry]. While it is smaller than [px] it is blurred in proportion to the stretch and comes into focus
 * when a sharp entry replaces it. A photo that is sharp from the start costs nothing extra.
 */
@Composable
fun AvatarPhotoImage(entry: AvatarPhotos.Entry, uri: String?, px: Int, modifier: Modifier = Modifier) {
    val sharp = entry.sharpFor(px, uri)
    val focus by animateFloatAsState(if (sharp) 0f else 1f, tween(260, easing = EaseOutIos), label = "photoFocus")
    Image(
        bitmap = entry.bitmap,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.graphicsLayer {
            val f = focus
            if (f > 0.01f) {
                val stretch = size.minDimension / entry.px.coerceAtLeast(1)
                val r = f * (2f + 1.6f * stretch).coerceAtMost(22f)
                renderEffect = BlurEffect(r, r, TileMode.Clamp)
            } else {
                renderEffect = null
            }
        },
    )
}
