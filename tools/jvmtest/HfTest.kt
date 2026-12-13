import com.tefaalexandria.qwenchat.HfClient
import com.tefaalexandria.qwenchat.Message
import com.tefaalexandria.qwenchat.QwenClient
import java.io.BufferedReader
import java.io.StringReader

var failures = 0

fun check(name: String, cond: Boolean, extra: String = "") {
    if (cond) println("PASS  " + name) else {
        failures++
        println("FAIL  " + name + "   " + extra)
    }
}

fun main() {
    // --- streaming chunks, the shape the router sends -------------------------
    val sse = """
        data: {"id":"x","choices":[{"index":0,"delta":{"role":"assistant","content":""},"finish_reason":null}]}

        data: {"id":"x","choices":[{"index":0,"delta":{"content":"أهلاً"},"finish_reason":null}]}

        data: {"id":"x","choices":[{"index":0,"delta":{"content":" بك"},"finish_reason":null}]}

        data: [DONE]

    """.trimIndent().replace("\n", "\r\n")

    val partials = ArrayList<String>()
    val streamed = HfClient.parseStream(BufferedReader(StringReader(sse))) { partials.add(it) }
    check("streamed answer assembled", streamed == "أهلاً بك", "got: " + streamed)
    check("partials reported", partials == listOf("أهلاً", "أهلاً بك"), "got: " + partials)

    // --- a non-streaming body -------------------------------------------------
    val json = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"رد كامل\"}}]}"
    check("non-streaming content extracted", HfClient.extractContent(json) == "رد كامل")

    // --- error bodies must not be mistaken for answers ------------------------
    check("error body has no content", HfClient.extractContent("{\"error\":{\"message\":\"unauthorized\"}}") == "")
    check("null content ignored", HfClient.extractContent("{\"delta\":{\"content\":null}}") == "")

    // --- request body ---------------------------------------------------------
    val body = HfClient.buildBody("Qwen/Qwen3-8B", listOf(
        HfClient.Turn("user", "سؤال فيه \"علامات\" وسطر\nجديد"),
        HfClient.Turn("assistant", "رد")
    ))
    check("body has model", body.contains("\"model\":\"Qwen/Qwen3-8B\""))
    check("body asks for streaming", body.contains("\"stream\":true"))
    check("body escapes quotes", body.contains("\\\"علامات\\\""))
    check("body escapes newlines", body.contains("\\nجديد"))
    check("body keeps message order", body.indexOf("سؤال") < body.indexOf("\"رد\""))

    // --- history to messages --------------------------------------------------
    val history = ArrayList<Message>()
    history.add(Message(1, "user", 1, "sent", "عرّفني بنفسك"))
    history.add(Message(2, "assistant", 2, "done", "أنا Qwen"))
    history.add(Message(3, "error", 3, "failed", "خطأ"))
    history.add(Message(4, "user", 4, "sent", "طيب إيه أخبارك؟"))

    val messages = HfClient.buildMessages(history, "طيب إيه أخبارك؟")
    check("history sent as messages", messages.size == 3, "got: " + messages.size)
    check("error turns left out", messages.none { it.content == "خطأ" })
    check("new message last and only once", messages.last().content == "طيب إيه أخبارك؟" &&
        messages.count { it.content == "طيب إيه أخبارك؟" } == 1)
    check("roles alternate correctly", messages[0].role == "user" && messages[1].role == "assistant")

    // first message of a conversation goes alone
    val first = HfClient.buildMessages(ArrayList(), "أول رسالة")
    check("first message alone", first.size == 1 && first[0].content == "أول رسالة")

    // long history is trimmed from the oldest side
    val long = ArrayList<Message>()
    for (i in 1..30) {
        long.add(Message(i.toLong(), if (i % 2 == 0) "assistant" else "user", i.toLong(), "done", "رسالة " + i + " " + "ك".repeat(800)))
    }
    val trimmed = HfClient.buildMessages(long, "الجديد")
    check("long history trimmed", trimmed.size < 30, "kept: " + trimmed.size)
    check("newest kept when trimming", trimmed[trimmed.size - 2].content.startsWith("رسالة 30"))

    // --- the Space fallback still parses its own shape ------------------------
    val spaceStream = "event: heartbeat\ndata: null\n\nevent: complete\ndata: [\"رد من الـSpace\", null]\n\n"
    check(
        "space fallback still works",
        QwenClient.parseStream(BufferedReader(StringReader(spaceStream))) == "رد من الـSpace"
    )

    println(if (failures == 0) "ALL HF TESTS PASSED" else failures.toString() + " FAILURES")
    if (failures != 0) System.exit(1)
}
