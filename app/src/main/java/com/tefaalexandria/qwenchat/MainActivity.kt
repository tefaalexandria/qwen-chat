package com.tefaalexandria.qwenchat

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    companion object {
        @Volatile
        var visible = false
    }

    private lateinit var store: ChatStore
    private lateinit var palette: Palette
    private var dark = true

    private lateinit var list: ListView
    private lateinit var adapter: ChatAdapter
    private lateinit var hint: TextView
    private lateinit var input: EditText
    private lateinit var sendButton: TextView
    private var jumpButton: TextView? = null
    private var live: String? = null
    /** true while the app may follow new messages; a manual drag turns it off. */
    private var autoFollow = true

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            live = intent?.getStringExtra(ChatService.EXTRA_LIVE)
            refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashHandler()
        store = ChatStore(this)
        dark = resolveDark()
        palette = Palette(dark)
        buildUi()
        askNotificationPermission()
        refresh()
    }

    override fun onStart() {
        super.onStart()
        visible = true
        val filter = IntentFilter(ChatService.ACTION_CHAT_UPDATED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(receiver, filter)
        }
        refresh()
        if (store.pending() != null) ChatService.ensureRunning(this)
    }

    override fun onStop() {
        super.onStop()
        visible = false
        try {
            unregisterReceiver(receiver)
        } catch (ignored: Exception) {
        }
    }

    private fun resolveDark(): Boolean {
        return when (store.theme()) {
            "dark" -> true
            "light" -> false
            else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 10)
        }
    }

    // ---------------------------------------------------------------- ui

    private fun buildUi() {
        window.statusBarColor = palette.bg
        window.navigationBarColor = palette.bg
        if (Build.VERSION.SDK_INT >= 23) {
            var flags = window.decorView.systemUiVisibility
            flags = if (dark) flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            else flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            window.decorView.systemUiVisibility = flags
        }

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL
        root.setBackgroundColor(palette.bg)

        root.addView(header())
        root.addView(divider())

        val listWrap = FrameLayout(this)
        list = ListView(this)
        list.divider = null
        list.dividerHeight = 0
        list.setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
        list.clipToPadding = false
        list.setBackgroundColor(palette.bg)
        adapter = ChatAdapter()
        list.adapter = adapter
        listWrap.addView(
            list,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        // Everything about the jump button lives in one guarded block: a failure here must
        // never stop the chat from opening.
        try {
            // A real drag from the person means "let me read": stop following new messages.
            // Nothing here measures pixels, so there is nothing to divide by or index into.
            try {
                list.setOnScrollListener(object : android.widget.AbsListView.OnScrollListener {
                    override fun onScrollStateChanged(view: android.widget.AbsListView?, scrollState: Int) {
                        try {
                            if (scrollState == android.widget.AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) {
                                autoFollow = false
                                jumpButton?.visibility = View.VISIBLE
                            }
                        } catch (ignored: Throwable) {
                        }
                    }

                    override fun onScroll(
                        view: android.widget.AbsListView?,
                        firstVisibleItem: Int,
                        visibleItemCount: Int,
                        totalItemCount: Int
                    ) {
                    }
                })
            } catch (ignored: Throwable) {
            }

            val jump = TextView(this)
            jump.text = "نزل لآخر الشات"
            jump.setTextColor(palette.textPrimary)
            jump.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            jump.setTypeface(Typeface.DEFAULT_BOLD)
            jump.setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            jump.background = rounded(palette.bar, 18f, palette.divider)
            jump.isClickable = true
            jump.visibility = View.GONE
            jump.setOnClickListener { jumpToBottom() }
            jumpButton = jump
            val jumpParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
            jumpParams.bottomMargin = dp(12f)
            listWrap.addView(jump, jumpParams)
        } catch (t: Throwable) {
            jumpButton = null
        }

        hint = TextView(this)
        hint.text = "ابعت أول رسالة، والرد هيوصل هنا حتى لو قفلت الشاشة.\nالرد ممكن ياخد من دقيقة لخمس دقايق."
        hint.setTextColor(palette.textSecondary)
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        hint.gravity = Gravity.CENTER
        hint.setPadding(dp(32f), 0, dp(32f), 0)
        hint.visibility = View.GONE
        listWrap.addView(
            hint,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        )
        root.addView(
            listWrap,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        root.addView(divider())
        root.addView(inputBar())

        setContentView(root)
    }

    private fun header(): View {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(palette.bg)
        bar.setPadding(dp(18f), dp(14f), dp(10f), dp(12f))

        val title = TextView(this)
        title.text = "شات Qwen"
        title.setTextColor(palette.textPrimary)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        title.setTypeface(Typeface.DEFAULT_BOLD)
        bar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val menu = TextView(this)
        menu.text = "⋮"
        menu.setTextColor(palette.textSecondary)
        menu.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        menu.gravity = Gravity.CENTER
        menu.setPadding(dp(14f), dp(2f), dp(14f), dp(2f))
        menu.isClickable = true
        menu.setOnClickListener { openMenu(it) }
        bar.addView(menu, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return bar
    }

    private fun openMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        val hasKey = SecretStore(this).hasToken()
        popup.menu.add(0, 3, 0, if (hasKey) "مفتاح API ✓" else "مفتاح API")
        popup.menu.add(0, 1, 1, if (dark) "الوضع النهاري" else "الوضع الليلي")
        popup.menu.add(0, 2, 2, "محادثة جديدة")
        popup.menu.add(0, 4, 3, "آخر خطأ")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    store.setTheme(if (dark) "light" else "dark")
                    recreate()
                }
                2 -> confirmNewChat()
                3 -> showKeyDialog()
                4 -> showLastError()
            }
            true
        }
        popup.show()
    }

    /**
     * Keeps the last crash on the device so a startup failure can be read from the app itself
     * instead of guessed at. The system handler still runs afterwards.
     */
    private fun installCrashHandler() {
        try {
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                try {
                    val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                        .format(java.util.Date())
                    val text = stamp + "\n" + android.util.Log.getStackTraceString(error)
                    java.io.File(filesDir, "last_crash.txt").writeText(text)
                } catch (ignored: Throwable) {
                }
                previous?.uncaughtException(thread, error)
            }
        } catch (ignored: Throwable) {
        }
    }

    private fun showLastError() {
        val text = try {
            val file = java.io.File(filesDir, "last_crash.txt")
            if (file.exists()) file.readText() else "مفيش أخطاء مسجّلة."
        } catch (e: Exception) {
            "مش قادر أقرا الملف: " + (e.message ?: "")
        }
        AlertDialog.Builder(
            this,
            if (dark) android.R.style.Theme_Material_Dialog_Alert
            else android.R.style.Theme_Material_Light_Dialog_Alert
        )
            .setTitle("آخر خطأ")
            .setMessage(text)
            .setPositiveButton("تمام", null)
            .show()
    }

    /** Lets the person paste their Hugging Face API key. It is encrypted on the device. */
    private fun showKeyDialog() {
        val secrets = SecretStore(this)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(22f), dp(8f), dp(22f), 0)

        val field = EditText(this)
        field.hint = "hf_..."
        field.setText(secrets.token() ?: "")
        field.setTextColor(palette.textPrimary)
        field.setHintTextColor(palette.textSecondary)
        field.textSize = 15f
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        field.setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
        field.background = rounded(palette.inputBg, 12f, palette.divider)
        box.addView(
            field,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val note = TextView(this)
        note.text = "المفتاح بيتحفظ على تليفونك بس، ومش بيتبعت لحد غير هاجينج فيس."
        note.setTextColor(palette.textSecondary)
        note.textSize = 12f
        note.setPadding(dp(4f), dp(8f), dp(4f), 0)
        box.addView(note)

        val testButton = TextView(this)
        testButton.text = "اختبر المفتاح"
        testButton.setTextColor(palette.bubbleMine)
        testButton.textSize = 14f
        testButton.setPadding(dp(4f), dp(14f), dp(4f), dp(2f))
        testButton.isClickable = true
        testButton.setOnClickListener {
            val value = field.text.toString().trim()
            if (value.isEmpty()) {
                toast("اكتب المفتاح الأول")
                return@setOnClickListener
            }
            testButton.text = "بجرّب…"
            Thread {
                val result = try {
                    "المفتاح شغال ✓\nرد الموديل: " + HfClient.probe(value).take(80)
                } catch (e: Exception) {
                    "المفتاح ما اشتغلش ✗\n" + (e.message ?: "خطأ غير معروف")
                }
                runOnUiThread {
                    testButton.text = "اختبر المفتاح"
                    AlertDialog.Builder(
                        this,
                        if (dark) android.R.style.Theme_Material_Dialog_Alert
                        else android.R.style.Theme_Material_Light_Dialog_Alert
                    )
                        .setTitle("نتيجة الاختبار")
                        .setMessage(result)
                        .setPositiveButton("تمام", null)
                        .show()
                }
            }.start()
        }
        box.addView(testButton)

        AlertDialog.Builder(
            this,
            if (dark) android.R.style.Theme_Material_Dialog_Alert
            else android.R.style.Theme_Material_Light_Dialog_Alert
        )
            .setTitle("مفتاح API")
            .setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                val value = field.text.toString().trim()
                if (value.isEmpty()) {
                    secrets.clear()
                    toast("المفتاح اتمسح، التطبيق هيرجع للـSpace العام")
                } else {
                    secrets.save(value)
                    toast("المفتاح اتحفظ على الجهاز")
                }
            }
            .setNeutralButton("مسح") { _, _ ->
                secrets.clear()
                toast("المفتاح اتمسح، التطبيق هيرجع للـSpace العام")
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun confirmNewChat() {
        if (store.pending() != null) {
            toast("استنى الرد الأول")
            return
        }
        if (store.messages().isEmpty()) return
        AlertDialog.Builder(this, if (dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert)
            .setMessage("تمسح المحادثة كلها؟")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("امسح") { _, _ ->
                store.clear()
                live = null
                refresh()
            }
            .show()
    }

    private fun divider(): View {
        val v = View(this)
        v.setBackgroundColor(palette.divider)
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f))
        return v
    }

    private fun inputBar(): View {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.BOTTOM
        bar.setBackgroundColor(palette.bar)
        bar.setPadding(dp(10f), dp(10f), dp(10f), dp(10f))

        input = EditText(this)
        input.hint = "اكتب رسالتك…"
        input.setTextColor(palette.textPrimary)
        input.setHintTextColor(palette.textSecondary)
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        input.maxLines = 5
        input.minLines = 1
        input.gravity = Gravity.CENTER_VERTICAL
        input.setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
        input.background = rounded(palette.inputBg, 20f, palette.divider)
        input.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE
        input.imeOptions = EditorInfo.IME_ACTION_NONE
        bar.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        sendButton = TextView(this)
        sendButton.text = "إرسال"
        sendButton.setTextColor(0xFFFFFFFF.toInt())
        sendButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        sendButton.setTypeface(Typeface.DEFAULT_BOLD)
        sendButton.gravity = Gravity.CENTER
        sendButton.setPadding(dp(18f), dp(12f), dp(18f), dp(12f))
        sendButton.background = rounded(palette.bubbleMine, 20f, 0)
        sendButton.isClickable = true
        sendButton.setOnClickListener {
            if (store.pending() != null) {
                ChatService.cancel(this)
                toast("بوقف…")
            } else {
                send()
            }
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.marginStart = dp(8f)
        bar.addView(sendButton, lp)
        return bar
    }

    private fun send() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        if (store.pending() != null) {
            toast("في رد لسه في الطريق")
            return
        }
        store.append("user", text, "sent")
        input.setText("")
        live = null
        autoFollow = true
        ChatService.startSend(this, text)
        refresh()
    }

    /** Sends [text] again, used when the person taps an error bubble. */
    private fun resend(text: String) {
        if (store.pending() != null) {
            toast("في رد لسه في الطريق")
            return
        }
        store.append("user", text, "sent")
        live = null
        ChatService.startSend(this, text)
        refresh()
    }

    private fun refresh() {
        val msgs = store.messages()
        val pending = store.pending() != null
        if (!pending) live = null
        adapter.setData(msgs, pending, live)
        hint.visibility = if (msgs.isEmpty() && !pending) View.VISIBLE else View.GONE
        sendButton.text = if (pending) "إيقاف" else "إرسال"
        sendButton.isEnabled = true
        sendButton.alpha = 1f
        if (adapter.count > 0 && autoFollow) {
            list.post {
                try {
                    if (autoFollow) list.setSelection(adapter.count - 1)
                } catch (ignored: Throwable) {
                }
            }
        }
        jumpButton?.visibility = if (autoFollow || adapter.count == 0) View.GONE else View.VISIBLE
    }

    private fun jumpToBottom() {
        autoFollow = true
        try {
            if (adapter.count > 0) list.setSelection(adapter.count - 1)
        } catch (ignored: Throwable) {
        }
        jumpButton?.visibility = View.GONE
    }

    private fun previousUserText(position: Int): String? {
        var i = position - 1
        while (i >= 0) {
            val m = adapter.itemAt(i)
            if (m != null && m.role == "user") return m.text
            i--
        }
        return null
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radiusDp: Float, strokeColor: Int): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.cornerRadius = dp(radiusDp).toFloat()
        d.setColor(color)
        if (strokeColor != 0) d.setStroke(dp(1f).coerceAtLeast(1), strokeColor)
        return d
    }

    // ------------------------------------------------------------- adapter

    private inner class ChatAdapter : BaseAdapter() {

        private val items = ArrayList<Message>()
        private var pending = false
        private var liveText: String? = null

        fun setData(data: List<Message>, isPending: Boolean, live: String?) {
            items.clear()
            items.addAll(data)
            pending = isPending
            liveText = live
            notifyDataSetChanged()
        }

        override fun getCount(): Int = items.size + if (pending) 1 else 0

        override fun getItem(position: Int): Any? = if (position < items.size) items[position] else null

        override fun getItemId(position: Int): Long = position.toLong()

        fun itemAt(position: Int): Message? =
            if (position >= 0 && position < items.size) items[position] else null

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = LinearLayout(this@MainActivity)
            row.orientation = LinearLayout.HORIZONTAL
            row.setPadding(dp(2f), dp(3f), dp(2f), dp(3f))

            val typing = pending && position >= items.size
            val msg = if (typing) null else items[position]
            val mine = msg != null && msg.role == "user"
            val failed = msg != null && msg.role == "error"
            val partial = msg != null && msg.status == "partial"

            val body = when {
                typing -> if (!liveText.isNullOrBlank()) liveText!! else "…"
                else -> msg!!.text
            }

            val bubble = TextView(this@MainActivity)
            bubble.text = if (failed || partial) {
                val span = android.text.SpannableStringBuilder(body)
                val hint = if (partial) "\n\nالرد وقف هنا — اضغط عشان يكمّل" else "\n\nاضغط على الرسالة عشان تبعتها تاني"
                span.append(hint)
                span.setSpan(
                    android.text.style.RelativeSizeSpan(0.82f),
                    body.length, span.length,
                    android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                span
            } else {
                body
            }
            bubble.setTextColor(
                when {
                    mine -> palette.textOnMine
                    failed -> palette.error
                    else -> palette.textPrimary
                }
            )
            bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            bubble.setLineSpacing(dp(3f).toFloat(), 1f)
            bubble.setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            bubble.maxWidth = (resources.displayMetrics.widthPixels * 0.82f).toInt()
            bubble.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            bubble.background = if (failed) {
                rounded(palette.bubbleOther, 14f, palette.error)
            } else if (mine) {
                rounded(palette.bubbleMine, 18f, 0)
            } else {
                rounded(palette.bubbleOther, 18f, 0)
            }
            if (typing) bubble.setTextColor(palette.textSecondary)

            if (failed) {
                bubble.setOnClickListener {
                    val previous = previousUserText(position)
                    if (previous != null) resend(previous) else toast("ابعت الرسالة تاني من تحت")
                }
            } else if (partial) {
                bubble.setOnClickListener { resend("كمّل") }
            }

            if (!typing && msg != null) {
                bubble.setOnLongClickListener {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Qwen", msg.text))
                    toast("اتنسخ")
                    true
                }
            }

            row.gravity = if (mine) Gravity.END else Gravity.START
            row.addView(bubble, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return row
        }
    }
}

/** Colours for the two themes. */
class Palette(val dark: Boolean) {
    val bg: Int = if (dark) 0xFF0E1116.toInt() else 0xFFF6F7F9.toInt()
    val bar: Int = if (dark) 0xFF12171D.toInt() else 0xFFFFFFFF.toInt()
    val bubbleMine: Int = 0xFF2563EB.toInt()
    val bubbleOther: Int = if (dark) 0xFF1D242C.toInt() else 0xFFFFFFFF.toInt()
    val textPrimary: Int = if (dark) 0xFFECEDEE.toInt() else 0xFF11181C.toInt()
    val textOnMine: Int = 0xFFFFFFFF.toInt()
    val textSecondary: Int = if (dark) 0xFF9BA1A6.toInt() else 0xFF6B7280.toInt()
    val divider: Int = if (dark) 0xFF232A32.toInt() else 0xFFE3E6EA.toInt()
    val inputBg: Int = if (dark) 0xFF1D242C.toInt() else 0xFFFFFFFF.toInt()
    val error: Int = if (dark) 0xFFFF8A80.toInt() else 0xFFB3261E.toInt()
}
