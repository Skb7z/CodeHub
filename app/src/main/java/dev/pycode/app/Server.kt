package dev.pycode.app

import dev.pycode.app.data.Prefs
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Talks to your CodeHub server (see /server) for online code suggestions. Nothing is sent unless suggestions are on and
 * you type in a file. Offline, the editor falls back to a small built-in word list.
 */
object Server {
    fun baseUrl(): String = Prefs.str("serverUrl", "").trim().ifEmpty { BuildConfig.SERVER_URL }.trim().trimEnd('/')
    fun key(): String = Prefs.str("serverKey", "").trim()
    val configured: Boolean get() = baseUrl().startsWith("http")

    @Volatile private var downUntil = 0L          // after a failure we stop asking for a while so typing never lags

    private fun open(path: String, method: String, readMs: Int): HttpURLConnection {
        val c = URL(baseUrl() + path).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 5000; c.readTimeout = readMs
        c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("User-Agent", "CodeHub-Android")
        key().takeIf { it.isNotEmpty() }?.let { c.setRequestProperty("X-CodeHub-Key", it) }
        return c
    }

    /** Suggestions as the server's JSON text, or null (not set up / offline / error). Runs on a background thread. */
    fun complete(lang: String, code: String, pos: Int): String? {
        if (!configured || !Prefs.bool("onlineSuggest", true) || System.currentTimeMillis() < downUntil) return null
        return try {
            val c = open("/complete", "POST", 2500); c.doOutput = true
            c.outputStream.use { it.write(JSONObject().put("lang", lang).put("code", code).put("pos", pos).toString().toByteArray()) }
            if (c.responseCode != 200) { downUntil = System.currentTimeMillis() + 30_000; null }
            else c.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) { downUntil = System.currentTimeMillis() + 30_000; null }
    }

    fun resetBackoff() { downUntil = 0L }

    /** Quick check used by Settings -> Online -> Test connection. */
    fun health(): JSONObject? = try {
        val c = open("/health", "GET", 8000)
        if (c.responseCode == 200) JSONObject(c.inputStream.bufferedReader().use { it.readText() }) else null
    } catch (_: Exception) { null }
}
