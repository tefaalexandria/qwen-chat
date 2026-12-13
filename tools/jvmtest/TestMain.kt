import com.tefaalexandria.qwenchat.QwenClient
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val text = args.getOrNull(0) ?: "مرحبا"
    val t0 = System.currentTimeMillis()
    try {
        val id = QwenClient.start(text)
        println("event_id=" + id + "  (post took " + (System.currentTimeMillis() - t0) + " ms)")
        var last = 0L
        val reply = QwenClient.stream(id) { partial ->
            val now = System.currentTimeMillis()
            if (now - last > 3000) {
                last = now
                println("[partial " + partial.length + " chars at " + ((now - t0) / 1000) + "s]")
            }
        }
        println("REPLY " + reply.length + " chars in " + ((System.currentTimeMillis() - t0) / 1000) + "s")
        println("-----")
        println(reply)
        println("-----")
    } catch (e: Exception) {
        println("ERROR: " + e.message)
        exitProcess(1)
    }
}
