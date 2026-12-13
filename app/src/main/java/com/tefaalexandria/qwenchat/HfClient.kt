package com.tefaalexandria.qwenchat

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Talks to Hugging Face's OpenAI-compatible router with the user's own API key.
 * Sends the whole conversation as `messages`, so the model keeps the thread.
 * No Android APIs here, so it can be exercised on a plain JVM.
 */
object HfClient {

    const val ENDPOINT = "https://router.huggingface.co/v1/chat/completions"
    const val DEFAULT_MODEL = "Qwen/Qwen2.5-72B-Instruct"

    /** Tried in order when the router says a model is not available on this account. */
    val FALLBACK_MODELS = listOf("Qwen/Qwen2.5-72B-Instruct", "Qwen/Qwen3-32B")
    private const val CONNECT_TIMEOUT_MS = 30_000
    private const val READ_TIMEOUT_MS = 120_000
    private const val USER_AGENT = "QwenChat-Android/1.2"

    const val MSG_KEY_INVALID = "مفتاح الـAPI غلط أو انتهت صلاحيته. افتح القائمة › مفتاح API وحدّثه."
    const val MSG_KEY_MISSING = "مفتاح الـAPI مش متسجّل. افتح القائمة › مفتاح API."
    const val MSG_LIMIT = "وصلت لحد الاستخدام المسموح على حسابك دلوقتي، جرّب بعد شوية."
    const val MSG_MODEL = "الموديل مش متاح على حسابك، جرّب تحدّث التطبيق أو غيّر الموديل."

    /** A single turn of the conversation. */
    data class Turn(val role: String, val content: String)

    /**
     * Sends [messages] and returns the answer. [onPartial] receives the text as it streams in.
     */
    fun chat(
        token: String,
        model: String,
        messages: List<Turn>,
        onPartial: (String) -> Unit = {}
    ): QwenClient.Answer {
        if (token.isBlank()) throw QwenException(MSG_KEY_MISSING)
        val candidates = (listOf(model) + FALLBACK_MODELS).distinct()
        var lastError: QwenException? = null
        for (candidate in candidates) {
            try {
                return chatOnce(token, candidate, messages, onPartial)
            } catch (e: QwenException) {
                lastError = e
                // only "this model is not on your account" is worth another model
                if (e.httpStatus != 404) throw e
            }
        }
        throw lastError ?: QwenException(QwenClient.MSG_SERVER_DOWN)
    }

    private fun chatOnce(
        token: String,
        model: String,
        messages: List<Turn>,
        onPartial: (String) -> Unit
    ): QwenClient.Answer {
        val body = buildBody(model, messages, stream = true)
        var conn: HttpURLConnection? = null
        try {
            conn = URL(ENDPOINT).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "text/event-stream")
            conn.setRequestProperty("Authorization", "Bearer " + token)
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code !in 200..299) {
                val raw = readAll(conn.errorStream)
                val detail = describe(code, raw)
                val message = when (code) {
                    401, 403 -> MSG_KEY_INVALID + "\n" + detail
                    404 -> MSG_MODEL + "\n" + detail
                    429 -> MSG_LIMIT + "\n" + detail
                    else -> "هاجينج فيس رفض الطلب.\n" + detail
                }
                throw QwenException(message, detail, code)
            }

