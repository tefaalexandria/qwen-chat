import com.tefaalexandria.qwenchat.Base64Codec
import com.tefaalexandria.qwenchat.ChatStore
import com.tefaalexandria.qwenchat.KeyValueStore
import com.tefaalexandria.qwenchat.Pending

class MapStore : KeyValueStore {
    val map = HashMap<String, String>()
    override fun get(key: String): String? = map[key]
    override fun put(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
}

var failures = 0
fun check(name: String, cond: Boolean, extra: String = "") {
    if (cond) println("PASS  " + name) else { failures++; println("FAIL  " + name + "  " + extra) }
}

fun main() {
    // base64 round trip, including Arabic, emoji, newlines and the field separator
    val samples = listOf(
        "مرحبا بالعالم",
        "line1\nline2\r\nline3",
        "a|b|c",
        "emoji 🙂 and ⚡ and ٤٥٦",
        "",
        "x".repeat(5000)
    )
    for (s in samples) {
        check("base64 round trip len=" + s.length, Base64Codec.decode(Base64Codec.encode(s)) == s)
    }

    val kv = MapStore()
    val store = ChatStore(kv)
    val conv = store.currentId()
    check("empty history", store.messages(conv).isEmpty())
    store.append(conv, "user", "إزيك يا أحمد؟", "sent")
    store.append(conv, "assistant", "أهلاً | تمام\nالحمد لله", "done")
    val msgs = store.messages(conv)
    check("two messages kept", msgs.size == 2, "got " + msgs.size)
    check("first text intact", msgs[0].text == "إزيك يا أحمد؟")
    check("second text keeps pipe and newline", msgs[1].text == "أهلاً | تمام\nالحمد لله", "got " + msgs[1].text)
    check("roles kept", msgs[0].role == "user" && msgs[1].role == "assistant")

    // a fresh store over the same storage sees the same conversation (app restarted)
    val store2 = ChatStore(kv)
    check("history survives a restart", store2.messages(store2.currentId()).size == 2)

    // pending request survives too
    store2.setPending(Pending(conv, "سؤال طويل | فيه شرطة", "evt-123", 1700000000000L))
    val p = ChatStore(kv).pending()
    check(
        "pending kept",
        p != null && p.convId == conv && p.text == "سؤال طويل | فيه شرطة" &&
            p.eventId == "evt-123" && p.startedAt == 1700000000000L,
        "got " + p
    )
    store.clearPending()
    check("pending cleared", ChatStore(kv).pending() == null)

    // trimming
    val kv2 = MapStore()
    val s3 = ChatStore(kv2)
    val c3 = s3.currentId()
    for (i in 1..520) s3.append(c3, "user", "m" + i, "sent")
    val trimmed = s3.messages(c3)
    check("history capped at 500", trimmed.size == 500, "got " + trimmed.size)
    check(
        "oldest dropped, newest kept",
        trimmed[0].text == "m21" && trimmed[499].text == "m520",
        "got " + trimmed[0].text + " .. " + trimmed[499].text
    )

    // clearing one conversation empties it and keeps the row
    s3.clearConversation(c3)
    check("clear empties history", s3.messages(c3).isEmpty())
    check("clear keeps the conversation row", s3.conversations().any { it.id == c3 })

    // damaged line does not kill the rest
    val kv4 = MapStore()
    val s4 = ChatStore(kv4)
    val c4 = s4.currentId()
    s4.append(c4, "user", "ok", "sent")
    s4.append(c4, "assistant", "ok2", "done")
    val good = kv4.map["conv_" + c4]!!
    kv4.map["conv_" + c4] = good.replace("\n", "garbage-line\n", false).let { "garbage-line\n" + it }
    check("damaged line skipped", ChatStore(kv4).messages(c4).size == 2, "got " + ChatStore(kv4).messages(c4).size)

    // theme default and persistence
    check("theme default is system", ChatStore(kv4).theme() == "system")
    ChatStore(kv4).setTheme("dark")
    check("theme persisted", ChatStore(kv4).theme() == "dark")

    println(if (failures == 0) "ALL STORE TESTS PASSED" else (failures.toString() + " FAILURES"))
    if (failures != 0) System.exit(1)
}
