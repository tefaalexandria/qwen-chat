import com.tefaalexandria.qwenchat.ChatService
import com.tefaalexandria.qwenchat.Message

/**
 * Calls the real ChatService.buildPrompt on the JVM. The class needs an instance, and the
 * Android Service constructor is a stub off-device, so the instance is allocated without
 * running the constructor; the method only touches its arguments.
 */
fun main() {
    val unsafeClass = Class.forName("sun.misc.Unsafe")
    val field = unsafeClass.getDeclaredField("theUnsafe")
    field.isAccessible = true
    val unsafe = field.get(null)
    val alloc = unsafeClass.getMethod("allocateInstance", Class::class.java)
    val service = alloc.invoke(unsafe, ChatService::class.java)

    val method = ChatService::class.java.getDeclaredMethod(
        "buildPrompt",
        List::class.java,
        String::class.java,
        Int::class.javaPrimitiveType,
        String::class.java
    )
    method.isAccessible = true

    fun build(history: List<Message>, text: String, budget: Int = 5000, instructions: String = ""): String =
        method.invoke(service, history, text, budget, instructions) as String

    val h = ArrayList<Message>()
    h.add(Message(1, "user", 1, "sent", "عرّفني بنفسك"))
    h.add(Message(2, "assistant", 2, "done", "أنا Qwen، مساعد ذكي."))
    h.add(Message(3, "error", 3, "failed", "خطأ اتصال"))
    h.add(Message(4, "user", 4, "sent", "إيه عاصمة مصر؟"))

    val p = build(h, "إيه عاصمة مصر؟")
    println("---- prompt with history ----")
    println(p)
    println("----")
    println("A previous user turn included: " + p.contains("عرّفني بنفسك"))
    println("B previous assistant turn included: " + p.contains("أنا Qwen"))
    println("C error line left out: " + !p.contains("خطأ اتصال"))
    println("D new message appears once: " + (p.split("إيه عاصمة مصر؟").size - 1 == 1))
    println("E ends with assistant cue: " + p.endsWith("Qwen:"))

    val solo = build(ArrayList(), "رسالة أولى")
    println("F first message sent as is: " + (solo == "رسالة أولى"))

    val big = ArrayList<Message>()
    for (i in 1..40) {
        big.add(Message(i.toLong(), if (i % 2 == 0) "assistant" else "user", i.toLong(), "done", "رسالة رقم " + i + " " + "ك".repeat(200)))
    }
    val bp = build(big, "السؤال الجديد")
    println("G context capped near 5000 chars: " + bp.length + " -> " + (bp.length < 5400))
    println("H newest turn kept: " + bp.contains("رسالة رقم 40"))
    println("I oldest turn dropped: " + !bp.contains("رسالة رقم 1 "))
}
