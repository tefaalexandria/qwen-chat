package com.tefaalexandria.qwenchat

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Error raised while talking to the model server. [message] is written for the person using
 * the app (plain Arabic, no status codes); [technical] keeps the detail for logs only.
 */
class QwenException(message: String, val technical: String? = null, val httpStatus: Int = 0) :
    Exception(message)

/**
 * Minimal client for the Gradio API of the Qwen Space.
 * Start a request with POST /gradio_api/call/v2/chat, then read the answer from the
 * server-sent event stream at /gradio_api/call/chat/<event_id>.
 *
 * Deliberately free of Android APIs so it can be exercised on a plain JVM.
 */
object QwenClient {

    const val BASE_URL = "https://wskwcwtjun-qwen4-35b-a3b.hf.space"
    private const val CALL_PATH = "/gradio_api/call/chat"
    private const val CALL_PATH_V2 = "/gradio_api/call/v2/chat"
    private const val CONNECT_TIMEOUT_MS = 30_000
    private const val START_READ_TIMEOUT_MS = 90_000
    /** Abort when the stream says nothing at all for this long. */
    const val SILENCE_LIMIT_MS = 300_000L
    private const val USER_AGENT = "QwenChat-Android/1.0"

    // What the person sees. No status codes, no stack traces.
    const val MSG_SERVER_DOWN = "السيرفر مش بيرد دلوقتي، جرّب بعد شوية."
    const val MSG_NO_NETWORK = "مفيش اتصال بالإنترنت. اتّأكد من الشبكة وجرّب تاني."
    const val MSG_TIMEOUT = "السيرفر سكت أكتر من ٥ دقايق، جرّب تاني."
    const val MSG_CUT = "انقطع الاتصال قبل ما يوصل الرد، جرّب تاني."
    const val MSG_EMPTY = "وصل رد فاضي من السيرفر، جرّب تاني."

    /**
     * Sends [text] and returns the server's event id.
     * Tries the documented named-parameter endpoint first, then the older positional one.
     */
    fun start(text: String): String {
        val escaped = escapeJson(text)
        try {
            return postEventId(CALL_PATH_V2, "{\"message\":\"" + escaped + "\"}")
        } catch (e: QwenException) {
            // only a refused endpoint is worth retrying on the old path
            if (e.httpStatus == 0) throw e
        }
        return postEventId(CALL_PATH, "{\"data\":[\"" + escaped + "\"]}")
    }

