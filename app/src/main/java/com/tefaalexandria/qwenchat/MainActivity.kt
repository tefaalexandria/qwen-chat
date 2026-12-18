package com.tefaalexandria.qwenchat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** ChatGPT-like palette, light + dark following the system theme. */
private data class Palette(
    val bg: Color,
    val text: Color,
    val muted: Color,
    val userBubble: Color,
    val inputBg: Color,
    val inputBorder: Color,
    val sendBg: Color,
    val sendIcon: Color,
    val sendDisabledBg: Color,
    val drawerBg: Color,
    val selectedRow: Color,
    val error: Color,
    val accent: Color = Color(0xFF10A37F)
)

private val LightPalette = Palette(
    bg = Color(0xFFFFFFFF),
    text = Color(0xFF0D0D0D),
    muted = Color(0xFF5D5D5D),
    userBubble = Color(0xFFF4F4F4),
    inputBg = Color(0xFFF4F4F4),
    inputBorder = Color(0xFFE5E5E5),
    sendBg = Color(0xFF0D0D0D),
    sendIcon = Color(0xFFFFFFFF),
    sendDisabledBg = Color(0xFFD7D7D7),
    drawerBg = Color(0xFFF9F9F9),
    selectedRow = Color(0xFFECECEC),
    error = Color(0xFFB3261E)
)

private val DarkPalette = Palette(
    bg = Color(0xFF212121),
    text = Color(0xFFECECEC),
    muted = Color(0xFFB4B4B4),
    userBubble = Color(0xFF2F2F2F),
    inputBg = Color(0xFF2F2F2F),
    inputBorder = Color(0xFF424242),
    sendBg = Color(0xFFFFFFFF),
    sendIcon = Color(0xFF0D0D0D),
    sendDisabledBg = Color(0xFF424242),
    drawerBg = Color(0xFF171717),
    selectedRow = Color(0xFF2F2F2F),
    error = Color(0xFFF2B8B5)
)


// ---- v1.5 themes: Claude / Gemini / Instinct ----
private val ClaudePalette = Palette(
    bg = Color(0xFFFAF9F5), text = Color(0xFF3D3929), muted = Color(0xFF73706A),
    userBubble = Color(0xFFF0EEE6), inputBg = Color(0xFFFFFFFF),
    inputBorder = Color(0xFFE3E0D5), sendBg = Color(0xFFD97757),
    sendIcon = Color(0xFFFFFFFF), sendDisabledBg = Color(0xFFE8D9D2),
    drawerBg = Color(0xFFF5F4EE), selectedRow = Color(0xFFEBE8DC),
    error = Color(0xFFB3261E), accent = Color(0xFFD97757)
)
private val GeminiPalette = Palette(
    bg = Color(0xFFF0F4F9), text = Color(0xFF1F1F1F), muted = Color(0xFF5F6368),
    userBubble = Color(0xFFD3E3FD), inputBg = Color(0xFFFFFFFF),
    inputBorder = Color(0xFFDADCE0), sendBg = Color(0xFF0B57D0),
    sendIcon = Color(0xFFFFFFFF), sendDisabledBg = Color(0xFFC2E7FF),
    drawerBg = Color(0xFFE9EEF6), selectedRow = Color(0xFFD3E3FD),
    error = Color(0xFFB3261E), accent = Color(0xFF4285F4)
)
private val InstinctPalette = Palette(
    bg = Color(0xFF0F0D17), text = Color(0xFFF2EFFA), muted = Color(0xFFA79FC0),
    userBubble = Color(0xFF2A2440), inputBg = Color(0xFF1C1830),
    inputBorder = Color(0xFF3A3358), sendBg = Color(0xFF8B5CF6),
    sendIcon = Color(0xFFFFFFFF), sendDisabledBg = Color(0xFF3A3358),
    drawerBg = Color(0xFF151122), selectedRow = Color(0xFF2A2440),
    error = Color(0xFFF2B8B5), accent = Color(0xFFA78BFA)
)
private val ThemeNames = listOf(
    "chatgpt" to "شكل ChatGPT", "claude" to "شكل Claude",
    "gemini" to "شكل Gemini", "instinct" to "شكل Instinct"
)

data class ThemeStyle(val font: FontFamily, val bubbleR: Int, val asstBg: Color?, val asstR: Int,
 val inputR: Int, val badge: String, val greeting: String, val borderW: Int)
