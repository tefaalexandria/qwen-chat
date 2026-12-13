package com.tefaalexandria.qwenchat

import android.content.Context
import android.content.SharedPreferences

/** One line of a conversation. role is user / assistant / error. */
data class Message(val id: Long, val role: String, val ts: Long, val status: String, val text: String)

/** A saved conversation shown in the drawer. An empty title means "not named yet". */
data class Conversation(val id: Long, val title: String, val updated: Long, val count: Int)

/** The request that is still waiting for an answer, so it can be picked up again. */
data class Pending(val convId: Long, val text: String, val eventId: String?, val startedAt: Long)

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
 * Conversations kept on the device so they survive closing the app.
 *
 * Layout in prefs:
 *   conv_index  -> one line per conversation: id|updated|count|base64(title)
 *   conv_<id>   -> the messages of that conversation: id|role|ts|status|base64(text)
 *   current     -> the conversation the app opens on
 *
 * Version 1.1.1 kept a single conversation under "history"; that one is moved into a real
 * conversation the first time the new build reads the store, so nobody loses their chat.
 */
class ChatStore(private val kv: KeyValueStore) {

    constructor(context: Context) : this(
        PrefsStore(context.applicationContext.getSharedPreferences("qwenchat", Context.MODE_PRIVATE))
    )

    // ------------------------------------------------------------ conversations

    @Synchronized
    fun conversations(): List<Conversation> {
        migrateIfNeeded()
        return parseIndex()
    }

    /** Reads the drawer rows without touching migration (migration calls this itself). */
    private fun parseIndex(): List<Conversation> {
        val out = ArrayList<Conversation>()
        for (line in (kv.get(KEY_INDEX) ?: "").split('\n')) {
            if (line.isEmpty()) continue
            val parts = line.split('|')
            if (parts.size < 4) continue
            try {
                out.add(
                    Conversation(
                        parts[0].toLong(),
                        Base64Codec.decode(parts[3]),
                        parts[1].toLong(),
                        parts[2].toInt()
                    )
                )
            } catch (ignored: Exception) {
                // skip a damaged line instead of losing every conversation
            }
        }
        out.sortByDescending { it.updated }
        return out
    }

    @Synchronized
    fun conversation(id: Long): Conversation? = conversations().firstOrNull { it.id == id }

    /** Creates an empty conversation and makes it the current one. */
    @Synchronized
    fun newConversation(title: String = ""): Long {
        migrateIfNeeded()
        val list = ArrayList(conversations())
        var id = kv.get(KEY_NEXT_ID)?.toLongOrNull() ?: 1L
        if (id <= 0) id = 1L
        kv.put(KEY_NEXT_ID, (id + 1).toString())
        list.add(Conversation(id, title, System.currentTimeMillis(), 0))
        writeIndex(list)
        kv.put(KEY_CURRENT, id.toString())
        return id
    }

    @Synchronized
    fun rename(id: Long, title: String) {
        val list = ArrayList(conversations())
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return
        list[i] = list[i].copy(title = title.trim(), updated = System.currentTimeMillis())
        writeIndex(list)
    }

    /** Removes a conversation and its messages. Returns the id the app should show next. */
    @Synchronized
    fun delete(id: Long): Long {
        val list = ArrayList(conversations())
        list.removeAll { it.id == id }
        kv.remove(messagesKey(id))
        writeIndex(list)
        val p = pending()
        if (p != null && p.convId == id) kv.remove(KEY_PENDING)
        var next = list.firstOrNull()?.id ?: 0L
        if (next == 0L) next = newConversation()
        if (kv.get(KEY_CURRENT)?.toLongOrNull() == id) kv.put(KEY_CURRENT, next.toString())
        return next
    }

    /** The conversation to show. Always points at something that exists. */
    @Synchronized
    fun currentId(): Long {
        migrateIfNeeded()
        val list = conversations()
        val saved = kv.get(KEY_CURRENT)?.toLongOrNull()
        if (saved != null && list.any { it.id == saved }) return saved
        if (list.isNotEmpty()) {
            kv.put(KEY_CURRENT, list[0].id.toString())
            return list[0].id
        }
        return newConversation()
    }

    @Synchronized
    fun setCurrent(id: Long) {
        kv.put(KEY_CURRENT, id.toString())
    }

    /** Drops the empty conversations left behind when the app opens a new chat and closes it. */
    @Synchronized
    fun dropEmptyExcept(id: Long) {
        val list = ArrayList(conversations())
        val keep = ArrayList<Conversation>()
        var changed = false
        for (c in list) {
            if (c.count == 0 && c.id != id) {
                kv.remove(messagesKey(c.id))
                changed = true
            } else {
                keep.add(c)
            }
        }
        if (changed) writeIndex(keep)
    }

    // ---------------------------------------------------------------- messages