    private fun postEventId(path: String, body: String): String {
        var conn: HttpURLConnection? = null
        try {
            conn = URL(BASE_URL + path).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = START_READ_TIMEOUT_MS
            conn.doOutput = true
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", USER_AGENT)

            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val raw = readAll(if (code in 200..299) conn.inputStream else conn.errorStream)
            if (code !in 200..299) {
                throw QwenException(MSG_SERVER_DOWN, "HTTP " + code + " " + raw.take(200), code)
            }
            val match = Regex("\"event_id\"\\s*:\\s*\"([^\"]+)\"").find(raw)
            val eventId = match?.groupValues?.get(1)
            if (eventId.isNullOrBlank()) {
                throw QwenException(MSG_SERVER_DOWN, "no event_id in: " + raw.take(200))
            }
            return eventId
        } catch (e: QwenException) {
            throw e
        } catch (e: Exception) {
            throw QwenException(MSG_NO_NETWORK, e.toString())
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Reads the event stream until the answer is complete and returns it.
     * [onPartial] receives interim text if the server streams one.
     */
    fun stream(eventId: String, onPartial: (String) -> Unit): String {
        val conn = URL(BASE_URL + CALL_PATH + "/" + eventId).openConnection() as HttpURLConnection
        var timedOut = false
        val lastSeen = longArrayOf(System.currentTimeMillis())
        var watchdog: Thread? = null
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = 0 // answers can take minutes; the watchdog below guards the silence
            conn.setRequestProperty("Accept", "text/event-stream")
            conn.setRequestProperty("User-Agent", USER_AGENT)

            watchdog = Thread {
                try {
                    while (!Thread.currentThread().isInterrupted) {
                        Thread.sleep(15_000)
                        if (System.currentTimeMillis() - lastSeen[0] > SILENCE_LIMIT_MS) {
                            timedOut = true
                            conn.disconnect()
                            return@Thread
                        }
                    }
                } catch (ignored: InterruptedException) {
                }
            }
            watchdog.isDaemon = true
            watchdog.start()

            val reader = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
            var eventName = ""
            val data = StringBuilder()
            var result: String? = null
            var errorText: String? = null

            while (true) {
                val line = reader.readLine() ?: break
                lastSeen[0] = System.currentTimeMillis()
                if (line.isEmpty()) {
                    val payload = data.toString().trim()
                    when (eventName) {
                        "complete" -> if (result == null) result = firstString(payload)
                        "error" -> errorText = payload
                        "generating" -> {
                            val partial = firstString(payload)
                            if (partial.isNotBlank()) onPartial(partial)
                        }
                    }
                    eventName = ""
                    data.setLength(0)
                    if (result != null || errorText != null) break
                } else if (line.startsWith("event:")) {
                    eventName = line.substring(6).trim()
                } else if (line.startsWith("data:")) {
                    if (data.isNotEmpty()) data.append('\n')
                    data.append(line.substring(5).trimStart())
                }
            }
            reader.close()

            if (result == null && errorText == null) {
                throw QwenException(if (timedOut) MSG_TIMEOUT else MSG_CUT)
            }
            // the server reports its own failures as an error event; keep its words out of the UI
            if (result == null) throw QwenException(MSG_SERVER_DOWN, errorText)
            return stripSpeedFooter(result!!)
        } catch (e: QwenException) {
            throw e
        } catch (e: Exception) {
            throw QwenException(if (timedOut) MSG_TIMEOUT else MSG_CUT, e.toString())
        } finally {
            watchdog?.interrupt()
            conn.disconnect()
        }
    }

    /**
     * The Space appends a speed footer (`---\n*⚡ 12 tokens · 3.1 s · 3.9 tok/s*`) to every
     * answer. The web page hides it, so the app hides it too.
     */
    fun stripSpeedFooter(text: String): String =
        text.replace(Regex("\\n\\n---\\n\\*⚡.*\\*\\s*$", RegexOption.DOT_MATCHES_ALL), "").trimEnd()

    private fun readAll(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    /** Extracts the first JSON string of a `["..."]` (or `"..."`) payload. */
    fun firstString(payload: String): String {
        val s = payload.trim()
        if (s.isEmpty() || s == "null") return ""
        if (s.startsWith("\"")) {
            val end = s.lastIndexOf('"')
            if (end <= 0) return ""
            return unescape(s, 1, end)
        }
        if (s.startsWith("[")) {
            var i = 1
            while (i < s.length) {
                if (s[i] == '"') {
                    val sb = StringBuilder()
                    i++
                    while (i < s.length) {
                        val c = s[i]
                        if (c == '\\' && i + 1 < s.length) {
                            val e = s[i + 1]
                            when (e) {
                                'n' -> sb.append('\n')
                                't' -> sb.append('\t')
                                'r' -> sb.append('\r')
                                'b' -> sb.append('\b')
                                'f' -> sb.append('\u000C')
                                'u' -> {
                                    if (i + 5 < s.length) {
                                        val code = s.substring(i + 2, i + 6).toIntOrNull(16)
                                        if (code != null) sb.append(code.toChar())
                                        i += 4
                                    }
                                }
                                else -> sb.append(e)
                            }
                            i += 2
                        } else if (c == '"') {
                            break
                        } else {
                            sb.append(c)
                            i++
                        }
                    }
                    return sb.toString()
                }
                i++
            }
        }
        return s
    }

    private fun unescape(s: String, from: Int, to: Int): String {
        val sb = StringBuilder()
        var i = from
        while (i < to) {
            val c = s[i]
            if (c == '\\' && i + 1 < to) {
                val e = s[i + 1]
                when (e) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    'r' -> sb.append('\r')
                    'u' -> {
                        if (i + 5 < to) {
                            val code = s.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) sb.append(code.toChar())
                            i += 4
                        }
                    }
                    else -> sb.append(e)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    /** Escapes a plain string so it can sit inside a JSON string literal. */
    fun escapeJson(text: String): String {
        val sb = StringBuilder(text.length + 16)
        for (c in text) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
            }
        }
        return sb.toString()
    }
}
