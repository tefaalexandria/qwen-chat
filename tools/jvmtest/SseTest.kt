import com.tefaalexandria.qwenchat.QwenClient
import com.tefaalexandria.qwenchat.QwenException
import java.io.BufferedReader
import java.io.StringReader

var failures = 0

fun check(name: String, cond: Boolean, extra: String = "") {
    if (cond) println("PASS  " + name) else {
        failures++
        println("FAIL  " + name + "   " + extra)
    }
}

/** One SSE event: its field lines followed by the blank line that ends it. */
fun ev(vararg lines: String): String = lines.joinToString("\n") + "\n\n"

/** A whole stream built from several events. */
fun sse(vararg events: String): String = events.joinToString("")

fun parse(raw: String, partials: MutableList<String> = ArrayList()): String =
    QwenClient.parseStream(BufferedReader(StringReader(raw))) { partials.add(it) }

fun expectError(name: String, raw: String, expectedMessage: String) {
    try {
        val got = parse(raw)
        check(name, false, "expected an error, got: " + got)
    } catch (e: QwenException) {
        check(name, e.message == expectedMessage, "got: " + e.message)
    }
}

fun main() {
    // 1. the ordinary shape: heartbeats, then a complete event carrying the answer
    val normal = sse(
        ev("event: heartbeat", "data: null"),
        ev("event: heartbeat", "data: null"),
        ev("event: complete", "data: [\"مرحبا يا أحمد\", null]")
    )
    check("normal complete answer", parse(normal) == "مرحبا يا أحمد", "got: " + parse(normal))

    // 2. complete arrives empty but the stream already sent the text in generating events
    val emptyComplete = sse(
        ev("event: heartbeat", "data: null"),
        ev("event: generating", "data: [\"مرح\", null]"),
        ev("event: generating", "data: [\"مرحبا يا أحمد\", null]"),
        ev("event: complete", "data: [\"\", null]")
    )
    val partials = ArrayList<String>()
    val fromPartials = parse(emptyComplete, partials)
    check("empty complete falls back to the streamed text", fromPartials == "مرحبا يا أحمد", "got: " + fromPartials)
    check("partials were reported", partials.size == 2 && partials[1] == "مرحبا يا أحمد", "got: " + partials)

    // 3. a null first element (tuple outputs) must be skipped
    check(
        "null element skipped",
        parse(sse(ev("event: complete", "data: [null, \"نص الرد\"]"))) == "نص الرد"
    )

    // 4. an object payload with a text field
    check(
        "object payload",
        parse(sse(ev("event: complete", "data: [{\"text\": \"نص داخل أوبجكت\"}]"))) == "نص داخل أوبجكت"
    )

    // 5. the server's own error event
    expectError(
        "server error event",
        sse(ev("event: heartbeat", "data: null"), ev("event: error", "data: \"404: Not Found\"")),
        QwenClient.MSG_SERVER_DOWN
    )

    // 6. stream closes with no complete event
    expectError(
        "stream cut before the answer",
        sse(ev("event: heartbeat", "data: null")),
        QwenClient.MSG_CUT
    )

    // 7. speed footer removed
    val withFooter = sse(
        ev("event: complete", "data: [\"نص الرد\\n\\n---\\n*⚡ 12 tokens · 3.1 s · 3.9 tok/s*\", null]")
    )
    check("speed footer stripped", parse(withFooter) == "نص الرد", "got: " + parse(withFooter))

    // 8. data split over several data: lines
    check(
        "multi-line data joined",
        parse(sse(ev("event: complete", "data: [\"سطر", "data: تاني\"]"))) == "سطر\nتاني"
    )

    // 9. unicode escapes inside the JSON
    check(
        "unicode escapes decoded",
        parse(sse(ev("event: complete", "data: [\"\\u0645\\u0631\\u062d\\u0628\\u0627\", null]"))) == "مرحبا"
    )

    // 10. a genuinely empty answer with nothing streamed
    expectError(
        "truly empty answer reported as empty",
        sse(ev("event: complete", "data: [\"\", null]")),
        QwenClient.MSG_EMPTY
    )

    // 11. heartbeat data is never mistaken for an answer
    expectError(
        "heartbeat only, no answer",
        sse(ev("event: heartbeat", "data: null"), ev("event: heartbeat", "data: null")),
        QwenClient.MSG_CUT
    )

    // 12. plain string payload
    check("plain string payload", parse(sse(ev("event: complete", "data: \"رد مباشر\""))) == "رد مباشر")

    // 13. quotes and newlines inside the answer survive
    check(
        "escaped quotes kept",
        parse(sse(ev("event: complete", "data: [\"قال: \\\"تمام\\\"\", null]"))) == "قال: \"تمام\""
    )

    // 14. footer-only answer is reported as empty rather than shown as a footer
    expectError(
        "footer-only answer is empty",
        sse(ev("event: complete", "data: [\"\\n\\n---\\n*⚡ 3 tokens · 0.1 s · 30 tok/s*\", null]")),
        QwenClient.MSG_EMPTY
    )

    // 15. a stream that stops after sending text keeps that text and marks it unfinished
    val cut = sse(
        ev("event: generating", "data: [\"نص وصل جزئيًا\", null]"),
        ev("event: heartbeat", "data: null")
    )
    val answer = QwenClient.parseStreamAnswer(BufferedReader(StringReader(cut)))
    check("partial answer kept", answer.text == "نص وصل جزئيًا", "got: " + answer.text)
    check("partial answer marked unfinished", !answer.complete)

    // 16. an error after some text keeps the text too
    try {
        QwenClient.parseStreamAnswer(
            BufferedReader(
                StringReader(
                    sse(
                        ev("event: generating", "data: [\"نص\", null]"),
                        ev("event: error", "data: \"boom\"")
                    )
                )
            )
        )
        check("error keeps partial", false, "no exception")
    } catch (e: QwenException) {
        check("error keeps partial", e.keepPartial == "نص", "got: " + e.keepPartial)
    }

    // 17. the crowded-server wording is not a failure message
    check(
        "silence message is about crowding",
        QwenClient.MSG_TIMEOUT.contains("مزحوم"),
        QwenClient.MSG_TIMEOUT
    )
    check("silence window is 15 minutes", QwenClient.SILENCE_LIMIT_MS == 900_000L)

    println(if (failures == 0) "ALL SSE TESTS PASSED" else failures.toString() + " FAILURES")
    if (failures != 0) System.exit(1)
}
