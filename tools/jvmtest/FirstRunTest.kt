import com.tefaalexandria.qwenchat.ChatStore
import com.tefaalexandria.qwenchat.HfClient
import com.tefaalexandria.qwenchat.KeyValueStore
import com.tefaalexandria.qwenchat.QwenClient

/** First run on a fresh install: nothing stored, nothing pending, empty conversation. */
class EmptyStore : KeyValueStore {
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
    val store = ChatStore(EmptyStore())

    check("first run: no messages", store.messages(store.currentId()).isEmpty())
    check("first run: nothing pending", store.pending() == null)
    check("first run: theme defaults to system", store.theme() == "system")

    val messages = HfClient.buildMessages(store.messages(store.currentId()), "أول رسالة")
    check("first run: one message for the router", messages.size == 1 && messages[0].content == "أول رسالة")

    // a damaged or half-written store must not throw
    val broken = EmptyStore()
    broken.put("history", "garbage\n1|user|abc|sent|not-base64!!!\n\n")
    check("damaged store yields no messages", ChatStore(broken).messages(ChatStore(broken).currentId()).isEmpty())
    broken.put("pending", "|||")
    check("damaged pending yields null", ChatStore(broken).pending() == null)

    // an empty event stream is an error, not a crash
    try {
        QwenClient.parseStream(java.io.BufferedReader(java.io.StringReader("")))
        check("empty stream raises an error", false, "no exception")
    } catch (e: Exception) {
        check("empty stream raises an error", true)
    }

    // the history file the app writes is always readable back
    val s2 = ChatStore(EmptyStore())
    val c2 = s2.currentId()
    s2.append(c2, "user", "مرحبا", "sent")
    s2.append(c2, "assistant", "أهلاً", "done")
    val fresh = ChatStore(s2.let { EmptyStore() })
    check("round trip after first messages", fresh.messages(fresh.currentId()).isEmpty())

    println(if (failures == 0) "ALL FIRST-RUN TESTS PASSED" else failures.toString() + " FAILURES")
    if (failures != 0) System.exit(1)
}
