package com.tefaalexandria.qwenchat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import java.util.concurrent.atomic.AtomicBoolean
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that owns the network request so Android does not kill
 * it when Ahmed switches apps. The reply is written to SQLite before the
 * notification is updated, so nothing is lost even if the UI is gone.
 */
class ChatService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: ChatDb
    private val running = AtomicBoolean(false)
    private var job: Job? = null
    @Volatile private var stopRequested = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        db = ChatDb(this)
        QwenApi.currentBase = ServerManager.current(this)
        ChatBus.serviceRunning = true
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // Real stop: abort the HTTP call and cancel the coroutine so
            // no late reply lands after the user pressed stop.
            stopRequested = true
            QwenApi.cancelActive()
            job?.cancel()
            val savePartial = intent.getBooleanExtra(EXTRA_SAVE_PARTIAL, true)
            val convId = db.pendingConversationId()
            val partial = db.pendingPartial()?.trim().orEmpty()
            if (savePartial && convId != null && db.conversationExists(convId)) {
                db.addMessage(
                    convId, "assistant",
                    if (partial.isNotEmpty()) partial + "\n\n— وقفت الرد هنا."
                    else "وقفت الرد قبل ما يوصل."
                )
            }
            running.set(false)
            releaseWakeLock()
            db.clearPending()
            ChatBus.waitingSince.value = 0L
            ChatBus.waitingConversationId.value = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        stopRequested = false
        QwenApi.beginRequest()
        val convId = db.pendingConversationId()
        startForegroundCompat(waitingNotification(convId))
        val prompt = db.pendingPrompt()
        if (prompt.isNullOrBlank()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (ChatBus.waitingSince.value == 0L) {
            ChatBus.waitingSince.value = db.pendingSince().takeIf { it > 0 }
                ?: System.currentTimeMillis()
        }
        ChatBus.waitingConversationId.value = convId
        if (!running.compareAndSet(false, true)) {
            // A request is already in flight; do not start a duplicate.
            return START_STICKY
        }
        acquireWakeLock()
        val existingEvent = db.pendingEvent()
        job = scope.launch {
            try {
                val reply = if (!existingEvent.isNullOrBlank()) {
                    // Resume the already-submitted request (reconnecting the
                    // SSE stream as needed). Resubmit ONLY if the server
                    // explicitly lost the request; never on a plain
                    // connection drop, which used to duplicate the question.
                    try {
                        val r = QwenApi.awaitReply(existingEvent) { db.setPendingPartial(it) }
                        if (r.tokens >= 4000) {
                            // Hit the cap on a resumed reply: continue it.
                            r.text + "\n" + QwenApi.askFull(
                                "كمّل الرد ده من حيث وقف، من غير إعادة أي جزء:\n---\n" +
                                    r.text.takeLast(2000) + "\n---",
                                onEventId = { db.setPendingEvent(it) },
                                onPartial = { db.setPendingPartial(it) }
                            )
                        } else r.text
                    } catch (e: EventLostException) {
                        QwenApi.askFull(
                            prompt,
                            onEventId = { db.setPendingEvent(it) },
                            onPartial = { db.setPendingPartial(it) }
                        )
                    }
                } else {
                    QwenApi.askFull(
                        prompt,
                        onEventId = { db.setPendingEvent(it) },
                        onPartial = { db.setPendingPartial(it) }
                    )
                }
                if (!stopRequested) {
                    db.addMessage(targetConversation(convId), "assistant", reply)
                    finish(success = true, convId = convId)
                }
            } catch (e: CancelledException) {
                // User stopped it; the stop handler already tidied up.
            } catch (e: QwenException) {
                if (!stopRequested) {
                    db.addMessage(targetConversation(convId), "error", e.message ?: "حصلت مشكلة مش واضحة.")
                    finish(success = false, convId = convId)
                }
            } catch (e: Exception) {
                if (!stopRequested) {
                    db.addMessage(targetConversation(convId), "error", "حصلت مشكلة مش متوقعة: ${e.message ?: ""}")
                    finish(success = false, convId = convId)
                }
            } finally {
                running.set(false)
                releaseWakeLock()
            }
        }
        return START_STICKY
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "qwenchat:streaming"
            ).apply { setReferenceCounted(false); acquire(30 * 60_000L) }
        } catch (e: Exception) { /* best effort */ }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (e: Exception) { /* ignore */ }
        wakeLock = null
    }

    /** Conversation the reply belongs to; recreated if it was deleted mid-flight. */
    private fun targetConversation(convId: Long?): Long =
        if (convId != null && db.conversationExists(convId)) convId
        else db.createConversation("محادثة جديدة")

    private fun finish(success: Boolean, convId: Long?) {
        db.clearPending()
        ChatBus.waitingSince.value = 0L
        ChatBus.waitingConversationId.value = null
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(
            NOTIF_READY_ID,
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(if (success) "Q Dark: الرد جاهز" else "Q Dark: حصلت مشكلة")
                .setContentText(
                    if (success) "دوس هنا عشان تشوف الرد" else "دوس هنا عشان تعرف حصل إيه"
                )
                .setContentIntent(openAppIntent(convId))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun waitingNotification(convId: Long?): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Q Dark بيجهّز الرد…")
            .setContentText("تقدر تخرج من التطبيق، وهنبعتلك إشعار أول ما الرد يجهز")
            .setContentIntent(openAppIntent(convId))
            .addAction(0, "وقّف الرد", stopIntent())
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private fun stopIntent(): PendingIntent {
        val intent = Intent(this, ChatService::class.java).setAction(ACTION_STOP)
        return PendingIntent.getService(
            this, 1, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun openAppIntent(convId: Long?): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (convId != null) putExtra(EXTRA_CONVERSATION_ID, convId)
        }
        return PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIF_WAITING_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIF_WAITING_ID, notification)
        }
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, "ردود Q Dark", NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "إشعار يوصلك أول ما رد Q Dark يجهز" }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onDestroy() {
        running.set(false)
        releaseWakeLock()
        ChatBus.serviceRunning = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "qwen_replies"
        private const val NOTIF_WAITING_ID = 1001
        private const val NOTIF_READY_ID = 1002
        const val ACTION_STOP = "com.tefaalexandria.qwenchat.STOP"
        const val EXTRA_CONVERSATION_ID = "conversation_id"
        const val EXTRA_SAVE_PARTIAL = "save_partial"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context, Intent(context, ChatService::class.java)
            )
        }

        /** Stop generation now. savePartial=false when deleting the chat. */
        fun stop(context: Context, savePartial: Boolean = true) {
            context.startService(
                Intent(context, ChatService::class.java).setAction(ACTION_STOP)
                    .putExtra(EXTRA_SAVE_PARTIAL, savePartial)
            )
        }
    }
}