fun styleFor(theme: String) = when(theme){
 "claude" -> ThemeStyle(FontFamily.Serif, 10, Color(0xFFFFFFFF), 8, 12, "✳ Claude", "أهلًا بيك، تحب نتكلم في إيه؟", 1)
 "gemini" -> ThemeStyle(FontFamily.SansSerif, 28, Color(0xFFFFFFFF), 28, 32, "✦ Gemini", "✦ أهلًا بيك، اسألني عن أي حاجة", 2)
 "instinct" -> ThemeStyle(FontFamily.Monospace, 4, Color(0xFF1C1830), 4, 4, ">_ Instinct", ">_ جاهز، اكتب سؤالك", 2)
 else -> ThemeStyle(FontFamily.SansSerif, 24, null, 0, 28, "● ChatGPT", "أقدر أساعدك في إيه؟", 1)
}
// ---- small stroke icons (ChatGPT-style outline), drawn locally ----
private fun strokeIcon(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathFillType = androidx.compose.ui.graphics.PathFillType.NonZero
        ) { block() }
    }.build()

private val IconMenu = strokeIcon("menu") {
    moveTo(4f, 7f); lineTo(20f, 7f)
    moveTo(4f, 12f); lineTo(20f, 12f)
    moveTo(4f, 17f); lineTo(20f, 17f)
}
private val IconCompose = strokeIcon("compose") {
    // square + pencil, like ChatGPT's new-chat icon
    moveTo(12f, 20f); lineTo(6f, 20f)
    arcTo(2f, 2f, 0f, false, true, 4f, 18f)
    lineTo(4f, 6f)
    arcTo(2f, 2f, 0f, false, true, 6f, 4f)
    lineTo(12f, 4f)
    moveTo(18.5f, 3.5f)
    lineTo(20.5f, 5.5f)
    lineTo(12f, 14f)
    lineTo(9f, 15f)
    lineTo(10f, 12f)
    close()
}
private val IconCopy = strokeIcon("copy") {
    moveTo(10f, 8f); lineTo(19f, 8f)
    arcTo(2f, 2f, 0f, false, true, 21f, 10f)
    lineTo(21f, 19f)
    arcTo(2f, 2f, 0f, false, true, 19f, 21f)
    lineTo(10f, 21f)
    arcTo(2f, 2f, 0f, false, true, 8f, 19f)
    lineTo(8f, 10f)
    arcTo(2f, 2f, 0f, false, true, 10f, 8f)
    close()
    moveTo(5f, 15f); lineTo(4f, 15f)
    arcTo(2f, 2f, 0f, false, true, 2f, 13f)
    lineTo(2f, 4f)
    arcTo(2f, 2f, 0f, false, true, 4f, 2f)
    lineTo(13f, 2f)
    arcTo(2f, 2f, 0f, false, true, 15f, 4f)
    lineTo(15f, 5f)
}
private val IconCheck = strokeIcon("check") {
    moveTo(4.5f, 12.5f); lineTo(10f, 18f); lineTo(19.5f, 6.5f)
}
private val IconDots = strokeIcon("dots") {
    moveTo(5f, 12f); lineTo(5.01f, 12f)
    moveTo(12f, 12f); lineTo(12.01f, 12f)
    moveTo(19f, 12f); lineTo(19.01f, 12f)
}
private val IconArchive = strokeIcon("archive") {
    moveTo(3f, 5f); lineTo(21f, 5f)
    moveTo(5f, 5f); lineTo(5f, 19f)
    arcTo(1f, 1f, 0f, false, false, 6f, 20f)
    lineTo(18f, 20f)
    arcTo(1f, 1f, 0f, false, false, 19f, 19f)
    lineTo(19f, 5f)
    moveTo(10f, 12f); lineTo(14f, 12f)
}
private val IconStop: ImageVector =
    ImageVector.Builder("stop", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(7f, 7f); lineTo(17f, 7f); lineTo(17f, 17f); lineTo(7f, 17f); close()
        }
    }.build()
private val IconArrowUp: ImageVector =
    ImageVector.Builder("arrowUp", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 4.5f)
            lineTo(19f, 11.5f); lineTo(17.6f, 12.9f); lineTo(13f, 8.3f)
            lineTo(13f, 19.5f); lineTo(11f, 19.5f); lineTo(11f, 8.3f)
            lineTo(6.4f, 12.9f); lineTo(5f, 11.5f)
            close()
        }
    }.build()