    @Synchronized
    fun messages(convId: Long): List<Message> {
        val raw = kv.get(messagesKey(convId)) ?: return ArrayList()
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
                // skip a damaged line instead of losing the whole conversation
            }
        }
        return out
    }

    @Synchronized
    fun append(convId: Long, role: String, text: String, status: String): Message {
        val now = System.currentTimeMillis()
        // a conversation deleted while its reply was in flight must not come back to life
        if (conversations().none { it.id == convId }) return Message(now, role, now, status, text)
        val msg = Message(now, role, now, status, text)
        val list = ArrayList(messages(convId))
        list.add(msg)
        while (list.size > MAX_MESSAGES) list.removeAt(0)
        writeMessages(convId, list)

        // keep the drawer row in step: count, order, and an automatic title from the first line
        val convs = ArrayList(conversations())
        val i = convs.indexOfFirst { it.id == convId }
        if (i < 0) {
            convs.add(Conversation(convId, autoTitle(role, text), now, list.size))
        } else {
            val c = convs[i]
            val title = if (c.title.isBlank() && role == "user") autoTitle(role, text) else c.title
            convs[i] = c.copy(title = title, updated = now, count = list.size)
        }
        writeIndex(convs)
        return msg
    }

    @Synchronized
    fun clearConversation(convId: Long) {
        kv.remove(messagesKey(convId))
        val list = ArrayList(conversations())
        val i = list.indexOfFirst { it.id == convId }
        if (i >= 0) {
            list[i] = list[i].copy(count = 0, updated = System.currentTimeMillis())
            writeIndex(list)
        }
        val p = pending()
        if (p != null && p.convId == convId) kv.remove(KEY_PENDING)
    }

    private fun autoTitle(role: String, text: String): String {
        if (role != "user") return ""
        val oneLine = text.replace('\n', ' ').trim()
        return if (oneLine.length <= TITLE_MAX) oneLine else oneLine.substring(0, TITLE_MAX) + "…"
    }

    // ----------------------------------------------------------------- pending

    @Synchronized
    fun pending(): Pending? {
        val raw = kv.get(KEY_PENDING) ?: return null
        val parts = raw.split('|')
        if (parts.size < 4) return null
        return try {
            val eventId = parts[2].let { if (it.isEmpty()) null else it }
            Pending(parts[0].toLong(), Base64Codec.decode(parts[1]), eventId, parts[3].toLong())
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    fun setPending(p: Pending) {
        kv.put(
            KEY_PENDING,
            p.convId.toString() + "|" + Base64Codec.encode(p.text) + "|" + (p.eventId ?: "") +
                "|" + p.startedAt
        )
    }

    @Synchronized
    fun clearPending() {
        kv.remove(KEY_PENDING)
    }

    // -------------------------------------------------------------- preferences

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

    // ----------------------------------------------------------------- private

    /**
     * 1.1.1 kept one conversation under "history" and a pending request without a conversation
     * id. Both are moved over once, so an update never loses the chat that was on screen.
     */
    private fun migrateIfNeeded() {
        if (kv.get(KEY_MIGRATED) == "1") return
        val old = kv.get(KEY_OLD_HISTORY)
        val oldPending = kv.get(KEY_PENDING)
        if (old.isNullOrBlank() && oldPending.isNullOrBlank()) {
            kv.put(KEY_MIGRATED, "1")
            return
        }
        kv.put(KEY_MIGRATED, "1")
        if (kv.get(KEY_INDEX).isNullOrBlank()) {
            val id = 1L
            val msgs = old ?: ""
            kv.put(messagesKey(id), msgs)
            var title = ""
            var count = 0
            for (line in msgs.split('\n')) {
                if (line.isEmpty()) continue
                val parts = line.split('|')
                if (parts.size < 5) continue
                count++
                if (title.isEmpty() && parts[1] == "user") {
                    try {
                        title = autoTitle("user", Base64Codec.decode(parts[4]))
                    } catch (ignored: Exception) {
                    }
                }
            }
            writeIndex(arrayListOf(Conversation(id, title, System.currentTimeMillis(), count)))
            kv.put(KEY_CURRENT, id.toString())
            kv.put(KEY_NEXT_ID, "2")
        }
        if (oldPending != null) {
            val parts = oldPending.split('|')
            if (parts.size == 3) {
                // old shape: text|eventId|startedAt -> give it the first conversation
                val convId = parseIndex().firstOrNull()?.id ?: 1L
                kv.put(
                    KEY_PENDING,
                    convId.toString() + "|" + parts[0] + "|" + parts[1] + "|" + parts[2]
                )
            }
        }
        kv.remove(KEY_OLD_HISTORY)
        kv.put(KEY_MIGRATED, "1")
    }

    private fun writeIndex(list: List<Conversation>) {
        val sorted = ArrayList(list)
        sorted.sortByDescending { it.updated }
        val sb = StringBuilder()
        for (c in sorted) {
            sb.append(c.id).append('|').append(c.updated).append('|').append(c.count).append('|')
                .append(Base64Codec.encode(c.title)).append('\n')
        }
        kv.put(KEY_INDEX, sb.toString())
    }

    private fun writeMessages(convId: Long, list: List<Message>) {
        val sb = StringBuilder()
        for (m in list) {
            sb.append(m.id).append('|').append(m.role).append('|').append(m.ts).append('|')
                .append(m.status).append('|').append(Base64Codec.encode(m.text)).append('\n')
        }
        kv.put(messagesKey(convId), sb.toString())
    }

    private fun messagesKey(convId: Long) = "conv_$convId"

    companion object {
        private const val KEY_INDEX = "conv_index"
        private const val KEY_CURRENT = "current"
        private const val KEY_NEXT_ID = "next_id"
        private const val KEY_PENDING = "pending"
        private const val KEY_THEME = "theme"
        private const val KEY_INSTRUCTIONS = "instructions"
        private const val KEY_MIGRATED = "conv_migrated"
        private const val KEY_OLD_HISTORY = "history"
        const val MAX_MESSAGES = 500
        const val TITLE_MAX = 40
    }
}
