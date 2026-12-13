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
    check("empty history", store.messages().isEmpty())
    store.append("user", "إزيك يا أحمد؟", "sent")
    store.append("assistant", "أهلاً | تمام\nالحمد لله", "done")
    val msgs = store.messages()
    check("two messages kept", msgs.size == 2, "got " + msgs.size)
    check("first text intact", msgs[0].text == "إزيك يا أحمد؟")
    check("second text keeps pipe and newline", msgs[1].text == "أهلاً | تمام\nالحمد لله", "got " + msgs[1].text)
    check("roles kept", msgs[0].role == "user" && msgs[1].role == "assistant")

    // a fresh store over the same storage sees the same conversation (app restarted)
    val store2 = ChatStore(kv)
    check("history survives a restart", store2.messages().size == 2)

    // pending request survives too
    store2.setPending(Pending("سؤال طويل | فيه شرطة", "evt-123", 1700000000000L))
    val p = ChatStore(kv).pending()
    check("pending kept", p != null && p.text == "سؤال طويل | فيه شرطة" && p.eventId == "evt-123" && p.startedAt == 1700000000000L, "got " + p)
    store.clearPending()
    check("pending cleared", ChatStore(kv).pending() == null)

    // trimming
    val kv2 = MapStore()
    val s3 = ChatStore(kv2)
    for (i in 1..520) s3.append("user", "m" + i, "sent")
    val trimmed = s3.messages()
    check("history capped at 500", trimmed.size == 500, "got " + trimmed.size)
    check("oldest dropped, newest kept", trimmed[0].text == "m21" && trimmed[499].text == "m520", "got " + trimmed[0].text + " .. " + trimmed[499].text)

    // clear
    s3.clear()
    check("clear empties history", s3.messages().isEmpty())

    // damaged line does not kill the rest
    kv2.put("history", "1|user|1|sent|" + Base64Codec.encode("ok") + "\ngarbage-line\n2|assistant|2|done|" + Base64Codec.encode("ok2"))
    check("damaged line skipped", ChatStore(kv2).messages().size == 2)

    // theme default and persistence
    check("theme default is system", ChatStore(kv2).theme() == "system")
    ChatStore(kv2).setTheme("dark")
    check("theme persisted", ChatStore(kv2).theme() == "dark")

    println(if (failures == 0) "ALL STORE TESTS PASSED" else (failures.toString() + " FAILURES"))
    if (failures != 0) System.exit(1)
}
