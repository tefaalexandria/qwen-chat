import com.tefaalexandria.qwenchat.ChatBus

var failures = 0
fun check(name: String, cond: Boolean, extra: String = "") {
    if (cond) println("PASS  " + name) else { failures++; println("FAIL  " + name + "  " + extra) }
}

fun main() {
    check("starts with nothing streaming", ChatBus.liveText == null)

    val seen = ArrayList<String?>()
    val listener: (String?) -> Unit = { seen.add(it) }
    ChatBus.add(listener)

    ChatBus.publish("مرح")
    ChatBus.publish("مرحبا")
    check("listener receives every chunk", seen == listOf("مرح", "مرحبا"), "got: " + seen)
    check("latest text is kept for a screen that reopens", ChatBus.liveText == "مرحبا")

    ChatBus.publish(null)
    check("clearing marks the end", ChatBus.liveText == null && seen.last() == null)

    // a listener that throws must not stop the others
    val after = ArrayList<String?>()
    val broken: (String?) -> Unit = { throw IllegalStateException("screen gone") }
    ChatBus.add(broken)
    ChatBus.add { after.add(it) }
    ChatBus.publish("نص")
    check("a broken listener does not break the rest", after == listOf("نص"), "got: " + after)

    ChatBus.remove(listener)
    ChatBus.remove(broken)
    ChatBus.publish("بعد الإزالة")
    check("removed listener stops receiving", seen.last() == "نص", "got: " + seen)

    println(if (failures == 0) "ALL BUS TESTS PASSED" else failures.toString() + " FAILURES")
    if (failures != 0) System.exit(1)
}