class MainActivity : ComponentActivity() {

    private lateinit var db: ChatDb

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = ChatDb(this)
        db.refreshConversations()

        // Restore: notification tap target, else last open conversation,
        // else most recent, else a fresh empty chat.
        val fromNotif = intent?.getLongExtra(ChatService.EXTRA_CONVERSATION_ID, -1L) ?: -1L
        val restoreId = when {
            fromNotif > 0 && db.conversationExists(fromNotif) -> fromNotif
            db.savedCurrentConversationId()?.let { db.conversationExists(it) } == true ->
                db.savedCurrentConversationId()
            else -> ChatBus.conversations.value.firstOrNull { !it.archived }?.id
        }
        db.openConversation(restoreId)

        // Resume any pending request exactly as it was left.
        val pendingSince = db.pendingSince()
        if (db.pendingPrompt() != null && pendingSince > 0) {
            ChatBus.waitingSince.value = pendingSince
            ChatBus.waitingConversationId.value = db.pendingConversationId()
            if (!ChatBus.serviceRunning) ChatService.start(this)
        }

        // One-time MIUI guidance if battery optimization still applies.
        val prefs = getSharedPreferences("qwenchat", MODE_PRIVATE)
        val pm = getSystemService(PowerManager::class.java)
        if (!prefs.getBoolean("battery_help_shown", false) &&
            pm != null && !pm.isIgnoringBatteryOptimizations(packageName)
        ) {
            prefs.edit().putBoolean("battery_help_shown", true).apply()
            Toast.makeText(
                this,
                "عشان الرد ميقفش وانت بره التطبيق: افتح القائمة واختار «خلي الرد يكمّل في الخلفية»",
                Toast.LENGTH_LONG
            ).show()
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        QwenApi.currentBase = ServerManager.current(this)
        setContent {
            val dark = isSystemInDarkTheme()
            var theme by remember {
                mutableStateOf(prefs.getString("theme", "chatgpt") ?: "chatgpt")
            }
            val palette = when (theme) {
                "claude" -> ClaudePalette
                "gemini" -> GeminiPalette
                "instinct" -> InstinctPalette
                else -> DarkPalette
            }
            val darkScheme = theme == "instinct" || theme == "chatgpt"
            MaterialTheme(colorScheme = if (darkScheme) darkColorScheme() else lightColorScheme()) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(modifier = Modifier.fillMaxSize(), color = palette.bg) {
                        ChatRoot(palette, db, theme, { t -> theme = t; prefs.edit().putString("theme", t).apply() }, onSend = { sendMessage(it) })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val id = intent.getLongExtra(ChatService.EXTRA_CONVERSATION_ID, -1L)
        if (id > 0 && db.conversationExists(id)) db.openConversation(id)
    }

    private fun sendMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || ChatBus.waitingSince.value != 0L) return
        var convId = ChatBus.currentConversationId.value
        if (convId == null) {
            convId = db.createConversation()
            db.openConversation(convId)
        }
        // Sending in an archived conversation un-archives it.
        val conv = ChatBus.conversations.value.firstOrNull { it.id == convId }
        if (conv?.archived == true) db.setArchived(convId, false)

        // Context = last 2 exchanges of THIS conversation only, each
        // truncated. Stuffing 12 full messages slowed replies and ate
        // the model's context vs. the website (single question).
        val history = ChatBus.messages.value
            .filter { it.role == "user" || it.role == "assistant" }
            .takeLast(4)
        val prompt = buildString {
            if (history.isNotEmpty()) {
                append("دي محادثتنا اللي فاتت:\n")
                for (m in history) {
                    append(if (m.role == "user") "المستخدم: " else "المساعد: ")
                    append(m.text.take(1500)).append("\n")
                }
                append("\nالمستخدم: ").append(trimmed)
            } else {
                append(trimmed)
            }
        }
        db.addMessage(convId, "user", trimmed)
        val now = System.currentTimeMillis()
        db.setPending(prompt, now, convId)
        ChatBus.waitingSince.value = now
        ChatBus.waitingConversationId.value = convId
        ChatService.start(this)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRoot(palette: Palette, db: ChatDb, theme: String, onTheme: (String) -> Unit, onSend: (String) -> Unit) {
    val context = LocalContext.current
    val conversations by ChatBus.conversations.collectAsState()
    val currentId by ChatBus.currentConversationId.collectAsState()
    val waitingSince by ChatBus.waitingSince.collectAsState()
    val waitingConvId by ChatBus.waitingConversationId.collectAsState()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var showArchived by remember { mutableStateOf(false) }
    var showBatteryHelp by remember { mutableStateOf(false) }
    var showTheme by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Conversation?>(null) }
    var deleteTarget by remember { mutableStateOf<Conversation?>(null) }

    fun openAndClose(id: Long?) {
        db.openConversation(id)
        scope.launch { drawerState.close() }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.fillMaxWidth(0.85f).widthIn(max = 320.dp),
                drawerContainerColor = palette.drawerBg
            ) {
                Column(modifier = Modifier.fillMaxHeight().statusBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Q Dark", fontSize = 18.sp, fontWeight = FontWeight.Bold,
                            color = palette.text
                        )
                        IconButton(onClick = { openAndClose(null) }) {
                            Icon(IconCompose, "محادثة جديدة", tint = palette.text)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { openAndClose(null) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            IconCompose, null, tint = palette.text,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text("محادثة جديدة", fontSize = 16.sp, color = palette.text)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showBatteryHelp = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "خلي الرد يكمّل في الخلفية",
                            fontSize = 15.sp, color = palette.text
                        )
                    }
                    DrawerRow(palette, "شكل التطبيق: " + (ThemeNames.firstOrNull { it.first == theme }?.second ?: theme)) { showTheme = true }
                    DrawerRow(palette, if (busy) "ثواني…" else "دوّر على سيرفر تاني شغّال") {
                        if (!busy) { busy = true; statusMsg = "بدوّر على سيرفرات شغّالة وبجرّبها واحد واحد…"
                            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                val found = ServerManager.search(context)
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                    busy = false
                                    if (found.isEmpty()) statusMsg = "ملقيتش سيرفر تاني شغّال دلوقتي، فهنكمّل على اللي إحنا عليه."
                                    else { ServerManager.save(context, found[0].base)
                                        statusMsg = "تمام، نقلنا لأسرع سيرفر شغّال: " + found[0].name +
                                            " (رد في " + found[0].ms + " مللي ثانية). لقينا " + found.size + " سيرفر بيرد." }
                                } } } }
                    DrawerRow(palette, if (busy) "ثواني…" else "دوّر على تحديث للتطبيق") {
                        if (!busy) { busy = true; statusMsg = "بدوّر على تحديث جديد…"
                            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                val rel = UpdateManager.check()
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                    if (rel == null) { busy = false; statusMsg = "معرفتش أوصل لجيت هاب، جرّب تاني كمان شوية." }
                                    else if (!UpdateManager.isNewer(rel.tag)) { busy = false
                                        statusMsg = "إنت أصلًا على أحدث نسخة (" + UpdateManager.VERSION + ")." }
                                    else if (rel.apkUrl.isBlank()) { busy = false
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rel.pageUrl))) }
                                    else { statusMsg = "بنزّل نسخة " + rel.tag + "، استنى حبة…"
                                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                            val ok = UpdateManager.downloadAndInstall(context, rel.apkUrl)
                                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                                busy = false
                                                if (!ok) statusMsg = "التنزيل مكملش، جرّبه من صفحة الإصدارات على جيت هاب." } } } } } } }
                    DrawerRow(palette, "عن التطبيق") { showAbout = true }
                    statusMsg?.let { Text(it, fontSize = 13.sp, color = palette.accent,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
                    HorizontalDivider(color = palette.inputBorder)
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        val active = conversations.filter { !it.archived }
                        if (active.isEmpty()) {
                            item {
                                Text(
                                    "لسه معندكش محادثات محفوظة",
                                    color = palette.muted, fontSize = 14.sp,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                        items(active, key = { it.id }) { conv ->
                            ConversationRow(
                                palette, conv,
                                selected = conv.id == currentId,
                                waiting = conv.id == waitingConvId && waitingSince != 0L,
                                onOpen = { openAndClose(conv.id) },
                                onRename = { renameTarget = conv },
                                onArchiveToggle = { db.setArchived(conv.id, true) },
                                onDelete = { deleteTarget = conv }
                            )
                        }
                        val archived = conversations.filter { it.archived }
                        if (archived.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showArchived = !showArchived }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        IconArchive, null, tint = palette.muted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        "المحادثات المؤرشفة (${archived.size})",
                                        fontSize = 15.sp, color = palette.muted
                                    )
                                }
                            }
                            if (showArchived) {
                                items(archived, key = { "a" + it.id }) { conv ->
                                    ConversationRow(
                                        palette, conv,
                                        selected = conv.id == currentId,
                                        waiting = conv.id == waitingConvId && waitingSince != 0L,
                                        onOpen = { openAndClose(conv.id) },
                                        onRename = { renameTarget = conv },
                                        onArchiveToggle = { db.setArchived(conv.id, false) },
                                        onDelete = { deleteTarget = conv }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    ) {
        ChatScreen(
            palette = palette, theme = theme,
            onOpenDrawer = { scope.launch { drawerState.open() } },
            onNewChat = { db.openConversation(null) },
            onSend = onSend
        )
    }


    if (showTheme) {
        AlertDialog(onDismissRequest = { showTheme = false },
            title = { Text("اختار شكل التطبيق") },
            text = { Column { ThemeNames.forEach { (id, label) ->
                Row(modifier = Modifier.fillMaxWidth().clickable { onTheme(id); showTheme = false }
                    .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (id == theme) "● " else "○ ", color = palette.accent, fontSize = 16.sp)
                    Box(Modifier.size(28.dp).clip(RoundedCornerShape(styleFor(id).bubbleR.dp))
                      .background(when(id){"claude"->Color(0xFFD97757);"gemini"->Color(0xFF4285F4);"instinct"->Color(0xFF8B5CF6);else->Color(0xFF10A37F)}))
                    Spacer(Modifier.width(10.dp))
                    Text(label, fontSize = 16.sp, color = palette.text, fontFamily = styleFor(id).font) } } } },
            confirmButton = { TextButton(onClick = { showTheme = false }) { Text("إغلاق") } })
    }
    if (showAbout) {
        AlertDialog(onDismissRequest = { showAbout = false },
            title = { Text("Q Dark") },
            text = { Text("الإصدار " + UpdateManager.VERSION + "\n\n" +
                "تطبيق شات بالعربي مع نموذج Qwen. بيستنى الرد حتى لو خرجت منه، ومحادثاتك محفوظة على موبايلك بس، مش بتروح لأي حد.\n\n" +
                "اللي عمله: أحمد توفيق — محاسب قانوني\nمكتب محاسبة أحمد توفيق، الهانوفيل، الإسكندرية\n" +
                "واتساب: 01270180195\nالموقع: tawfikoffice.pages.dev\n" +
                "الكود مفتوح المصدر: github.com/tefaalexandria/qwen-chat") },
            confirmButton = { TextButton(onClick = { showAbout = false }) { Text("تمام") } })
    }

    if (showBatteryHelp) {
        AlertDialog(
            onDismissRequest = { showBatteryHelp = false },
            title = { Text("خلي الرد يكمّل في الخلفية") },
            text = {
                Text(
                    "موبايلات شاومي وريدمي ساعات بتقطع الاتصال أول ما تقفل الشاشة أو تفتح تطبيق تاني، فالرد بيقف. عشان يكمّل للآخر:\n" +
                    "١) دوس «استثناء البطارية» واختار «بدون قيود».\n" +
                    "٢) دوس «التشغيل التلقائي» وفعّله للتطبيق ده.\n" +
                    "٣) ولو لسه بيقف، من إعدادات التطبيق ثم البطارية اختار «بدون قيود»."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + context.packageName)
                            )
                        )
                    } catch (e: Exception) {
                        try {
                            context.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            )
                        } catch (e2: Exception) { /* ignore */ }
                    }
                }) { Text("استثناء البطارية") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        try {
                            val i = Intent().setComponent(
                                android.content.ComponentName(
                                    "com.miui.securitycenter",
                                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                                )
                            )
                            context.startActivity(i)
                        } catch (e: Exception) {
                            Toast.makeText(
                                context,
                                "فعّل التشغيل التلقائي من إعدادات الموبايل ثم التطبيقات",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }) { Text("التشغيل التلقائي") }
                    TextButton(onClick = { showBatteryHelp = false }) { Text("إغلاق") }
                }
            }
        )
    }

    renameTarget?.let { conv ->
        var title by remember(conv.id) { mutableStateOf(conv.title) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("غيّر اسم المحادثة") },
            text = {
                OutlinedTextField(
                    value = title, onValueChange = { title = it },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (title.isNotBlank()) db.renameConversation(conv.id, title)
                    renameTarget = null
                }) { Text("احفظ") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("إلغاء") }
            }
        )
    }

    deleteTarget?.let { conv ->
        val isWaitingConv = conv.id == waitingConvId && waitingSince != 0L
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("تمسح المحادثة دي؟") },
            text = {
                Text(
                    if (isWaitingConv)
                        "في رد لسه بيجهّز في المحادثة دي. لو مسحتها هنوقّف الرد ونمسح المحادثة كلها."
                    else "المحادثة هتتمسح خالص ومش هتعرف ترجعها تاني."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (isWaitingConv) ChatService.stop(context, savePartial = false)
                    db.deleteConversation(conv.id)
                    deleteTarget = null
                }) { Text("امسح") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
private fun DrawerRow(palette: Palette, label: String, onClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clickable { onClick() }
        .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 15.sp, color = palette.text) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(
    palette: Palette,
    conv: Conversation,
    selected: Boolean,
    waiting: Boolean,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onArchiveToggle: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) palette.selectedRow else Color.Transparent)
            .combinedClickable(onClick = onOpen, onLongClick = { menuOpen = true })
            .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            conv.title,
            fontSize = 15.sp,
            color = palette.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (waiting) {
            Text("بيرد…", fontSize = 12.sp, color = palette.muted)
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(36.dp)) {
                Icon(IconDots, "خيارات", tint = palette.muted, modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("غيّر الاسم") },
                    onClick = { menuOpen = false; onRename() }
                )
                DropdownMenuItem(
                    text = { Text(if (conv.archived) "رجّعها من الأرشيف" else "أرشفها") },
                    onClick = { menuOpen = false; onArchiveToggle() }
                )
                DropdownMenuItem(
                    text = { Text("امسحها") },
                    onClick = { menuOpen = false; onDelete() }
                )
            }
        }
    }
}

