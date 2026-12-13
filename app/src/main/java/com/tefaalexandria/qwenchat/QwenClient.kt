package com.tefaalexandria.qwenchat

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Error raised while talking to the model server. [message] is written for the person using
 * the app (plain Arabic, no status codes); [technical] keeps the detail for logs only.
 */
class QwenException(
    message: String,
    val technical: String? = null,
    val httpStatus: Int = 0,
    val keepPartial: String? = null
) : Exception(message)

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
    const val SILENCE_LIMIT_MS = 900_000L
    private const val USER_AGENT = "QwenChat-Android/1.1"
    /** The Space generates at most this many tokens per answer. */
    private const val TOKEN_CAP = 4096
    private val FOOTER_TOKENS = Regex("⚡\\s*(\\d+)\\s*tokens")

    // What the person sees. No status codes, no stack traces.
    const val MSG_SERVER_DOWN = "السيرفر مش بيرد دلوقتي، جرّب بعد شوية."
    const val MSG_NO_NETWORK = "مفيش اتصال بالإنترنت. اتّأكد من الشبكة وجرّب تاني."
    const val MSG_TIMEOUT = "السيرفر المجاني مزحوم — الرد ممكن يتأخر. سيب الشاشة والتطبيق شغال وهيكمّل."
    const val MSG_CUT = "انقطع الاتصال قبل ما يوصل الرد، جرّب تاني."
    const val MSG_EMPTY = "وصل رد فاضي من السيرفر، جرّب تاني."

    /**
     * Sends [text] and returns the server's event id.
     * Tries the documented named-parameter endpoint first, then the older positional one.
     */
    fun start(text: String): String {
        val escaped = escapeJson(text)
        try {
            return postEventId(CALL_PATH, "{\"data\":[\"" + escaped + "\"]}")
        } catch (e: QwenException) {
            // only a refused endpoint is worth retrying on the other path
            if (e.httpStatus == 0) throw e
        }
        return postEventId(CALL_PATH_V2, "{\"message\":\"" + escaped + "\"}")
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
     * The answer, whether the server finished it, and whether it hit the server's token cap
     * (the Space stops at 4096 tokens and still calls that "complete").
     */
    class Answer(val text: String, val complete: Boolean, val truncated: Boolean = false)

    /**
     * Reads the event stream until the answer is complete and returns it.
     * [onPartial] receives interim text if the server streams one.
     */
    fun stream(eventId: String, onPartial: (String) -> Unit): String {
        val answer = streamAnswer(eventId, onPartial) { false }
        if (!answer.complete) throw QwenException(MSG_CUT, keepPartial = answer.text)
        return answer.text
    }

    /**
     * Like [stream] but keeps whatever arrived when the stream stops early, and stops as soon
     * as [cancelled] turns true.
     */
    fun streamAnswer(
        eventId: String,
        onPartial: (String) -> Unit,
        cancelled: () -> Boolean = { false }
    ): Answer {
        val conn = URL(BASE_URL + CALL_PATH + "/" + eventId).openConnection() as HttpURLConnection
        var timedOut = false
        var wasCancelled = false
        var lastPartial = ""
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
                        Thread.sleep(1_000)
                        if (cancelled()) {
                            wasCancelled = true
                            conn.disconnect()
                            return@Thread
                        }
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
            val answer = parseStreamAnswer(reader) { partial ->
                lastSeen[0] = System.currentTimeMillis()
                lastPartial = partial
                onPartial(partial)
            }
            reader.close()
            return answer
        } catch (e: QwenException) {
            if (e.keepPartial != null) return Answer(e.keepPartial!!, false)
            throw e
        } catch (e: Exception) {
            val partial = lastPartial
            if (partial.isNotBlank()) return Answer(partial, false)
            throw QwenException(if (timedOut) MSG_TIMEOUT else MSG_CUT, e.toString())
        } finally {
            watchdog?.interrupt()
            conn.disconnect()
        }
    }

    /**
     * The server-sent-event state machine, kept separate from the socket so it can be tested
     * on its own. Returns the answer text, or throws [QwenException] with a message fit for
     * the screen.
     */
    fun parseStream(reader: BufferedReader, onPartial: (String) -> Unit = {}): String {
        val answer = parseStreamAnswer(reader, onPartial)
        if (!answer.complete) throw QwenException(MSG_CUT, keepPartial = answer.text)
        return answer.text
    }

    /**
     * The server-sent-event state machine. A stream that stops early keeps whatever text
     * arrived ([Answer.complete] false) instead of losing it.
     */
    fun parseStreamAnswer(reader: BufferedReader, onPartial: (String) -> Unit = {}): Answer {
        var eventName = ""
        val data = StringBuilder()
        var completed: String? = null
        var sawComplete = false
        var errorText: String? = null
        var lastPartial = ""

        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) {
                val payload = data.toString().trim()
                when (eventName) {
                    "complete" -> {
                        sawComplete = true
                        val text = firstText(payload)
                        if (text.isNotBlank()) completed = text
                    }
                    "error" -> errorText = payload
                    "generating" -> {
                        val partial = firstText(payload)
                        if (partial.isNotBlank()) {
                            lastPartial = partial
                            onPartial(partial)
                        }
                    }
                }
                eventName = ""
                data.setLength(0)
                if (completed != null || errorText != null) break
            } else if (line.startsWith("event:")) {
                eventName = line.substring(6).trim()
            } else if (line.startsWith("data:")) {
                if (data.isNotEmpty()) data.append('\n')
                data.append(line.substring(5).trimStart())
            }
        }

        if (completed == null && errorText != null) {
            throw QwenException(
                MSG_SERVER_DOWN,
                errorText,
                keepPartial = if (lastPartial.isBlank()) null else stripSpeedFooter(lastPartial)
            )
        }
        val answer = completed ?: lastPartial
        if (answer.isBlank()) {
            throw QwenException(if (sawComplete) MSG_EMPTY else MSG_CUT)
        }
        val cleaned = stripSpeedFooter(answer)
        if (cleaned.isBlank()) throw QwenException(MSG_EMPTY)
        // the Space reports how many tokens it produced; at the cap the answer was cut short
        val tokens = FOOTER_TOKENS.find(answer)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        // if the server said "complete" it finished, even when it sent the text as partials
        return Answer(cleaned, sawComplete, tokens >= TOKEN_CAP - 64)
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

    /**
     * Pulls the answer text out of an event payload. Gradio sends an array of the function's
     * outputs, so the text is usually the first string; nulls, empty strings, nested objects
     * and plain strings are all handled.
     */
    fun firstText(payload: String): String {
        val s = payload.trim()
        if (s.isEmpty() || s == "null") return ""
        if (s.startsWith("\"")) return unescapeWhole(s)
        if (s.startsWith("{")) {
            for (key in listOf("text", "content", "value", "message")) {
                val marker = "\"" + key + "\""
                val at = s.indexOf(marker)
                if (at >= 0) {
                    var i = s.indexOf(':', at + marker.length)
                    if (i < 0) continue
                    i++
                    while (i < s.length && s[i] == ' ') i++
                    if (i < s.length && s[i] == '"') {
                        val sb = StringBuilder()
                        i++
                        while (i < s.length) {
                            val c = s[i]
                            if (c == '\\' && i + 1 < s.length) {
                                sb.append(unescapeChar(s, i))
                                i += if (s[i + 1] == 'u') 6 else 2
                            } else if (c == '"') {
                                break
                            } else {
                                sb.append(c)
                                i++
                            }
                        }
                        if (sb.isNotBlank()) return sb.toString()
                    }
                }
            }
            return ""
        }
        if (s.startsWith("[")) {
            var i = 1
            while (i < s.length) {
                val c = s[i]
                if (c == '"') {
                    val sb = StringBuilder()
                    i++
                    while (i < s.length) {
                        val ch = s[i]
                        if (ch == '\\' && i + 1 < s.length) {
                            sb.append(unescapeChar(s, i))
                            i += if (s[i + 1] == 'u') 6 else 2
                        } else if (ch == '"') {
                            i++
                            break
                        } else {
                            sb.append(ch)
                            i++
                        }
                    }
                    if (sb.isNotBlank()) return sb.toString()
                } else if (c == '{') {
                    // nested object: take the rest of it and look for a text field
                    var depth = 0
                    var j = i
                    while (j < s.length) {
                        if (s[j] == '{') depth++
                        if (s[j] == '}') {
                            depth--
                            if (depth == 0) {
                                j++
                                break
                            }
                        }
                        j++
                    }
                    val nested = firstText(s.substring(i, j))
                    if (nested.isNotBlank()) return nested
                    i = j
                } else {
                    i++
                }
            }
            return ""
        }
        return s
    }

    /** Decodes one escape sequence starting at the backslash in [s] at [i]. */
    private fun unescapeChar(s: String, i: Int): String {
        val e = s[i + 1]
        return when (e) {
            'n' -> "\n"
            't' -> "\t"
            'r' -> "\r"
            'b' -> "\b"
            'f' -> "\u000C"
            'u' -> {
                if (i + 5 < s.length) {
                    val code = s.substring(i + 2, i + 6).toIntOrNull(16)
                    if (code != null) code.toChar().toString() else ""
                } else ""
            }
            else -> e.toString()
        }
    }

    /** Decodes a payload that is a single JSON string literal. */
    private fun unescapeWhole(s: String): String {
        val sb = StringBuilder()
        var i = 1
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                sb.append(unescapeChar(s, i))
                i += if (s[i + 1] == 'u') 6 else 2
            } else if (c == '"') {
                break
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