            val contentType = conn.contentType ?: ""
            val answer: QwenClient.Answer = if (contentType.contains("event-stream")) {
                val reader = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
                val result = parseStreamAnswer(reader, onPartial)
                reader.close()
                result
            } else {
                val raw = readAll(conn.inputStream)
                QwenClient.Answer(extractContent(raw), true, raw.contains("\"finish_reason\":\"length\""))
            }
            val cleaned = text(answer.text)
            if (cleaned.isBlank()) throw QwenException(QwenClient.MSG_EMPTY)
            return QwenClient.Answer(cleaned, answer.complete, answer.truncated)
        } catch (e: QwenException) {
            throw e
        } catch (e: Exception) {
            throw QwenException(QwenClient.MSG_NO_NETWORK, e.toString())
        } finally {
            conn?.disconnect()
        }
    }

    /** "HTTP 403: ..." plus a short excerpt of the server's own words, never the key. */
    fun describe(code: Int, body: String): String {
        val clean = body.replace(Regex("\\s+"), " ").trim().take(200)
        return if (clean.isEmpty()) "HTTP " + code else "HTTP " + code + ": " + clean
    }

    /** One tiny request used by the "test the key" button. */
    fun probe(token: String): String {
        if (token.isBlank()) throw QwenException(MSG_KEY_MISSING)
        val body = buildBody(DEFAULT_MODEL, listOf(Turn("user", "قل تم")), stream = false)
        var conn: HttpURLConnection? = null
        try {
            conn = URL(ENDPOINT).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = 60_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Authorization", "Bearer " + token)
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val raw = readAll(conn.errorStream)
                throw QwenException(describe(code, raw), describe(code, raw), code)
            }
            val answer = extractContent(readAll(conn.inputStream))
            if (answer.isBlank()) throw QwenException("رد فارغ — المفتاح مقبول بس الرد جه فاضي.")
            return answer
        } catch (e: QwenException) {
            throw e
        } catch (e: Exception) {
            throw QwenException("مشكلة اتصال: " + (e.message ?: e.javaClass.simpleName), e.toString())
        } finally {
            conn?.disconnect()
        }
    }

    private fun text(raw: String): String =
        raw.replace(Regex("\\n\\n---\\n\\*⚡.*\\*\\s*$", RegexOption.DOT_MATCHES_ALL), "").trimEnd()

    /** Reads an OpenAI-style SSE stream and returns the whole answer. */
    fun parseStream(reader: BufferedReader, onPartial: (String) -> Unit = {}): String =
        parseStreamAnswer(reader, onPartial).text

    /**
     * Like [parseStream] but also says whether the model stopped because it hit its output
     * limit (`finish_reason: "length"`), which means the answer was cut short.
     */
    fun parseStreamAnswer(
        reader: BufferedReader,
        onPartial: (String) -> Unit = {}
    ): QwenClient.Answer {
        val answer = StringBuilder()
        val data = StringBuilder()
        var hitLimit = false
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) {
                val payload = data.toString().trim()
                data.setLength(0)
                if (payload.isEmpty()) continue
                if (payload == "[DONE]") break
                if (payload.contains("\"finish_reason\":\"length\"")) hitLimit = true
                val piece = extractContent(payload)
                if (piece.isNotEmpty()) {
                    answer.append(piece)
                    onPartial(answer.toString())
                }
            } else if (line.startsWith("data:")) {
                if (data.isNotEmpty()) data.append('\n')
                data.append(line.substring(5).trimStart())
            }
        }
        return QwenClient.Answer(answer.toString(), true, hitLimit)
    }

    /** Pulls the assistant text out of one OpenAI-shaped JSON object. */
    fun extractContent(json: String): String {
        val key = "\"content\""
        var from = 0
        while (true) {
            val at = json.indexOf(key, from)
            if (at < 0) return ""
            var i = json.indexOf(':', at + key.length)
            if (i < 0) return ""
            i++
            while (i < json.length && json[i] == ' ') i++
            if (i < json.length && json[i] == '"') {
                val sb = StringBuilder()
                i++
                while (i < json.length) {
                    val c = json[i]
                    if (c == '\\' && i + 1 < json.length) {
                        val e = json[i + 1]
                        when (e) {
                            'n' -> sb.append('\n')
                            't' -> sb.append('\t')
                            'r' -> sb.append('\r')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> {
                                if (i + 5 < json.length) {
                                    val code = json.substring(i + 2, i + 6).toIntOrNull(16)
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
            from = at + key.length
        }
    }

    /** The request body for the router. */
    fun buildBody(model: String, messages: List<Turn>, stream: Boolean = true): String {
        val sb = StringBuilder()
        sb.append("{\"model\":\"").append(QwenClient.escapeJson(model)).append("\",")
        sb.append("\"stream\":").append(if (stream) "true" else "false").append(',')
        sb.append("\"max_tokens\":2048,\"temperature\":0.7,")
        sb.append("\"messages\":[")
        for ((index, turn) in messages.withIndex()) {
            if (index > 0) sb.append(',')
            sb.append("{\"role\":\"").append(QwenClient.escapeJson(turn.role)).append("\",")
            sb.append("\"content\":\"").append(QwenClient.escapeJson(turn.content)).append("\"}")
        }
        sb.append("]}")
        return sb.toString()
    }

    /** Turns the saved conversation into request messages. */
    fun buildMessages(
        history: List<Message>,
        newText: String,
        budget: Int = 12000,
        instructions: String = ""
    ): List<Turn> {
        val turns = ArrayList<Turn>()
        for (m in history) {
            if (m.role == "user" || m.role == "assistant") {
                turns.add(Turn(m.role, m.text.trim()))
            }
        }
        if (turns.isNotEmpty() && turns[turns.size - 1].role == "user" &&
            turns[turns.size - 1].content == newText.trim()
        ) {
            turns.removeAt(turns.size - 1)
        }
        // keep the newest turns; drop the oldest when the conversation gets long
        var used = 0
        val kept = ArrayList<Turn>()
        var i = turns.size - 1
        while (i >= 0) {
            val t = turns[i]
            if (kept.isNotEmpty() && used + t.content.length > budget) break
            kept.add(0, t)
            used += t.content.length
            i--
        }
        kept.add(Turn("user", newText.trim()))
        if (instructions.isNotBlank()) kept.add(0, Turn("system", instructions.trim()))
        return kept
    }

    private fun readAll(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
