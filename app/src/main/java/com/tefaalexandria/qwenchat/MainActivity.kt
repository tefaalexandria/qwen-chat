package com.tefaalexandria.qwenchat

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    private lateinit var titleView: TextView
    private var live: String? = null

    private var convId: Long = 0L

    private lateinit var drawer: LinearLayout
    private lateinit var scrim: View
    private lateinit var convList: ListView
    private lateinit var convAdapter: ConvAdapter
    private var drawerOpen = false
    private var drawerWidth = 0

    /** Called from the service on every chunk while a reply is streaming. */
    private val busListener: (String?) -> Unit = { text ->
        runOnUiThread {
            val p = store.pending()
            live = if (p != null && p.convId == convId) text else null
            refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashHandler()
        store = ChatStore(this)
        dark = resolveDark()
        palette = Palette(dark)
        convId = store.currentId()
        buildUi()
        askNotificationPermission()
        refresh()
        scrollToEnd()
    }

    override fun onStart() {
        super.onStart()
        visible = true
        ChatBus.add(busListener)
        val p = store.pending()
        live = if (p != null && p.convId == convId) ChatBus.liveText else null
        refresh()
        if (p != null) ChatService.ensureRunning(this)
    }

    override fun onStop() {
        super.onStop()
        visible = false
        ChatBus.remove(busListener)
        closeDrawer(false)
    }

    override fun onBackPressed() {
        if (drawerOpen) {
            closeDrawer(true)
            return
        }
        super.onBackPressed()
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

        val root = FrameLayout(this)
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL
        root.setBackgroundColor(palette.bg)

        val content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.layoutDirection = View.LAYOUT_DIRECTION_RTL
        content.setBackgroundColor(palette.bg)
        content.addView(header())
        content.addView(divider())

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
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        hint = TextView(this)
        hint.text = "ابعت أول رسالة، والرد هيوصل هنا حتى لو قفلت الشاشة.\nالرد ممكن ياخد من دقيقة لخمس دقايق."
        hint.setTextColor(palette.textSecondary)
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        hint.gravity = Gravity.CENTER
        hint.setPadding(dp(32f), 0, dp(32f), 0)
        hint.visibility = View.GONE
        listWrap.addView(
            hint,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        content.addView(
            listWrap,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        content.addView(divider())
        content.addView(inputBar())

        root.addView(
            content,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        scrim = View(this)
        scrim.setBackgroundColor(0xFF000000.toInt())
        scrim.alpha = 0f
        scrim.visibility = View.GONE
        scrim.isClickable = true
        scrim.setOnClickListener { closeDrawer(true) }
        root.addView(
            scrim,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        drawerWidth = (resources.displayMetrics.widthPixels * 0.84f).toInt()
        drawer = drawerPanel()
        val dlp = FrameLayout.LayoutParams(drawerWidth, ViewGroup.LayoutParams.MATCH_PARENT)
        dlp.gravity = Gravity.RIGHT
        drawer.translationX = drawerWidth.toFloat()
        root.addView(drawer, dlp)

        setContentView(root)
        drawer.post {
            if (drawerWidth == 0) drawerWidth = drawer.width
        }
    }

    private fun header(): View {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(palette.bg)
        bar.setPadding(dp(8f), dp(10f), dp(12f), dp(10f))

        val burger = TextView(this)
        burger.text = "☰"
        burger.setTextColor(palette.textPrimary)
        burger.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        burger.gravity = Gravity.CENTER
        burger.setPadding(dp(12f), dp(4f), dp(12f), dp(4f))
        burger.isClickable = true
        burger.setOnClickListener { openDrawer() }
        bar.addView(
            burger,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        titleView = TextView(this)
        titleView.text = "شات Qwen"
        titleView.setTextColor(palette.textPrimary)
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        titleView.setTypeface(Typeface.DEFAULT_BOLD)
        titleView.maxLines = 1
        titleView.ellipsize = TextUtils.TruncateAt.END
        titleView.setPadding(dp(6f), 0, dp(6f), 0)
        bar.addView(
            titleView,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        val menu = TextView(this)
        menu.text = "⋮"
        menu.setTextColor(palette.textSecondary)
        menu.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        menu.gravity = Gravity.CENTER
        menu.setPadding(dp(14f), dp(2f), dp(14f), dp(2f))
        menu.isClickable = true
        menu.setOnClickListener { openMenu(it) }
        bar.addView(
            menu,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        return bar
    }

    private fun openMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        val hasKey = SecretStore(this).hasToken()
        popup.menu.add(0, 3, 0, if (hasKey) "مفتاح API ✓" else "مفتاح API")
        popup.menu.add(0, 1, 1, if (dark) "الوضع النهاري" else "الوضع الليلي")
        popup.menu.add(0, 2, 2, "محادثة جديدة")
        popup.menu.add(0, 6, 3, "المحادثات")
        popup.menu.add(0, 5, 4, "تعليمات دائمة")
        popup.menu.add(0, 4, 5, "آخر خطأ")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    store.setTheme(if (dark) "light" else "dark")
                    recreate()
                }
                2 -> newChat()
                3 -> showKeyDialog()
                4 -> showLastError()
                5 -> showInstructionsDialog()
                6 -> openDrawer()
            }
            true
        }
        popup.show()
    }

    // -------------------------------------------------------------- drawer

    private fun drawerPanel(): LinearLayout {
        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.layoutDirection = View.LAYOUT_DIRECTION_RTL
        panel.setBackgroundColor(palette.bar)
        panel.elevation = dp(8f).toFloat()

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(16f), dp(14f), dp(8f), dp(8f))

        val label = TextView(this)
        label.text = "المحادثات"
        label.setTextColor(palette.textPrimary)
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        label.setTypeface(Typeface.DEFAULT_BOLD)
        top.addView(
            label,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        val close = TextView(this)
        close.text = "✕"
        close.setTextColor(palette.textSecondary)
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        close.gravity = Gravity.CENTER
        close.setPadding(dp(14f), dp(6f), dp(14f), dp(6f))
        close.isClickable = true
        close.setOnClickListener { closeDrawer(true) }
        top.addView(
            close,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        panel.addView(top)

        val newChatButton = TextView(this)
        newChatButton.text = "＋  محادثة جديدة"
        newChatButton.setTextColor(palette.textOnMine)
        newChatButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        newChatButton.setTypeface(Typeface.DEFAULT_BOLD)
        newChatButton.gravity = Gravity.CENTER
        newChatButton.setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
        newChatButton.background = rounded(palette.bubbleMine, 14f, 0)
        newChatButton.isClickable = true
        newChatButton.setOnClickListener {
            newChat()
            closeDrawer(true)
        }
        val nlp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        nlp.setMargins(dp(14f), dp(2f), dp(14f), dp(10f))
        panel.addView(newChatButton, nlp)

        convList = ListView(this)
        convList.divider = null
        convList.dividerHeight = 0
        convList.setBackgroundColor(palette.bar)
        convAdapter = ConvAdapter()
        convList.adapter = convAdapter
        panel.addView(
            convList,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        panel.addView(divider())

        val footer = LinearLayout(this)
        footer.orientation = LinearLayout.VERTICAL
        footer.setPadding(dp(6f), dp(4f), dp(6f), dp(8f))
        footer.addView(footerRow("مفتاح API", 0))
        footer.addView(footerRow("تعليمات دائمة", 1))
        footer.addView(footerRow(if (dark) "الوضع النهاري" else "الوضع الليلي", 2))
        footer.addView(footerRow("آخر خطأ", 3))
        panel.addView(footer)
        return panel
    }

    private fun footerRow(text: String, id: Int): View {
        val row = TextView(this)
        row.text = text
        row.setTextColor(palette.textPrimary)
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        row.setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        row.isClickable = true
        row.setOnClickListener {
            closeDrawer(false)
            when (id) {
                0 -> showKeyDialog()
                1 -> showInstructionsDialog()
                2 -> {
                    store.setTheme(if (dark) "light" else "dark")
                    recreate()
                }
                3 -> showLastError()
            }
        }
        return row
    }

    private fun openDrawer() {
        if (drawerOpen) return
        drawerOpen = true
        convAdapter.setData(store.conversations(), convId, store.pending()?.convId ?: -1L)
        scrim.visibility = View.VISIBLE
        drawer.animate().translationX(0f).setDuration(180).start()
        scrim.animate().alpha(0.45f).setDuration(180).start()
    }

    private fun closeDrawer(animate: Boolean) {
        if (!drawerOpen) return
        drawerOpen = false
        if (animate) {
            drawer.animate().translationX(drawerWidth.toFloat()).setDuration(160).start()
            scrim.animate().alpha(0f).setDuration(160).withEndAction {
                if (!drawerOpen) scrim.visibility = View.GONE
            }.start()
        } else {
            drawer.translationX = drawerWidth.toFloat()
            scrim.animate().cancel()
            scrim.alpha = 0f
            scrim.visibility = View.GONE
        }
    }

    // -------------------------------------------------------- conversations

    private fun selectConversation(id: Long) {
        val old = convId
        if (old != id) {
            store.dropEmptyExcept(id)
            convId = id
            store.setCurrent(id)
            live = null
        }
        refresh()
        scrollToEnd()
        closeDrawer(true)
    }

    private fun newChat() {
        if (store.pending() != null) {
            toast("استنى الرد الأول")
            return
        }
        val current = store.conversation(convId)
        if (current != null && current.count == 0) {
            // already on an empty chat, nothing to create
            closeDrawer(true)
            return
        }
        convId = store.newConversation()
        live = null
        refresh()
        closeDrawer(true)
    }

    private fun renameDialog(id: Long) {
        val current = store.conversation(id) ?: return
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(22f), dp(8f), dp(22f), 0)
        val field = EditText(this)
        field.setText(current.title)
        field.hint = "اسم المحادثة"
        field.setTextColor(palette.textPrimary)
        field.setHintTextColor(palette.textSecondary)
        field.textSize = 15f
        field.setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
        field.background = rounded(palette.inputBg, 12f, palette.divider)
        box.addView(
            field,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("إعادة تسمية")
            .setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                store.rename(id, field.text.toString())
                refresh()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun deleteDialog(id: Long) {
        val current = store.conversation(id) ?: return
        val pending = store.pending()
        val busy = pending != null && pending.convId == id
        val name = if (current.title.isBlank()) "المحادثة دي" else "«" + current.title + "»"
        val message = if (busy) "في رد لسه بيجهّز في المحادثة دي. الحذف هيلغي الطلب ويمسح المحادثة كلها."
        else "هيتمسح " + name + " نهائيًا ومش هتقدر ترجعها."
        AlertDialog.Builder(this, dialogTheme())
            .setMessage(message)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("امسح") { _, _ ->
                if (busy) ChatService.cancel(this)
                val next = store.delete(id)
                if (convId == id) {
                    convId = next
                    live = null
                }
                refresh()
            }
            .show()
    }

    // ------------------------------------------------------------- dialogs

    /**
     * Keeps the last crash on the device so a failure can be read from the app itself instead
     * of guessed at. The system handler still runs afterwards, so the app still closes.
     */
    private fun installCrashHandler() {
        try {
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                try {
                    val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                    java.io.File(filesDir, "last_crash.txt")
                        .writeText(stamp + "\n" + android.util.Log.getStackTraceString(error))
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
        AlertDialog.Builder(this, dialogTheme())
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
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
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
                    AlertDialog.Builder(this, dialogTheme())
                        .setTitle("نتيجة الاختبار")
                        .setMessage(result)
                        .setPositiveButton("تمام", null)
                        .show()
                }
            }.start()
        }
        box.addView(testButton)

        AlertDialog.Builder(this, dialogTheme())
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

    /** Standing instructions sent in front of every message. Not a secret, plain prefs. */
    private fun showInstructionsDialog() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(22f), dp(8f), dp(22f), 0)

        val field = EditText(this)
        field.setText(store.instructions())
        field.hint = "مثال: خلّي الردود قصيرة ومباشرة، وبالعامية المصرية."
        field.setTextColor(palette.textPrimary)
        field.setHintTextColor(palette.textSecondary)
        field.textSize = 15f
        field.minLines = 4
        field.maxLines = 8
        field.gravity = Gravity.TOP or Gravity.START
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        field.setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
        field.background = rounded(palette.inputBg, 12f, palette.divider)
        box.addView(
            field,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val note = TextView(this)
        note.text = "الكلام ده بيتبعت مع كل رسالة — استخدمه لتحديد طول الرد أو أسلوبه."
        note.setTextColor(palette.textSecondary)
        note.textSize = 12f
        note.setPadding(dp(4f), dp(8f), dp(4f), 0)
        box.addView(note)

        AlertDialog.Builder(this, dialogTheme())
            .setTitle("تعليمات دائمة")
            .setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                store.setInstructions(field.text.toString())
                toast("التعليمات اتحفظت")
            }
            .setNeutralButton("مسح") { _, _ ->
                store.setInstructions("")
                toast("التعليمات اتمسحت")
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun dialogTheme(): Int =
        if (dark) android.R.style.Theme_Material_Dialog_Alert
        else android.R.style.Theme_Material_Light_Dialog_Alert

    // ---------------------------------------------------------------- input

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
        bar.addView(
            input,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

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
            val p = store.pending()
            if (p != null && p.convId == convId) {
                ChatService.cancel(this)
                toast("بوقف…")
            } else if (p != null) {
                val other = store.conversation(p.convId)
                toast("في رد لسه بيجهّز في «" + (other?.title ?: "محادثة تانية") + "»")
                openDrawer()
            } else {
                send()
            }
        }
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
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
        val id = convId
        store.append(id, "user", text, "sent")
        input.setText("")
        live = null
        // mark the request as waiting here so the thinking dots show immediately
        store.setPending(Pending(id, text, null, System.currentTimeMillis()))
        ChatService.startSend(this, text, id)
        refresh()
        scrollToEnd()
    }

    /** Sends [text] again, used when the person taps an error bubble. */
    private fun resend(text: String) {
        if (store.pending() != null) {
            toast("في رد لسه في الطريق")
            return
        }
        val id = convId
        store.append(id, "user", text, "sent")
        live = null
        store.setPending(Pending(id, text, null, System.currentTimeMillis()))
        ChatService.startSend(this, text, id)
        refresh()
        scrollToEnd()
    }

    private fun refresh() {
        val p = store.pending()
        val busyHere = p != null && p.convId == convId
        if (!busyHere) live = null
        val msgs = store.messages(convId)
        adapter.setData(msgs, busyHere, live)
        hint.visibility = if (msgs.isEmpty() && !busyHere) View.VISIBLE else View.GONE
        sendButton.text = if (busyHere) "إيقاف" else "إرسال"
        val conv = store.conversation(convId)
        titleView.text = if (conv == null || conv.title.isBlank()) "شات Qwen" else conv.title
        if (drawerOpen) convAdapter.setData(store.conversations(), convId, p?.convId ?: -1L)
    }

    /**
     * Jumps to the newest message once, and only when the person just acted (sent, opened a
     * conversation or retried). Nothing scrolls while a reply is streaming, so the view never
     * fights a manual scroll.
     */
    private fun scrollToEnd() {
        list.post {
            try {
                if (adapter.count > 0) list.setSelection(adapter.count - 1)
            } catch (ignored: Throwable) {
            }
        }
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

        override fun getItem(position: Int): Any? =
            if (position < items.size) items[position] else null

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
                val hint = if (partial) "\n\nالرد ممكن يكون ناقص — اضغط عشان يكمّل"
                else "\n\nاضغط على الرسالة عشان تبعتها تاني"
                span.append(hint)
                span.setSpan(
                    android.text.style.RelativeSizeSpan(0.82f),
                    body.length, span.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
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
            row.addView(
                bubble,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            return row
        }
    }

    /** One row per saved conversation in the drawer. */
    private inner class ConvAdapter : BaseAdapter() {

        private val items = ArrayList<Conversation>()
        private var active = -1L
        private var waiting = -1L

        fun setData(data: List<Conversation>, activeId: Long, waitingId: Long) {
            items.clear()
            items.addAll(data)
            active = activeId
            waiting = waitingId
            notifyDataSetChanged()
        }

        override fun getCount(): Int = items.size

        override fun getItem(position: Int): Any? = items[position]

        override fun getItemId(position: Int): Long = items[position].id

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val conv = items[position]
            val row = LinearLayout(this@MainActivity)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(14f), dp(9f), dp(6f), dp(9f))
            row.isClickable = true
            row.background = rounded(
                if (conv.id == active) palette.inputBg else palette.bar,
                12f,
                if (conv.id == active) palette.divider else 0
            )

            val texts = LinearLayout(this@MainActivity)
            texts.orientation = LinearLayout.VERTICAL

            val name = TextView(this@MainActivity)
            name.text = if (conv.title.isBlank()) "محادثة جديدة" else conv.title
            name.setTextColor(if (conv.id == active) palette.textPrimary else palette.textSecondary)
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            name.maxLines = 1
            name.ellipsize = TextUtils.TruncateAt.END
            if (conv.id == active) name.setTypeface(Typeface.DEFAULT_BOLD)
            texts.addView(name)

            val sub = TextView(this@MainActivity)
            val bits = ArrayList<String>()
            if (conv.id == waiting) bits.add("بيجهّز رد…")
            bits.add(if (conv.count == 0) "فاضية" else conv.count.toString() + " رسالة")
            bits.add(when (conv.id) {
                active -> "المفتوحة"
                else -> relativeTime(conv.updated)
            })
            sub.text = bits.joinToString(" · ")
            sub.setTextColor(palette.textSecondary)
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            texts.addView(sub)

            row.addView(
                texts,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )

            val more = TextView(this@MainActivity)
            more.text = "⋮"
            more.setTextColor(palette.textSecondary)
            more.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            more.gravity = Gravity.CENTER
            more.setPadding(dp(12f), dp(2f), dp(12f), dp(2f))
            more.isClickable = true
            more.setOnClickListener { anchor ->
                val popup = PopupMenu(this@MainActivity, anchor)
                popup.menu.add(0, 1, 0, "إعادة تسمية")
                popup.menu.add(0, 2, 1, "حذف")
                popup.setOnMenuItemClickListener { item ->
                    when (item.itemId) {
                        1 -> renameDialog(conv.id)
                        2 -> deleteDialog(conv.id)
                    }
                    true
                }
                popup.show()
            }
            row.addView(
                more,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )

            row.setOnClickListener { selectConversation(conv.id) }
            return row
        }
    }

    private fun relativeTime(ts: Long): String {
        val diff = System.currentTimeMillis() - ts
        val minutes = diff / 60000L
        return when {
            minutes < 1 -> "دلوقتي"
            minutes < 60 -> "من " + minutes + " دقيقة"
            minutes < 60 * 24 -> "من " + (minutes / 60) + " ساعة"
            minutes < 60 * 24 * 7 -> "من " + (minutes / (60 * 24)) + " يوم"
            else -> SimpleDateFormat("d MMM", Locale("ar")).format(Date(ts))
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
