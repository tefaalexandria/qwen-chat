import com.tefaalexandria.qwenchat.ChatService
import com.tefaalexandria.qwenchat.ChatStore
import com.tefaalexandria.qwenchat.HfClient
import com.tefaalexandria.qwenchat.KeyValueStore
import com.tefaalexandria.qwenchat.Message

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
    val kv = MapStore()
    val store = ChatStore(kv)
    check("empty by default", store.instructions() == "")
    store.setInstructions("خلّي الردود قصيرة")
    check("saved", store.instructions() == "خلّي الردود قصيرة")
    check("survives a restart", ChatStore(kv).instructions() == "خلّي الردود قصيرة")
    store.setInstructions("   ")
    check("blank clears it", ChatStore(kv).instructions() == "")

    store.setInstructions("خلّي الردود قصيرة وبالعامية")

    // router path: the instructions become the first system message
    val messages = HfClient.buildMessages(emptyList(), "إزيك", instructions = store.instructions())
    check("system turn first", messages[0].role == "system" && messages[0].content == "خلّي الردود قصيرة وبالعامية",
        messages.toString())
    check("user message after it", messages.last().role == "user" && messages.last().content == "إزيك")
    check("no system turn when empty", HfClient.buildMessages(emptyList(), "إزيك").size == 1)

    // Space path: the instructions lead the composed prompt
    val unsafeClass = Class.forName("sun.misc.Unsafe")
    val field = unsafeClass.getDeclaredField("theUnsafe")
    field.isAccessible = true
    val unsafe = field.get(null)
    val service = unsafeClass.getMethod("allocateInstance", Class::class.java)
        .invoke(unsafe, ChatService::class.java)
    val method = ChatService::class.java.getDeclaredMethod(
        "buildPrompt", List::class.java, String::class.java,
        Int::class.javaPrimitiveType, String::class.java
    )
    method.isAccessible = true

    @Suppress("UNCHECKED_CAST")
    fun build(history: List<Message>, text: String, instructions: String): String =
        method.invoke(service, history, text, 5000, instructions) as String

    val first = build(ArrayList(), "أول رسالة", "خلّي الردود قصيرة")
    check("instructions lead the plain message", first.startsWith("[تعليمات دائمة]"), first)
    check("instructions text present", first.contains("خلّي الردود قصيرة"), first)
    check("message still at the end", first.trimEnd().endsWith("أول رسالة"), first)

    val history = ArrayList<Message>()
    history.add(Message(1, "user", 1, "sent", "سؤال قديم"))
    history.add(Message(2, "assistant", 2, "done", "رد قديم"))
    history.add(Message(3, "user", 3, "sent", "سؤال جديد"))
    val withHistory = build(history, "سؤال جديد", "خلّي الردود قصيرة")
    check("instructions come before the history block",
        withHistory.indexOf("[تعليمات دائمة]") < withHistory.indexOf("[سياق المحادثة السابقة]"), withHistory)
    check("history still included", withHistory.contains("سؤال قديم"), withHistory)

    val none = build(ArrayList(), "أول رسالة", "")
    check("no header when there are no instructions", none == "أول رسالة", none)

    println(if (failures == 0) "ALL INSTRUCTIONS TESTS PASSED" else failures.toString() + " FAILURES")
    if (failures != 0) System.exit(1)
}
