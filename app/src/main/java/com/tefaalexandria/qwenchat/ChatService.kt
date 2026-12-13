package com.tefaalexandria.qwenchat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder

/**
 * Holds the network call to the model. It runs as a foreground service, so the answer keeps
 * arriving while the screen is off or the user is in another app.
 */
class ChatService : Service() {

    companion object {
        const val ACTION_SEND = "com.tefaalexandria.qwenchat.action.SEND"
        const val ACTION_RESUME = "com.tefaalexandria.qwenchat.action.RESUME"
        const val ACTION_CANCEL = "com.tefaalexandria.qwenchat.action.CANCEL"
        const val EXTRA_TEXT = "extra_text"
        const val EXTRA_CONV = "extra_conv"
        const val ACTION_CHAT_UPDATED = "com.tefaalexandria.qwenchat.CHAT_UPDATED"
        const val EXTRA_LIVE = "extra_live"

        private const val CHANNEL_ID = "qwen_chat"
        private const val NOTIF_PROGRESS = 4242
        private const val NOTIF_DONE = 4243
        private const val STALE_REQUEST_MS = 15 * 60 * 1000L

        fun startSend(ctx: Context, text: String, convId: Long) {
            start(
                ctx,
                Intent(ctx, ChatService::class.java)
                    .setAction(ACTION_SEND)
                    .putExtra(EXTRA_TEXT, text)
                    .putExtra(EXTRA_CONV, convId)
            )
        }

        /** Stops waiting and keeps whatever text already arrived. */
        fun cancel(ctx: Context) {
            ctx.startService(Intent(ctx, ChatService::class.java).setAction(ACTION_CANCEL))
        }

        /** Called when the app comes back and a request is still marked as waiting. */
        fun ensureRunning(ctx: Context) {
            start(ctx, Intent(ctx, ChatService::class.java).setAction(ACTION_RESUME))
        }

        private fun start(ctx: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent) else ctx.startService(intent)
        }
    }

    private lateinit var store: ChatStore
    private var worker: Thread? = null

    @Volatile
    private var running = false

    @Volatile
    private var cancelRequested = false

    override fun onCreate() {
        super.onCreate()
        store = ChatStore(this)
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SEND -> {
                val text = intent.getStringExtra(EXTRA_TEXT)?.trim().orEmpty()
                if (text.isEmpty()) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                val convId = intent.getLongExtra(EXTRA_CONV, store.currentId())
                startForeground(NOTIF_PROGRESS, progressNotification("بنبعت رسالتك…"))
                beginRequest(text, null, convId)
            }
            ACTION_RESUME -> {
                val p = store.pending()
                if (p == null) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                if (System.currentTimeMillis() - p.startedAt > STALE_REQUEST_MS) {
                    store.append(p.convId, "error", "الطلب ده وقف من زمان، ابعت الرسالة تاني.", "failed")
                    store.clearPending()
                    broadcast(null)
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                startForeground(NOTIF_PROGRESS, progressNotification("بنستكمل الرد…"))
                beginRequest(p.text, p.eventId, p.convId)
            }
            ACTION_CANCEL -> {
                cancelRequested = true
                return START_NOT_STICKY
            }
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun beginRequest(text: String, eventId: String?, convId: Long) {
        if (running) return
        running = true
        store.setPending(Pending(convId, text, eventId, System.currentTimeMillis()))
        val t = Thread {
            try {
                val token = SecretStore(applicationContext).token()
                if (!token.isNullOrBlank()) {
                    // With the person's own API key the whole conversation travels as messages.
                    try {
                        notifyProgress("Qwen بيفكر…")
                        val answer = HfClient.chat(
                            token,
                            HfClient.DEFAULT_MODEL,
                            HfClient.buildMessages(
                                store.messages(convId),
                                text,
                                instructions = store.instructions()
                            )
                        ) { partial -> broadcast(partial) }
                        store.append(
                            convId,
                            "assistant",
                            answer.text,
                            if (answer.truncated) "partial" else "done"
                        )
                        return@Thread
                    } catch (e: Throwable) {
                        // say exactly what the router refused, then keep going on the free path
                        val reason = if (e is QwenException) {
                            e.message ?: "خطأ غير معروف"
                        } else {
                            "خطأ غير متوقع: " + (e.message ?: e.javaClass.simpleName)
                        }
                        store.append(
                            convId,
                            "error",
                            "مفتاح الـAPI ما اشتغلش:\n" + reason + "\nجرّبت المسار المجاني بدلًا منه.",
                            "failed"
                        )
                        broadcast(null)
                    }
                }
                var id = eventId
                if (id == null) {
                    notifyProgress("Qwen بيستلم رسالتك…")
                    // The Space's API has no history parameter, so the conversation we keep on
                    // the device is folded into the message: the model sees the last ~5000
                    // characters of the chat before the new line.
                    id = QwenClient.start(
                        buildPrompt(
                            store.messages(convId),
                            text,
                            instructions = store.instructions()
                        )
                    )
                    store.setPending(Pending(convId, text, id, System.currentTimeMillis()))
                }
                notifyProgress("Qwen بيفكر… (ممكن ياخد وقت لو السيرفر مزحوم)")
                cancelRequested = false
                val answer = QwenClient.streamAnswer(
                    id,
                    { partial -> broadcast(partial) },
                    { cancelRequested }
                )
                val cleaned = answer.text.trim()
                if (cleaned.isEmpty()) throw QwenException(QwenClient.MSG_EMPTY)
                // an unfinished answer, or one the server cut at its token cap, is kept and
                // marked so the person can ask the model to continue
                val finished = answer.complete && !answer.truncated
                store.append(convId, "assistant", cleaned, if (finished) "done" else "partial")
            } catch (t: Throwable) {
                // Only plain Arabic reaches the screen; the technical detail stays in the log.
                val friendly = when {
                    cancelRequested -> "اتلغى الطلب، ومفيش رد وصل."
                    t is QwenException -> t.message ?: QwenClient.MSG_SERVER_DOWN
                    else -> "حصلت مشكلة غير متوقعة، جرّب تاني."
                }
                store.append(convId, "error", friendly, "failed")
            } finally {
                store.clearPending()
                running = false
                broadcast(null)
                finishUp(convId)
            }
        }
        worker = t
        t.start()
    }

    /**
     * Puts the recent conversation in front of [newText] so the model keeps the thread.
     * Older turns are dropped first; the newest turns always survive.
     */
    fun buildPrompt(
        history: List<Message>,
        newText: String,
        budget: Int = 5000,
        instructions: String = ""
    ): String {
        val turns = ArrayList<Message>()
        for (m in history) {
            if (m.role == "user" || m.role == "assistant") turns.add(m)
        }
        // the message we are sending is already saved, so drop it from the context
        if (turns.isNotEmpty() && turns[turns.size - 1].role == "user" &&
            turns[turns.size - 1].text.trim() == newText.trim()
        ) {
            turns.removeAt(turns.size - 1)
        }
        if (turns.isEmpty()) return withInstructions(instructions, newText)

        val lines = ArrayList<String>()
        var used = 0
        var i = turns.size - 1
        while (i >= 0) {
            val m = turns[i]
            val line = (if (m.role == "user") "المستخدم: " else "Qwen: ") + m.text.trim() + "\n"
            if (lines.isNotEmpty() && used + line.length > budget) break
            lines.add(0, line)
            used += line.length
            i--
        }
        val sb = StringBuilder()
        if (instructions.isNotBlank()) {
            sb.append("[تعليمات دائمة]\n").append(instructions.trim()).append("\n\n")
        }
        sb.append("[سياق المحادثة السابقة]\n")
        for (line in lines) sb.append(line)
        sb.append("[نهاية السياق]\n\n")
        sb.append("المستخدم: ").append(newText.trim()).append("\nQwen:")
        return sb.toString()
    }

    /** Standing instructions in front of a plain message. */
    private fun withInstructions(instructions: String, text: String): String =
        if (instructions.isBlank()) text
        else "[تعليمات دائمة]\n" + instructions.trim() + "\n\n" + text

    private fun finishUp(convId: Long) {
        if (!MainActivity.visible) postDoneNotification(convId)
        stopForeground(true)
        stopSelf()
    }

    private fun broadcast(live: String?) {
        // the chat screen listens on this bus; it lives in the same process, so updates land
        // immediately instead of waiting for the screen to come back to the foreground
        ChatBus.publish(live)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(CHANNEL_ID, "محادثة Qwen", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            ch.description = "إشعار بيبان طول ما فيه رد جاي"
            nm.createNotificationChannel(ch)
        }
    }

    private fun contentIntent(): PendingIntent {
        val open = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun builder(): Notification.Builder {
        return if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
    }

    private fun progressNotification(text: String): Notification {
        return builder()
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("شات Qwen")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setProgress(0, 0, true)
            .setContentIntent(contentIntent())
            .build()
    }

    private fun notifyProgress(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_PROGRESS, progressNotification(text))
    }

    private fun postDoneNotification(convId: Long) {
        val name = store.conversation(convId)?.title.orEmpty()
        val n = builder()
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("شات Qwen")
            .setContentText(if (name.isBlank()) "وصل الرد" else "وصل الرد في «" + name + "»")
            .setAutoCancel(true)
            .setContentIntent(contentIntent())
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_DONE, n)
    }

    override fun onDestroy() {
        worker?.interrupt()
        super.onDestroy()
    }
}
