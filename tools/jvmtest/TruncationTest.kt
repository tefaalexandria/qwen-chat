import com.tefaalexandria.qwenchat.HfClient
import com.tefaalexandria.qwenchat.QwenClient
import java.io.BufferedReader
import java.io.StringReader

var failures = 0
fun check(name: String, cond: Boolean, extra: String = "") {
    if (cond) println("PASS  " + name) else { failures++; println("FAIL  " + name + "   " + extra) }
}

fun ev(vararg lines: String): String = lines.joinToString("\n") + "\n\n"
fun sse(vararg events: String): String = events.joinToString("")

fun main() {
    // the Space says how many tokens it produced; at its cap the answer was cut short
    val atCap = sse(
        ev("event: generating", "data: [\"نص طويل\", null]"),
        ev("event: complete", "data: [\"نص طويل\\n\\n---\\n*⚡ 4096 tokens · 300.0 s · 13.6 tok/s*\", null]")
    )
    val cut = QwenClient.parseStreamAnswer(BufferedReader(StringReader(atCap)))
    check("answer at the token cap is marked cut", cut.truncated, "truncated=" + cut.truncated)
    check("the footer is still stripped", !cut.text.contains("⚡"), cut.text)
    check("the text itself is kept", cut.text.startsWith("نص طويل"))

    val under = sse(
        ev("event: complete", "data: [\"رد قصير\\n\\n---\\n*⚡ 90 tokens · 3.6 s · 24.7 tok/s*\", null]")
    )
    val fine = QwenClient.parseStreamAnswer(BufferedReader(StringReader(under)))
    check("a normal answer is not marked cut", !fine.truncated)
    check("a normal answer is complete", fine.complete)

    // an empty complete keeps the streamed text and is complete but not truncated
    val emptyComplete = sse(
        ev("event: generating", "data: [\"نص وصل\", null]"),
        ev("event: complete", "data: [\"\", null]")
    )
    val fromPartials = QwenClient.parseStreamAnswer(BufferedReader(StringReader(emptyComplete)))
    check("empty complete keeps streamed text", fromPartials.text == "نص وصل", fromPartials.text)

    // a stream that stops early is kept and not complete
    val stopped = sse(ev("event: generating", "data: [\"نص\", null]"))
    val partial = QwenClient.parseStreamAnswer(BufferedReader(StringReader(stopped)))
    check("stopped stream is unfinished", !partial.complete)

    // the router signals a cut answer with finish_reason "length"
    val routerCut = sse(
        ev("data: {\"choices\":[{\"delta\":{\"content\":\"نص\"}}]}"),
        ev("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"length\"}]}"),
        ev("data: [DONE]")
    )
    val routerAnswer = HfClient.parseStreamAnswer(BufferedReader(StringReader(routerCut)))
    check("router length stop is marked cut", routerAnswer.truncated)
    check("router text kept", routerAnswer.text == "نص", routerAnswer.text)

    val routerOk = sse(
        ev("data: {\"choices\":[{\"delta\":{\"content\":\"رد\"}}]}"),
        ev("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}"),
        ev("data: [DONE]")
    )
    val okAnswer = HfClient.parseStreamAnswer(BufferedReader(StringReader(routerOk)))
    check("router normal stop is not cut", !okAnswer.truncated && okAnswer.text == "رد")

    println(if (failures == 0) "ALL TRUNCATION TESTS PASSED" else failures.toString() + " FAILURES")
    if (failures != 0) System.exit(1)
}
