package app.ios.messages.data

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONArray

/** In-app translation through Google's public translate endpoint; only the tapped message text is sent. */
object Translator {
    class Result(val text: String, val detected: String)

    val targets = listOf(
        "ar" to "\u0627\u0644\u0639\u0631\u0628\u064A\u0629",
        "en" to "English",
        "tr" to "T\u00FCrk\u00E7e",
        "fa" to "\u0641\u0627\u0631\u0633\u06CC",
        "fr" to "Fran\u00E7ais",
        "de" to "Deutsch",
        "es" to "Espa\u00F1ol",
        "ru" to "\u0420\u0443\u0441\u0441\u043A\u0438\u0439"
    )

    fun defaultTarget(): String {
        val l = java.util.Locale.getDefault().language
        return if (targets.any { it.first == l }) l else "en"
    }

    /** Last failure reason (HTTP code or exception name), shown under the error to make problems traceable. */
    @Volatile var lastError: String = ""

    private val endpoints = listOf(
        "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&dt=t&tl=%s&q=%s",
        "https://clients5.google.com/translate_a/t?client=dict-chrome-ex&sl=auto&tl=%s&q=%s"
    )

    private fun fetch(url: String): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 8000
            conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
            conn.setRequestProperty("Accept", "*/*")
            val code = conn.responseCode
            if (code != 200) {
                lastError = "HTTP $code"
                null
            } else conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(raw: String): Result? {
        val t = raw.trim()
        if (t.startsWith("{")) {
            val o = org.json.JSONObject(t)
            val arr = o.getJSONArray("sentences")
            val sb = StringBuilder()
            for (i in 0 until arr.length()) sb.append(arr.getJSONObject(i).optString("trans", ""))
            val out = sb.toString().trim()
            return if (out.isEmpty()) null else Result(out, o.optString("src", ""))
        }
        val root = JSONArray(t)
        val first = root.get(0)
        if (first is String) return Result(first.trim(), "")
        val parts = root.getJSONArray(0)
        if (parts.length() > 0 && parts.get(0) is String) return Result(parts.getString(0).trim(), root.optString(1, ""))
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val seg = parts.optJSONArray(i) ?: continue
            sb.append(seg.optString(0, ""))
        }
        val out = sb.toString().trim()
        return if (out.isEmpty()) null else Result(out, root.optString(2, ""))
    }

    /** Blocking call: run on Dispatchers.IO. Tries each endpoint once; returns null if all fail. */
    fun translate(text: String, target: String): Result? {
        lastError = ""
        val q = URLEncoder.encode(text.take(1500), "UTF-8")
        for (e in endpoints) {
            try {
                val raw = fetch(String.format(e, target, q)) ?: continue
                parse(raw)?.let { return it }
                lastError = "parse"
            } catch (x: Throwable) {
                lastError = x.javaClass.simpleName + ": " + (x.message ?: "").take(60)
            }
        }
        return null
    }
}