@Composable
private fun ChatScreen(
    palette: Palette, theme: String,
    onOpenDrawer: () -> Unit,
    onNewChat: () -> Unit,
    onSend: (String) -> Unit
) {
    val context = LocalContext.current
    val messages by ChatBus.messages.collectAsState()
    val currentId by ChatBus.currentConversationId.collectAsState()
    val waitingSince by ChatBus.waitingSince.collectAsState()
    val waitingConvId by ChatBus.waitingConversationId.collectAsState()
    var input by remember { mutableStateOf("") }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val listState = rememberLazyListState()
    val waitingHere = waitingSince != 0L && waitingConvId == currentId
    val waitingElsewhere = waitingSince != 0L && waitingConvId != currentId

    LaunchedEffect(waitingSince) {
        while (waitingSince != 0L) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    LaunchedEffect(messages.size, waitingHere, currentId) {
        val target = messages.size + if (waitingHere) 1 else 0
        if (target > 0) listState.animateScrollToItem(target - 1)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bg)
            .statusBarsPadding()
    ) {
        // Top bar — minimal, like ChatGPT
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onOpenDrawer) {
                Icon(IconMenu, "المحادثات", tint = palette.text)
            }
            Text(
                "Q Dark  " + styleFor(theme).badge,
                fontFamily = styleFor(theme).font,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.text,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onNewChat) {
                Icon(IconCompose, "محادثة جديدة", tint = palette.text)
            }
        }

        // Messages
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val maxBubbleWidth = maxWidth * 0.75f
            if (messages.isEmpty() && !waitingHere) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        styleFor(theme).greeting,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold, fontFamily = styleFor(theme).font,
                        color = palette.accent
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "الرد ممكن ياخد من كام ثانية لحد خمس دقايق تقريبًا. تقدر تسيب التطبيق وترجع، هتلاقي الرد مستنيك.",
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        color = palette.muted
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        MessageItem(palette, theme, msg, maxBubbleWidth)
                    }
                    if (waitingHere) {
                        item {
                            val secs = ((now - waitingSince) / 1000).coerceAtLeast(0)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "بيفكّر… " + durationAr(secs),
                                    fontSize = 15.sp,
                                    color = palette.muted,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                TextButton(onClick = { ChatService.stop(context) }) {
                                    Text("وقّف الرد", color = palette.error, fontSize = 15.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Subtle waiting status when the reply belongs to another conversation
        if (waitingElsewhere) {
            val secs = ((now - waitingSince) / 1000).coerceAtLeast(0)
            Text(
                "في رد بيجهّز في محادثة تانية… " + durationAr(secs),
                fontSize = 13.sp,
                color = palette.muted,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 2.dp)
            )
        }

        // Input pill — ChatGPT style
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(styleFor(theme).inputR.dp))
                    .background(palette.inputBg)
                    .border(styleFor(theme).borderW.dp, palette.accent, RoundedCornerShape(styleFor(theme).inputR.dp))
                    .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 8.dp)
                ) {
                    if (input.isEmpty()) {
                        Text(
                            if (waitingSince != 0L) "استنى الرد، أو وقّفه واكتب سؤال جديد…" else "اكتب سؤالك هنا…",
                            fontSize = 16.sp,
                            color = palette.muted
                        )
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it },
                        textStyle = TextStyle(
                            fontSize = 16.sp,
                            lineHeight = 22.sp,
                            color = palette.text
                        ),
                        cursorBrush = SolidColor(palette.text),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences
                        ),
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (waitingSince != 0L) {
                    // Stop generation, like ChatGPT's stop button.
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(palette.error)
                            .clickable { ChatService.stop(context) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            IconStop, "وقّف الرد",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    val canSend = input.isNotBlank()
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (canSend) palette.accent else palette.sendDisabledBg)
                            .clickable(enabled = canSend) {
                                onSend(input)
                                input = ""
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            IconArrowUp, "ابعت",
                            tint = palette.sendIcon,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

/** Natural Egyptian duration: "٥ ثواني" style counts without stiff grammar. */
private fun durationAr(secs: Long): String {
    fun unit(n: Long, one: String, two: String, few: String, many: String) = when {
        n == 1L -> one
        n == 2L -> two
        n in 3..10 -> "$n $few"
        else -> "$n $many"
    }
    val s = unit(secs % 60, "ثانية واحدة", "ثانيتين", "ثواني", "ثانية")
    if (secs < 60) return "($s)"
    val m = unit(secs / 60, "دقيقة واحدة", "دقيقتين", "دقايق", "دقيقة")
    return if (secs % 60 == 0L) "($m)" else "($m و$s)"
}

@Composable
private fun MessageItem(palette: Palette, theme: String, msg: ChatMessage, maxBubbleWidth: androidx.compose.ui.unit.Dp) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var copied by remember(msg.id) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }
    fun copy() {
        clipboard.setText(AnnotatedString(msg.text))
        copied = true
        Toast.makeText(context, "اتنسخ خلاص", Toast.LENGTH_SHORT).show()
    }

    if (msg.role == "user") {
        // User: light-gray rounded bubble at the end side (ChatGPT style)
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = maxBubbleWidth)
                    .clip(RoundedCornerShape(styleFor(theme).bubbleR.dp))
                    .background(palette.userBubble)
                    .border(styleFor(theme).borderW.dp, palette.accent, RoundedCornerShape(styleFor(theme).bubbleR.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                SelectionContainer {
                    Text(
                        msg.text,
                        fontSize = 16.sp, fontFamily = styleFor(theme).font,
                        lineHeight = 24.sp,
                        color = palette.text
                    )
                }
            }
            CopyAction(palette, copied) { copy() }
        }
    } else {
        // Assistant: plain full-width text, no bubble + copy action row
        Column(modifier = Modifier.fillMaxWidth()
            .then(if (styleFor(theme).asstBg != null) Modifier.clip(RoundedCornerShape(styleFor(theme).asstR.dp))
                .background(styleFor(theme).asstBg!!)
                .border(styleFor(theme).borderW.dp, palette.accent, RoundedCornerShape(styleFor(theme).asstR.dp))
                .padding(12.dp) else Modifier)) {
            Text(styleFor(theme).badge, fontSize = 12.sp, color = palette.accent, fontFamily = styleFor(theme).font)
            SelectionContainer {
                Text(
                    msg.text,
                    fontSize = 16.sp, fontFamily = styleFor(theme).font,
                    lineHeight = 26.sp,
                    color = if (msg.role == "error") palette.error else palette.text,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            CopyAction(palette, copied) { copy() }
        }
    }
}

@Composable
private fun CopyAction(palette: Palette, copied: Boolean, onCopy: () -> Unit) {
    Row(
        modifier = Modifier
            .padding(top = 2.dp)
            .alpha(if (copied) 1f else 0.85f)
    ) {
        IconButton(onClick = onCopy, modifier = Modifier.size(34.dp)) {
            Icon(
                if (copied) IconCheck else IconCopy,
                contentDescription = "نسخ",
                tint = palette.muted,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}
