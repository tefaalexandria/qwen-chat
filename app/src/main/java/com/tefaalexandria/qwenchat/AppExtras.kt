package com.tefaalexandria.qwenchat

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Server discovery/fallback + in-app update (v1.5 Q Dark). */
object ServerManager {
    const val DEFAULT_BASE = "https://wskwcwtjun-qwen4-35b-a3b.hf.space/gradio_api/call"
    private const val PREF = "server_base"

    fun current(ctx: Context): String =
        ctx.getSharedPreferences("qwenchat", Context.MODE_PRIVATE)
            .getString(PREF, DEFAULT_BASE) ?: DEFAULT_BASE

    fun save(ctx: Context, base: String) {
        ctx.getSharedPreferences("qwenchat", Context.MODE_PRIVATE)
            .edit().putString(PREF, base).apply()
        QwenApi.currentBase = base
    }

    data class Candidate(val name: String, val base: String, val ms: Long)

    /**
     * Search Hugging Face for Qwen Spaces, probe each one's Gradio API
     * for a /chat endpoint, return responders fastest-first.
     * Blocking — call from IO dispatcher.
     */
    fun search(ctx: Context): List<Candidate> {
        val hosts = linkedSetOf<Pair<String, String>>()
        hosts.add("السيرفر اللي شغّال دلوقتي" to current(ctx).substringBefore("/gradio_api"))
        hosts.add("سيرفر Qwen الأساسي" to "https://wskwcwtjun-qwen4-35b-a3b.hf.space")
        for (q in listOf("Qwen4-35B-A3B", "Qwen4", "Qwen3-30B-A3B")) {
            try {
                val json = get("https://huggingface.co/api/spaces?search=$q&limit=30", 15000)
                val arr = JSONArray(json)
                for (i in 0 until arr.length()) {
                    val id = arr.getJSONObject(i).optString("id")
                    if (id.contains('/')) {
                        val host = "https://" + id.lowercase()
                            .replace('/', '-').replace('_', '-') + ".hf.space"
                        hosts.add(id to host)
                    }
                }
            } catch (_: Exception) { }
        }
        val out = mutableListOf<Candidate>()
        for ((name, host) in hosts.take(25)) {
            val t0 = System.currentTimeMillis()
            try {
                val info = get("$host/gradio_api/info", 12000)
                if (info.contains("\"/chat\"") || info.contains("/v2/chat")) {
                    out.add(Candidate(name, "$host/gradio_api/call",
                        System.currentTimeMillis() - t0))
                }
            } catch (_: Exception) { }
        }
        return out.sortedBy { it.ms }
    }

    private fun get(url: String, timeout: Int): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout; c.readTimeout = timeout
        c.setRequestProperty("User-Agent", "Q-Dark/1.5.3")
        if (c.responseCode !in 200..299) throw RuntimeException("${c.responseCode}")
        return c.inputStream.bufferedReader(Charsets.UTF_8).readText()
    }
}

object UpdateManager {
    const val VERSION = "1.5.3"
    data class Release(val tag: String, val apkUrl: String, val pageUrl: String)

    /** Latest GitHub release; null if none / network error. Blocking, IO only. */
    fun check(): Release? = try {
        val c = URL("https://api.github.com/repos/tefaalexandria/qwen-chat/releases/latest")
            .openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 15000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "Q-Dark/1.5.3")
        if (c.responseCode !in 200..299) null else {
            val o = JSONObject(c.inputStream.bufferedReader(Charsets.UTF_8).readText())
            var apk = ""
            val assets = o.optJSONArray("assets")
            if (assets != null) for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk"))
                    apk = a.optString("browser_download_url")
            }
            Release(o.optString("tag_name"), apk, o.optString("html_url"))
        }
    } catch (_: Exception) { null }

    fun isNewer(tag: String): Boolean {
        fun parts(s: String) = s.trim().removePrefix("v").split('.')
            .map { it.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(tag); val b = parts(VERSION)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Download APK into cache and open the installer. Blocking, IO only. */
    fun downloadAndInstall(ctx: Context, url: String): Boolean = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000; c.readTimeout = 120000
        c.instanceFollowRedirects = true
        val file = File(ctx.cacheDir, "q-dark-update.apk")
        c.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
        true
    } catch (_: Exception) { false }
}
