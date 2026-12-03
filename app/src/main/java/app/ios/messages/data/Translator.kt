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

    /** Blocking call: run on Dispatchers.IO. Returns null on any network or parse failure. */
    fun translate(text: String, target: String): Result? = runCatching {
        val body = "client=gtx&sl=auto&tl=" + URLEncoder.encode(target, "UTF-8") +
            "&dt=t&q=" + URLEncoder.encode(text.take(4500), "UTF-8")
        val conn = (URL("https://translate.googleapis.com/translate_a/single").openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 8000
            conn.readTimeout = 10000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode != 200) return@runCatching null
            val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONArray(raw)
            val parts = root.getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val seg = parts.optJSONArray(i) ?: continue
                sb.append(seg.optString(0, ""))
            }
            val out = sb.toString().trim()
            if (out.isEmpty()) null else Result(out, root.optString(2, ""))
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
