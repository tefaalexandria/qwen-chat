import com.tefaalexandria.qwenchat.Base64Codec
import com.tefaalexandria.qwenchat.ChatStore
import com.tefaalexandria.qwenchat.KeyValueStore
import com.tefaalexandria.qwenchat.Pending

class MapStore2 : KeyValueStore {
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
    val kv = MapStore2()
    val store = ChatStore(kv)

    // a fresh install always has one conversation to show
    val first = store.currentId()
    check("first run has one conversation", store.conversations().size == 1)
    check("first conversation is empty", store.messages(first).isEmpty())

    // sending the first line names the conversation after it
    store.append(first, "user", "ازاي ألاقي شغل محاسب في اسكندرية؟", "sent")
    val named = store.conversation(first)!!
    check("auto title from the first message", named.title == "ازاي ألاقي شغل محاسب في اسكندرية؟", "got " + named.title)
    check("count follows the messages", named.count == 1, "got " + named.count)

    // a long first line is cut with an ellipsis
    val second = store.newConversation()
    check("new conversation becomes current", store.currentId() == second)
    store.append(second, "user", "س".repeat(120), "sent")
    val longTitle = store.conversation(second)!!.title
    check("long title trimmed", longTitle.length == ChatStore.TITLE_MAX + 1 && longTitle.endsWith("…"), "got len " + longTitle.length)

    // conversations stay separate
    store.append(second, "assistant", "رد تاني", "done")
    check("first conversation untouched", store.messages(first).size == 1)
    check("second conversation has two", store.messages(second).size == 2)

    // the drawer is newest first
    val order = store.conversations().map { it.id }
    check("newest conversation first", order.first() == second, "got " + order)

    // rename
    store.rename(second, "  محادثة الشغل  ")
    check("rename trims and saves", store.conversation(second)!!.title == "محادثة الشغل", "got " + store.conversation(second)!!.title)

    // pending is tied to its conversation
    store.setPending(Pending(second, "سؤال", "evt", 1700000000000L))
    check("pending knows its conversation", store.pending()!!.convId == second)

    // deleting the current conversation falls back to the other one
    val next = store.delete(second)
    check("delete returns a surviving conversation", next == first, "got " + next)
    check("deleted conversation is gone", store.conversation(second) == null)
    check("its messages are gone", store.messages(second).isEmpty())
    check("its pending request is dropped", store.pending() == null)
    check("deleting the last one creates a fresh chat", store.delete(first) > 0 && store.conversations().size == 1)

    // empty conversations left behind are cleaned up
    val kv2 = MapStore2()
    val s2 = ChatStore(kv2)
    val a = s2.currentId()
    s2.append(a, "user", "رسالة", "sent")
    val b = s2.newConversation()
    s2.newConversation() // a second empty chat left behind
    check("three chats before cleanup", s2.conversations().size == 3, "got " + s2.conversations().size)
    s2.dropEmptyExcept(b)
    check(
        "empty chats dropped, the open one kept",
        s2.conversations().size == 2 && s2.conversation(b) != null,
        "got " + s2.conversations().size
    )

    // a reply that lands after its conversation was deleted must not bring it back
    val kv3 = MapStore2()
    val s3 = ChatStore(kv3)
    val gone = s3.currentId()
    s3.delete(gone)
    s3.append(gone, "assistant", "رد متأخر", "done")
    check("late reply does not resurrect a deleted chat", s3.conversation(gone) == null, "got " + s3.conversation(gone))

    // ---- upgrade from 1.1.1: one conversation under "history", pending without an id
    val legacy = MapStore2()
    val line1 = "1|user|1700000000000|sent|" + Base64Codec.encode("أول رسالة في النسخة القديمة")
    val line2 = "2|assistant|1700000000001|done|" + Base64Codec.encode("وأول رد")
    legacy.put("history", line1 + "\n" + line2 + "\n")
    legacy.put("pending", Base64Codec.encode("سؤال قديم") + "|evt-old|1700000002000")
    val upgraded = ChatStore(legacy)
    val migratedId = upgraded.currentId()
    check("migration keeps the old messages", upgraded.messages(migratedId).size == 2, "got " + upgraded.messages(migratedId).size)
    check("migration names the chat from its first line", upgraded.conversation(migratedId)!!.title == "أول رسالة في النسخة القديمة", "got " + upgraded.conversation(migratedId)!!.title)
    val mp = upgraded.pending()
    check("migration keeps the waiting request", mp != null && mp.convId == migratedId && mp.eventId == "evt-old", "got " + mp)
    check("old key removed after migration", legacy.get("history") == null)
    check("migration runs once", ChatStore(legacy).conversations().size == 1)

    // a store that already has conversations is not migrated again
    upgraded.append(migratedId, "user", "رسالة جديدة", "sent")
    check("append after migration works", upgraded.messages(migratedId).size == 3)

    println(if (failures == 0) "ALL CONVERSATION TESTS PASSED" else (failures.toString() + " FAILURES"))
    if (failures != 0) System.exit(1)
}
