package com.tefaalexandria.qwenchat

import android.content.Context
import android.content.SharedPreferences

/** One line of the conversation. role is user / assistant / error. */
data class Message(val id: Long, val role: String, val ts: Long, val status: String, val text: String)

/** The request that is still waiting for an answer, so it can be picked up again. */
data class Pending(val text: String, val eventId: String?, val startedAt: Long)

/** Tiny key/value surface so the store can be exercised off-device. */
interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
}

class PrefsStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }
}

/**
 * Conversation history kept on the device so it survives closing the app.
 * Each message is one line: id|role|ts|status|base64(text)
 */
class ChatStore(private val kv: KeyValueStore) {

    constructor(context: Context) : this(
        PrefsStore(context.applicationContext.getSharedPreferences("qwenchat", Context.MODE_PRIVATE))
    )

    @Synchronized
    fun messages(): List<Message> {
        val raw = kv.get(KEY_HISTORY) ?: return ArrayList()
        val out = ArrayList<Message>()
        for (line in raw.split('\n')) {
            if (line.isEmpty()) continue
            val parts = line.split('|')
            if (parts.size < 5) continue
            try {
                out.add(
                    Message(
                        parts[0].toLong(),
                        parts[1],
                        parts[2].toLong(),
                        parts[3],
                        Base64Codec.decode(parts[4])
                    )
                )
            } catch (ignored: Exception) {
                // skip a damaged line instead of losing the whole history
            }
        }
        return out
    }

    @Synchronized
    fun append(role: String, text: String, status: String): Message {
        val now = System.currentTimeMillis()
        val msg = Message(now, role, now, status, text)
        val list = ArrayList(messages())
        list.add(msg)
        while (list.size > MAX_MESSAGES) list.removeAt(0)
        write(list)
        return msg
    }

    @Synchronized
    fun clear() {
        kv.remove(KEY_HISTORY)
        kv.remove(KEY_PENDING)
    }

    @Synchronized
    fun pending(): Pending? {
        val raw = kv.get(KEY_PENDING) ?: return null
        val parts = raw.split('|')
        if (parts.size < 3) return null
        return try {
            val eventId = parts[1].let { if (it.isEmpty()) null else it }
            Pending(Base64Codec.decode(parts[0]), eventId, parts[2].toLong())
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    fun setPending(p: Pending) {
        kv.put(KEY_PENDING, Base64Codec.encode(p.text) + "|" + (p.eventId ?: "") + "|" + p.startedAt)
    }

    @Synchronized
    fun clearPending() {
        kv.remove(KEY_PENDING)
    }

    /** Standing instructions the person wants in front of every message. */
    fun instructions(): String = kv.get(KEY_INSTRUCTIONS) ?: ""

    fun setInstructions(value: String) {
        if (value.isBlank()) kv.remove(KEY_INSTRUCTIONS) else kv.put(KEY_INSTRUCTIONS, value)
    }

    /** "system", "dark" or "light". */
    fun theme(): String = kv.get(KEY_THEME) ?: "system"

    fun setTheme(value: String) {
        kv.put(KEY_THEME, value)
    }

    private fun write(list: List<Message>) {
        val sb = StringBuilder()
        for (m in list) {
            sb.append(m.id).append('|').append(m.role).append('|').append(m.ts).append('|')
                .append(m.status).append('|').append(Base64Codec.encode(m.text)).append('\n')
        }
        kv.put(KEY_HISTORY, sb.toString())
    }

    companion object {
        private const val KEY_HISTORY = "history"
        private const val KEY_PENDING = "pending"
        private const val KEY_THEME = "theme"
        private const val KEY_INSTRUCTIONS = "instructions"
        const val MAX_MESSAGES = 500
    }
}
