package com.aivideostudio

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.util.Base64

private const val CHAT_PAGE = "گفت‌وگوی جدید"
private const val SETTINGS_PAGE = "تنظیمات"
private const val AI_PAGE = "مرکز هوش مصنوعی"

data class ChatMessage(
    val id: Long,
    val text: String,
    val fromUser: Boolean,
    val attachmentName: String? = null,
    val attachmentUri: String? = null
)

data class ChatSession(val id: String, val title: String, val updatedAt: Long, val messages: List<ChatMessage>)
data class ProjectGroup(val id: String, val title: String, val createdAt: Long, val chatIds: List<String>)

data class ProviderConfig(
    val baseUrl: String = "https://api.openai.com/v1",
    val apiKey: String = "",
    val model: String = "gpt-4o-mini",
    val fallbackBaseUrl: String = "",
    val fallbackApiKey: String = "",
    val fallbackModel: String = ""
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { StudioTheme { StudioApp(this) } }
    }
}

@Composable
private fun StudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF9B8CFF),
            secondary = Color(0xFF73C7B5),
            background = Color(0xFF101116),
            surface = Color(0xFF191B23),
            onBackground = Color(0xFFF3F3F7),
            onSurface = Color(0xFFF3F3F7)
        ),
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun StudioApp(context: Context) {
    val sessions = remember { mutableStateListOf<ChatSession>().apply { addAll(loadSessions(context)) } }
    if (sessions.isEmpty()) {
        sessions.add(ChatSession(java.util.UUID.randomUUID().toString(), "گفت‌وگوی جدید", System.currentTimeMillis(), emptyList()))
        saveSessions(context, sessions)
    }
    var activeChatId by rememberSaveable { mutableStateOf(sessions.first().id) }
    val messages = remember(activeChatId) {
        mutableStateListOf<ChatMessage>().apply { addAll(sessions.firstOrNull { it.id == activeChatId }?.messages.orEmpty()) }
    }
    var draft by rememberSaveable { mutableStateOf("") }
    var selectedPage by rememberSaveable { mutableStateOf(CHAT_PAGE) }
    var sending by remember { mutableStateOf(false) }
    var chatError by remember { mutableStateOf<String?>(null) }
    var sessionMenuId by remember { mutableStateOf<String?>(null) }
    var renameTargetId by remember { mutableStateOf<String?>(null) }
    var renameValue by rememberSaveable { mutableStateOf("") }
    var deleteTargetId by remember { mutableStateOf<String?>(null) }
    val drawerState = androidx.compose.material3.rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val name = queryDisplayName(context, uri) ?: "فایل انتخاب‌شده"
            messages.add(ChatMessage(
                id = System.currentTimeMillis(),
                text = "لطفاً فایل پیوست‌شده را بررسی کن: $name",
                fromUser = true,
                attachmentName = name,
                attachmentUri = uri.toString()
            ))
            persistActiveSession(context, sessions, activeChatId, messages)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = Color(0xFF191B23),
                modifier = Modifier.fillMaxWidth(0.84f)
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text("AI VIDEO STUDIO", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("فضای تولید محتوای هوشمند", color = Color(0xFFAAAAB8), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.size(18.dp))
                    NavigationDrawerItem(
                        label = { Text("گفت‌وگوی جدید") },
                        selected = false,
                        onClick = {
                            persistActiveSession(context, sessions, activeChatId, messages)
                            val fresh = ChatSession(java.util.UUID.randomUUID().toString(), "گفت‌وگوی جدید", System.currentTimeMillis(), emptyList())
                            sessions.add(0, fresh)
                            activeChatId = fresh.id
                            selectedPage = CHAT_PAGE
                            chatError = null
                            saveSessions(context, sessions)
                            scope.launch { drawerState.close() }
                        },
                        icon = { Icon(Icons.Default.Add, contentDescription = null) }
                    )
                    sessions.forEach { session ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (selectedPage == CHAT_PAGE && activeChatId == session.id)
                                        Color(0xFF302B49) else Color.Transparent
                                )
                                .combinedClickable(
                                    onClick = {
                                        persistActiveSession(context, sessions, activeChatId, messages)
                                        activeChatId = session.id
                                        selectedPage = CHAT_PAGE
                                        chatError = null
                                        scope.launch { drawerState.close() }
                                    },
                                    onLongClick = {
                                        sessionMenuId = session.id
                                    }
                                )
                                .padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(session.title, maxLines = 1, modifier = Modifier.weight(1f))
                            if (sessionMenuId == session.id) {
                                androidx.compose.material3.DropdownMenu(
                                    expanded = true,
                                    onDismissRequest = { sessionMenuId = null }
                                ) {
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text("تغییر نام") },
                                        onClick = {
                                            renameTargetId = session.id
                                            renameValue = session.title
                                            sessionMenuId = null
                                        }
                                    )
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text("حذف گفت‌وگو") },
                                        onClick = {
                                            deleteTargetId = session.id
                                            sessionMenuId = null
                                        }
                                    )
                                }
                            }
                        }
                    }
                    renameTargetId?.let { targetId ->
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { renameTargetId = null },
                            title = { Text("تغییر نام گفت‌وگو") },
                            text = {
                                OutlinedTextField(
                                    value = renameValue,
                                    onValueChange = { renameValue = it.take(60) },
                                    singleLine = true,
                                    label = { Text("نام جدید") }
                                )
                            },
                            confirmButton = {
                                androidx.compose.material3.TextButton(onClick = {
                                    val index = sessions.indexOfFirst { it.id == targetId }
                                    val cleanName = renameValue.trim()
                                    if (index >= 0 && cleanName.isNotEmpty()) {
                                        sessions[index] = sessions[index].copy(
                                            title = cleanName,
                                            updatedAt = System.currentTimeMillis()
                                        )
                                        saveSessions(context, sessions)
                                    }
                                    renameTargetId = null
                                }) { Text("ذخیره") }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(onClick = {
                                    renameTargetId = null
                                }) { Text("انصراف") }
                            }
                        )
                    }
                    deleteTargetId?.let { targetId ->
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { deleteTargetId = null },
                            title = { Text("حذف گفت‌وگو؟") },
                            text = { Text("این گفت‌وگو و پیام‌های ذخیره‌شده‌اش حذف می‌شوند. پروژه‌هایی که به آن پیوند دارند نیز دیگر آن را نمایش نمی‌دهند.") },
                            confirmButton = {
                                androidx.compose.material3.TextButton(onClick = {
                                    sessions.removeAll { it.id == targetId }
                                    if (sessions.isEmpty()) {
                                        sessions.add(
                                            ChatSession(
                                                java.util.UUID.randomUUID().toString(),
                                                "گفت‌وگوی جدید",
                                                System.currentTimeMillis(),
                                                emptyList()
                                            )
                                        )
                                    }
                                    if (activeChatId == targetId) {
                                        activeChatId = sessions.first().id
                                        selectedPage = CHAT_PAGE
                                        chatError = null
                                    }
                                    saveSessions(context, sessions)
                                    deleteTargetId = null
                                }) { Text("حذف") }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(onClick = {
                                    deleteTargetId = null
                                }) { Text("انصراف") }
                            }
                        )
                    }
                    Divider(Modifier.padding(vertical = 12.dp), color = Color(0xFF343642))
                    listOf(AI_PAGE, "تولید ویدیو", "کتابخانه مهارت‌ها و پروتکل‌ها", "سناریو و صحنه‌ها",
                        "استودیوی صدا", "تدوین و خروجی", "پروژه‌های من", "فایل‌ها و رسانه‌ها", SETTINGS_PAGE
                    ).forEach { item ->
                        NavigationDrawerItem(
                            label = { Text(item) },
                            selected = selectedPage == item,
                            onClick = {
                                selectedPage = item
                                scope.launch { drawerState.close() }
                            }
                        )
                    }
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(if (selectedPage == CHAT_PAGE) "AI Video Studio" else selectedPage) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "باز کردن منو")
                        }
                    }
                )
            },
            containerColor = Color(0xFF101116),
            bottomBar = {
                if (selectedPage == CHAT_PAGE) {
                    Column(Modifier.fillMaxWidth().background(Color(0xFF191B23))) {
                        chatError?.let {
                            Text(it, color = Color(0xFFFF9B9B), modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { filePicker.launch(arrayOf("*/*")) }) {
                                Icon(Icons.Default.AttachFile, contentDescription = "افزودن فایل")
                            }
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("ایده ویدیوت را بنویس...") },
                                maxLines = 4,
                                shape = RoundedCornerShape(24.dp),
                                enabled = !sending
                            )
                            IconButton(
                                onClick = {
                                    val clean = draft.trim()
                                    val pendingAttachment = messages.lastOrNull()?.let {
                                        it.fromUser && it.attachmentUri != null
                                    } == true
                                    if ((clean.isNotEmpty() || pendingAttachment) && !sending) {
                                        draft = ""
                                        chatError = null
                                        if (clean.isNotEmpty()) {
                                            messages.add(ChatMessage(System.currentTimeMillis(), clean, true))
                                        }
                                        persistActiveSession(context, sessions, activeChatId, messages)
                                        sending = true
                                        scope.launch {
                                            try {
                                                val answer = withContext(Dispatchers.IO) {
                                                    ProviderApi.chat(context, ProviderStore.load(context), messages.toList())
                                                }
                                                messages.add(ChatMessage(System.currentTimeMillis(), answer, false))
                                                persistActiveSession(context, sessions, activeChatId, messages)
                                            } catch (e: Exception) {
                                                chatError = e.message ?: "ارتباط با سرویس‌دهنده ناموفق بود."
                                            } finally {
                                                sending = false
                                            }
                                        }
                                    }
                                },
                                enabled = (draft.isNotBlank() ||
                                    messages.lastOrNull()?.let { it.fromUser && it.attachmentUri != null } == true) && !sending
                            ) {
                                Icon(Icons.Default.Send, contentDescription = "ارسال", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        ) { padding ->
            when (selectedPage) {
                CHAT_PAGE -> ChatContent(messages, sending, Modifier.padding(padding))
                SETTINGS_PAGE, AI_PAGE -> ProviderSettingsScreen(context, Modifier.padding(padding))
                "تولید ویدیو" -> VideoGenerationScreen(context, Modifier.padding(padding))
                "پروژه‌های من" -> ProjectsScreen(context, sessions, activeChatId, Modifier.padding(padding))
                else -> FeaturePlaceholder(selectedPage, Modifier.padding(padding))
            }
        }
    }
}

@Composable
private fun ChatContent(messages: List<ChatMessage>, sending: Boolean, modifier: Modifier = Modifier) {
    if (messages.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(58.dp).background(Color(0xFF29243F), CircleShape), contentAlignment = Alignment.Center) {
                    Text("AI", color = Color(0xFFC9BEFF), fontWeight = FontWeight.Bold)
                }
                Text("چه ویدیویی بسازیم؟", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text("ایده‌ات را بنویس یا یک فایل مرجع اضافه کن.", color = Color(0xFFAAAAB8))
            }
        }
    } else {
        LazyColumn(
            modifier = modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(messages, key = { it.id }) { message ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        color = if (message.fromUser) Color(0xFF302B49) else Color(0xFF1D2029),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(0.88f)
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(message.text, color = Color(0xFFF3F3F7))
                            message.attachmentName?.let {
                                Spacer(Modifier.size(6.dp))
                                Text("پیوست: $it", color = Color(0xFFC9BEFF), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            if (sending) item {
                Text("در حال دریافت پاسخ از هوش مصنوعی…", color = Color(0xFFAAAAB8), modifier = Modifier.padding(8.dp))
            }
        }
    }
}

@Composable
private fun ProviderSettingsScreen(context: Context, modifier: Modifier = Modifier) {
    val savedConfig = remember { ProviderStore.load(context) }
    var baseUrl by remember { mutableStateOf(savedConfig.baseUrl) }
    var apiKey by remember { mutableStateOf(savedConfig.apiKey) }
    var model by remember { mutableStateOf(savedConfig.model) }
    var fallbackBaseUrl by remember { mutableStateOf(savedConfig.fallbackBaseUrl) }
    var fallbackApiKey by remember { mutableStateOf(savedConfig.fallbackApiKey) }
    var fallbackModel by remember { mutableStateOf(savedConfig.fallbackModel) }
    var showKey by remember { mutableStateOf(false) }
    var showFallbackKey by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("کلید API فقط روی همین دستگاه ذخیره می‌شود.") }
    var busy by remember { mutableStateOf(false) }
    var availableModels by remember { mutableStateOf(emptyList<String>()) }
    var modelMenuOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("اتصال سرویس‌دهنده هوش مصنوعی", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("از سرویس‌های سازگار با قالب OpenAI استفاده کن. آدرس پایه را بدون /chat/completions وارد کن.", color = Color(0xFFAAAAB8))
        Text("سرویس‌دهنده‌های آماده", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { baseUrl = "https://api.openai.com/v1"; model = "gpt-4o-mini" }, enabled = !busy) { Text("OpenAI") }
            Button(onClick = { baseUrl = "https://api.deepseek.com"; model = "deepseek-chat" }, enabled = !busy) { Text("DeepSeek") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { baseUrl = "https://openrouter.ai/api/v1"; model = "openai/gpt-4o-mini" }, enabled = !busy) { Text("OpenRouter") }
            Button(onClick = { baseUrl = "https://api.groq.com/openai/v1"; model = "llama-3.3-70b-versatile" }, enabled = !busy) { Text("Groq") }
        }
        OutlinedTextField(
            value = baseUrl, onValueChange = { baseUrl = it }, modifier = Modifier.fillMaxWidth(),
            label = { Text("Host URL / Base URL") }, singleLine = true, enabled = !busy
        )
        OutlinedTextField(
            value = apiKey, onValueChange = { apiKey = it }, modifier = Modifier.fillMaxWidth(),
            label = { Text("API Key") }, singleLine = true, enabled = !busy,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { Text(if (showKey) "پنهان" else "نمایش", modifier = Modifier.padding(8.dp)) }
        )
        OutlinedTextField(
            value = model, onValueChange = { model = it }, modifier = Modifier.fillMaxWidth(),
            label = { Text("نام مدل") }, singleLine = true, enabled = !busy
        )
        Button(
            onClick = {
                val config = ProviderConfig(baseUrl.trim().trimEnd('/'), apiKey.trim(), model.trim(),
                    fallbackBaseUrl.trim().trimEnd('/'), fallbackApiKey.trim(), fallbackModel.trim())
                if (config.baseUrl.isBlank() || config.apiKey.isBlank()) {
                    status = "برای دریافت فهرست مدل‌ها، آدرس و کلید API را وارد کن."
                } else {
                    busy = true
                    status = "در حال دریافت فهرست مدل‌های قابل دسترس…"
                    scope.launch {
                        try {
                            val found = withContext(Dispatchers.IO) { ProviderApi.listModels(config) }
                            availableModels = found
                            if (found.isNotEmpty() && found.none { it.equals(model, ignoreCase = true) }) {
                                model = chooseDefaultModel(found)
                            }
                            status = if (found.isEmpty()) "سرویس‌دهنده فهرست مدل خالی برگرداند."
                                else "فهرست " + found.size + " مدل دریافت شد. مدل پیشنهادی: " + model
                        } catch (e: Exception) {
                            status = "دریافت مدل‌ها ناموفق بود: " + (e.message ?: "خطای نامشخص")
                        } finally {
                            busy = false
                        }
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "در حال دریافت…" else "دریافت مدل‌ها و انتخاب خودکار") }
        Box {
            androidx.compose.material3.TextButton(
                onClick = { modelMenuOpen = true },
                enabled = !busy && availableModels.isNotEmpty()
            ) { Text("انتخاب دستی از فهرست مدل‌ها (" + availableModels.size + ")") }
            androidx.compose.material3.DropdownMenu(
                expanded = modelMenuOpen,
                onDismissRequest = { modelMenuOpen = false }
            ) {
                availableModels.take(100).forEach { item ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(item) },
                        onClick = {
                            model = item
                            modelMenuOpen = false
                        }
                    )
                }
            }
        }
        TextButtonLike(text = if (showKey) "پنهان‌کردن کلید اصلی" else "نمایش کلید اصلی", enabled = !busy) { showKey = !showKey }
        Divider(color = Color(0xFF343642))
        Text("سرویس‌دهنده پشتیبان (اختیاری)", fontWeight = FontWeight.SemiBold)
        Text("اگر سرویس اصلی خطا بدهد، برنامه به‌طور خودکار این سرویس را امتحان می‌کند.", color = Color(0xFFAAAAB8), style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                fallbackBaseUrl = "https://api.deepseek.com"
                fallbackModel = "deepseek-chat"
            }, enabled = !busy) { Text("DeepSeek پشتیبان") }
            Button(onClick = {
                fallbackBaseUrl = "https://api.groq.com/openai/v1"
                fallbackModel = "llama-3.3-70b-versatile"
            }, enabled = !busy) { Text("Groq پشتیبان") }
        }
        OutlinedTextField(
            value = fallbackBaseUrl, onValueChange = { fallbackBaseUrl = it },
            modifier = Modifier.fillMaxWidth(), label = { Text("آدرس سرویس پشتیبان") },
            singleLine = true, enabled = !busy
        )
        OutlinedTextField(
            value = fallbackApiKey, onValueChange = { fallbackApiKey = it },
            modifier = Modifier.fillMaxWidth(), label = { Text("کلید API پشتیبان") },
            singleLine = true, enabled = !busy,
            visualTransformation = if (showFallbackKey) VisualTransformation.None else PasswordVisualTransformation()
        )
        OutlinedTextField(
            value = fallbackModel, onValueChange = { fallbackModel = it },
            modifier = Modifier.fillMaxWidth(), label = { Text("مدل پشتیبان") },
            singleLine = true, enabled = !busy
        )
        TextButtonLike(
            text = if (showFallbackKey) "پنهان‌کردن کلید پشتیبان" else "نمایش کلید پشتیبان",
            enabled = !busy
        ) { showFallbackKey = !showFallbackKey }
        Button(
            onClick = {
                val config = ProviderConfig(baseUrl.trim().trimEnd('/'), apiKey.trim(), model.trim(),
                    fallbackBaseUrl.trim().trimEnd('/'), fallbackApiKey.trim(), fallbackModel.trim())
                if (config.baseUrl.isBlank() || config.apiKey.isBlank() || config.model.isBlank()) {
                    status = "هر سه فیلد اصلی آدرس، کلید و مدل باید تکمیل شوند."
                } else if ((config.fallbackBaseUrl.isNotBlank() || config.fallbackModel.isNotBlank()) &&
                    (config.fallbackBaseUrl.isBlank() || config.fallbackApiKey.isBlank() || config.fallbackModel.isBlank())) {
                    status = "برای فعال‌کردن سرویس پشتیبان، آدرس، کلید و مدل آن را کامل وارد کن."
                } else {
                    ProviderStore.save(context, config)
                    status = "تنظیمات اصلی و پشتیبان روی دستگاه ذخیره شدند."
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text("ذخیره تنظیمات") }
        Button(
            onClick = {
                val config = ProviderConfig(baseUrl.trim().trimEnd('/'), apiKey.trim(), model.trim(),
                    fallbackBaseUrl.trim().trimEnd('/'), fallbackApiKey.trim(), fallbackModel.trim())
                if (config.baseUrl.isBlank() || config.apiKey.isBlank() || config.model.isBlank()) {
                    status = "ابتدا آدرس، کلید و مدل را وارد کن."
                } else if ((config.fallbackBaseUrl.isNotBlank() || config.fallbackModel.isNotBlank()) &&
                    (config.fallbackBaseUrl.isBlank() || config.fallbackApiKey.isBlank() || config.fallbackModel.isBlank())) {
                    status = "برای فعال‌کردن سرویس پشتیبان، آدرس، کلید و مدل آن را کامل وارد کن."
                } else {
                    ProviderStore.save(context, config)
                    busy = true
                    status = "در حال آزمایش اتصال سرویس اصلی…"
                    scope.launch {
                        status = try {
                            withContext(Dispatchers.IO) { ProviderApi.test(config) }
                            "اتصال موفق بود؛ سرویس‌دهنده پاسخ داد."
                        } catch (e: Exception) {
                            "اتصال ناموفق: " + (e.message ?: "خطای نامشخص")
                        }
                        busy = false
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "در حال بررسی…" else "آزمایش اتصال") }
        Text(status, color = if (status.startsWith("اتصال ناموفق")) Color(0xFFFF9B9B) else Color(0xFF9ED9B8))
        Text("در صورت خطای سرویس اصلی، سرویس پشتیبان نیز امتحان می‌شود. پیوست‌های تصویری، PDF، فایل‌های متنی، ویدیو (با نمونه‌برداری حداکثر ۵ فریم) و فایل‌های صوتی (با سرویس سازگار با /audio/transcriptions) پردازش می‌شوند.", color = Color(0xFFAAAAB8), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun TextButtonLike(text: String, enabled: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.TextButton(onClick = onClick, enabled = enabled) { Text(text) }
}

@Composable
private fun ProjectsScreen(
    context: Context,
    sessions: List<ChatSession>,
    activeChatId: String,
    modifier: Modifier = Modifier
) {
    val projects = remember { mutableStateListOf<ProjectGroup>().apply { addAll(loadProjects(context)) } }
    var projectName by rememberSaveable { mutableStateOf("") }
    var selectedProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedProject = projects.firstOrNull { it.id == selectedProjectId }

    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("پروژه‌های من", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("هر پروژه می‌تواند چند گفت‌وگوی مرتبط را کنار هم نگه دارد.", color = Color(0xFFAAAAB8))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = projectName,
                onValueChange = { projectName = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("نام پروژه جدید") }
            )
            Button(onClick = {
                val name = projectName.trim()
                if (name.isNotEmpty()) {
                    val project = ProjectGroup(java.util.UUID.randomUUID().toString(), name.take(48),
                        System.currentTimeMillis(), emptyList())
                    projects.add(0, project)
                    saveProjects(context, projects)
                    selectedProjectId = project.id
                    projectName = ""
                }
            }, enabled = projectName.isNotBlank()) { Text("ساخت") }
        }
        if (projects.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text("هنوز پروژه‌ای نساخته‌ای.", color = Color(0xFFAAAAB8))
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                items(projects, key = { it.id }) { project ->
                    Surface(
                        color = if (selectedProjectId == project.id) Color(0xFF302B49) else Color(0xFF1D2029),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(project.title, fontWeight = FontWeight.SemiBold)
                            Text("${project.chatIds.size} گفت‌وگو", color = Color(0xFFAAAAB8), style = MaterialTheme.typography.bodySmall)
                            Button(onClick = { selectedProjectId = project.id }) { Text("نمایش پروژه") }
                        }
                    }
                }
            }
        }
        selectedProject?.let { project ->
            Divider(color = Color(0xFF343642))
            Text("محتوای پروژه: ${project.title}", fontWeight = FontWeight.SemiBold)
            val linkedChats = sessions.filter { it.id in project.chatIds }
            if (linkedChats.isEmpty()) {
                Text("هنوز گفت‌وگویی به این پروژه اضافه نشده است.", color = Color(0xFFAAAAB8))
            } else {
                linkedChats.forEach { Text("• ${it.title}", color = Color(0xFFD8D5E8)) }
            }
            val active = sessions.firstOrNull { it.id == activeChatId }
            Button(
                onClick = {
                    if (active != null && active.id !in project.chatIds) {
                        val index = projects.indexOfFirst { it.id == project.id }
                        if (index >= 0) {
                            projects[index] = project.copy(chatIds = project.chatIds + active.id)
                            saveProjects(context, projects)
                        }
                    }
                },
                enabled = active != null && active.id !in project.chatIds,
                modifier = Modifier.fillMaxWidth()
            ) { Text("افزودن گفت‌وگوی فعلی به این پروژه") }
            androidx.compose.material3.TextButton(
                onClick = {
                    projects.removeAll { it.id == project.id }
                    saveProjects(context, projects)
                    selectedProjectId = null
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("حذف پروژه") }
        }
    }
}

@Composable
private fun FeaturePlaceholder(title: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("این قابلیت هنوز پیاده‌سازی نشده است و تا آماده‌شدن، به‌عنوان قابلیت فعال نمایش داده نمی‌شود.", color = Color(0xFFAAAAB8))
        }
    }
}

private fun appendVideoKeyframes(
    context: Context,
    uri: Uri,
    fileName: String,
    parts: JSONArray
): String {
    val descriptorLength = runCatching {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
    }.getOrDefault(-1L)
    if (descriptorLength > 40L * 1024 * 1024) {
        throw IllegalStateException("حجم ویدیو بیش از ۴۰ مگابایت است.")
    }

    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull() ?: 0L
        if (durationMs <= 0L) {
            throw IllegalStateException("مدت ویدیو قابل تشخیص نیست یا فایل معتبر نیست.")
        }
        val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            ?.toIntOrNull() ?: 0
        val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            ?.toIntOrNull() ?: 0
        val fractions = listOf(0.05, 0.25, 0.50, 0.75, 0.95)
        var addedFrames = 0

        fractions.forEachIndexed { index, fraction ->
            val timestampUs = (durationMs * 1000.0 * fraction).toLong()
                .coerceIn(0L, (durationMs * 1000L).coerceAtLeast(1L))
            val frame = retriever.getFrameAtTime(
                timestampUs,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            )
            if (frame != null) {
                val maxDimension = 768
                val scale = minOf(
                    1.0,
                    maxDimension.toDouble() / frame.width.coerceAtLeast(1),
                    maxDimension.toDouble() / frame.height.coerceAtLeast(1)
                )
                val scaled = if (scale < 1.0) {
                    Bitmap.createScaledBitmap(
                        frame,
                        (frame.width * scale).toInt().coerceAtLeast(1),
                        (frame.height * scale).toInt().coerceAtLeast(1),
                        true
                    )
                } else frame
                try {
                    val output = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 72, output)
                    val bytes = output.toByteArray()
                    if (bytes.isNotEmpty() && bytes.size <= 1_500_000) {
                        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
                        val seconds = timestampUs / 1_000_000.0
                        parts.put(JSONObject().put("type", "text").put(
                            "text",
                            "فریم ${index + 1} از ویدیوی $fileName، زمان تقریبی ${"%.1f".format(java.util.Locale.US, seconds)} ثانیه"
                        ))
                        parts.put(JSONObject().put("type", "image_url").put(
                            "image_url",
                            JSONObject().put("url", "data:image/jpeg;base64,$encoded")
                        ))
                        addedFrames++
                    }
                } finally {
                    if (scaled !== frame) scaled.recycle()
                    frame.recycle()
                }
            }
        }
        if (addedFrames == 0) {
            throw IllegalStateException("هیچ فریم قابل‌خواندنی از ویدیو استخراج نشد.")
        }
        val durationSeconds = durationMs / 1000.0
        return "ویدیوی پیوست‌شده: $fileName\nمدت: ${"%.1f".format(java.util.Locale.US, durationSeconds)} ثانیه\nابعاد: ${width}×${height}\nتعداد فریم‌های نمونه‌برداری‌شده برای بررسی تصویری: $addedFrames از ۵"
    } catch (error: Exception) {
        if (error is IllegalStateException) throw error
        throw IllegalStateException("خواندن فریم‌های ویدیو ناموفق بود: ${error.message ?: "خطای نامشخص"}")
    } finally {
        retriever.release()
    }
}

private fun readLimitedBytes(input: InputStream, maxBytes: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        if (total > maxBytes) {
            throw IllegalStateException("حجم فایل از حد مجاز بیشتر است.")
        }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

private fun chooseDefaultModel(models: List<String>): String {
    val preferences = listOf(
        "gpt-4o-mini",
        "deepseek-chat",
        "llama-3.3-70b-versatile",
        "openai/gpt-4o-mini",
        "google/gemini-2.0-flash-001",
        "claude-3-5-haiku"
    )
    return preferences.firstNotNullOfOrNull { preferred ->
        models.firstOrNull { it.equals(preferred, ignoreCase = true) }
    } ?: models.first()
}

private object ProviderApi {
    fun test(config: ProviderConfig) {
        request(config, JSONArray().put(JSONObject().put("role", "user").put("content", "Reply with OK.")), 8)
    }

    fun listModels(config: ProviderConfig): List<String> {
        if (config.apiKey.isBlank()) throw IllegalStateException("کلید API وارد نشده است.")
        val connection = URL(config.baseUrl.trimEnd('/') + "/models").openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 20000
        connection.readTimeout = 45000
        connection.setRequestProperty("Authorization", "Bearer " + config.apiKey)
        try {
            val code = connection.responseCode
            val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code: " + body.take(400))
            }
            val data = JSONObject(body).optJSONArray("data") ?: JSONArray()
            return buildList {
                for (i in 0 until data.length()) {
                    val id = data.optJSONObject(i)?.optString("id").orEmpty()
                    if (id.isNotBlank()) add(id)
                }
            }.distinct().sorted()
        } finally {
            connection.disconnect()
        }
    }

    fun chat(context: Context, config: ProviderConfig, history: List<ChatMessage>): String {
        if (config.apiKey.isBlank()) throw IllegalStateException("ابتدا در تنظیمات کلید API را وارد کن.")
        val payload = JSONArray()
        payload.put(JSONObject().put("role", "system").put("content",
            "You are AI Video Studio, a helpful assistant that helps plan and create videos. Reply in the user's language."))
        history.takeLast(24).forEach { message ->
            if (message.attachmentUri == null) {
                payload.put(JSONObject().put("role", if (message.fromUser) "user" else "assistant").put("content", message.text))
            } else {
                val parts = JSONArray()
                parts.put(JSONObject().put("type", "text").put("text", message.text))
                val uri = Uri.parse(message.attachmentUri)
                val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
                val name = message.attachmentName.orEmpty()
                when {
                    mime.startsWith("image/") -> {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                            val data = readLimitedBytes(input, 4 * 1024 * 1024)
                            if (data.size > 4 * 1024 * 1024) {
                                throw IllegalStateException("حجم تصویر بیش از ۴ مگابایت است.")
                            }
                            data
                        } ?: throw IllegalStateException("خواندن تصویر پیوست‌شده ممکن نشد.")
                        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
                        parts.put(JSONObject().put("type", "image_url").put("image_url",
                            JSONObject().put("url", "data:$mime;base64,$encoded")))
                    }
                    mime.startsWith("video/") || name.endsWith(".mp4", true) ||
                        name.endsWith(".mov", true) || name.endsWith(".m4v", true) ||
                        name.endsWith(".3gp", true) || name.endsWith(".webm", true) -> {
                        val videoInfo = appendVideoKeyframes(context, uri, name, parts)
                        parts.put(JSONObject().put("type", "text").put("text", videoInfo))
                    }
                    mime.startsWith("audio/") || name.endsWith(".mp3", true) ||
                        name.endsWith(".m4a", true) || name.endsWith(".wav", true) ||
                        name.endsWith(".aac", true) || name.endsWith(".ogg", true) ||
                        name.endsWith(".opus", true) || name.endsWith(".flac", true) -> {
                        val transcript = transcribeAudio(context, config, uri, name, mime)
                        parts.put(JSONObject().put("type", "text").put(
                            "text", "متن استخراج‌شده از فایل صوتی $name:\\n$transcript"
                        ))
                    }
                    mime == "application/pdf" || name.endsWith(".pdf", true) -> {
                        val extracted = PdfAttachmentReader.extract(context, uri)
                        parts.put(JSONObject().put("type", "text")
                            .put("text", "متن استخراج‌شده از فایل PDF با نام $name:\n$extracted"))
                    }
                    mime.startsWith("text/") || name.endsWith(".txt", true) ||
                        name.endsWith(".md", true) || name.endsWith(".csv", true) ||
                        name.endsWith(".json", true) || name.endsWith(".xml", true) -> {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                            val data = readLimitedBytes(input, 512 * 1024)
                            if (data.size > 512 * 1024) {
                                throw IllegalStateException("حجم فایل متنی بیش از ۵۱۲ کیلوبایت است.")
                            }
                            data
                        } ?: throw IllegalStateException("خواندن فایل متنی ممکن نشد.")
                        val text = String(bytes, Charsets.UTF_8)
                        parts.put(JSONObject().put("type", "text")
                            .put("text", "محتوای فایل $name:\n$text"))
                    }
                    else -> throw IllegalStateException(
                        "این نوع فایل هنوز قابل پردازش نیست: $name. فعلاً تصویر، ویدیوی نمونه‌برداری‌شده، PDF و فایل متنی پشتیبانی می‌شوند."
                    )
                }
                payload.put(JSONObject().put("role", "user").put("content", parts))
            }
        }
        return try {
            request(config, payload, 1200)
        } catch (primaryError: Exception) {
            if (config.fallbackBaseUrl.isBlank() || config.fallbackApiKey.isBlank() || config.fallbackModel.isBlank()) {
                throw primaryError
            }
            try {
                "⚠️ سرویس اصلی پاسخ نداد؛ این پاسخ با سرویس پشتیبان تولید شد.\n\n" + request(
                    ProviderConfig(config.fallbackBaseUrl, config.fallbackApiKey, config.fallbackModel),
                    payload,
                    1200
                )
            } catch (fallbackError: Exception) {
                throw IllegalStateException(
                    "سرویس اصلی و پشتیبان هر دو ناموفق بودند. خطای اصلی: " +
                        (primaryError.message ?: "نامشخص") + "؛ خطای پشتیبان: " +
                        (fallbackError.message ?: "نامشخص")
                )
            }
        }
    }

    private fun transcribeAudio(
        context: Context,
        config: ProviderConfig,
        uri: Uri,
        fileName: String,
        mimeType: String
    ): String {
        val audioBytes = context.contentResolver.openInputStream(uri)?.use { input ->
            readLimitedBytes(input, 25 * 1024 * 1024)
        } ?: throw IllegalStateException("خواندن فایل صوتی ممکن نشد.")
        if (audioBytes.isEmpty()) throw IllegalStateException("فایل صوتی خالی است.")
        val safeName = fileName.replace("\\", "_").replace("\"", "_").replace("\r", "_").replace("\n", "_")
        val contentType = mimeType.takeIf { it.startsWith("audio/") } ?: "application/octet-stream"
        val boundary = "----AVSAudio" + java.util.UUID.randomUUID().toString().replace("-", "")
        val output = ByteArrayOutputStream()
        fun writeText(value: String) {
            output.write(value.toByteArray(Charsets.UTF_8))
        }
        writeText("--$boundary\\r\\n")
        writeText("Content-Disposition: form-data; name=\"model\"\\r\\n\\r\\n")
        writeText("whisper-1\\r\\n")
        writeText("--$boundary\\r\\n")
        writeText("Content-Disposition: form-data; name=\"file\"; filename=\"$safeName\"\\r\\n")
        writeText("Content-Type: $contentType\\r\\n\\r\\n")
        output.write(audioBytes)
        writeText("\\r\\n--$boundary--\\r\\n")
        val requestBody = output.toByteArray()

        fun send(target: ProviderConfig): String {
            if (target.apiKey.isBlank() || target.baseUrl.isBlank()) {
                throw IllegalStateException("تنظیمات سرویس‌دهنده صوتی کامل نیست.")
            }
            val connection = URL(target.baseUrl.trimEnd('/') + "/audio/transcriptions")
                .openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.connectTimeout = 20000
            connection.readTimeout = 180000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer " + target.apiKey)
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            try {
                connection.outputStream.use { it.write(requestBody) }
                val code = connection.responseCode
                val response = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code: " + response.take(500))
                }
                val transcript = JSONObject(response).optString("text")
                return transcript.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("سرویس رونویسی متن خالی برگرداند.")
            } finally {
                connection.disconnect()
            }
        }

        return try {
            send(config)
        } catch (primaryError: Exception) {
            if (config.fallbackBaseUrl.isBlank() || config.fallbackApiKey.isBlank()) {
                throw IllegalStateException(
                    "رونویسی صوت با سرویس اصلی ناموفق بود. این سرویس باید /audio/transcriptions را پشتیبانی کند: " +
                        (primaryError.message ?: "خطای نامشخص")
                )
            }
            try {
                send(ProviderConfig(config.fallbackBaseUrl, config.fallbackApiKey, "whisper-1"))
            } catch (fallbackError: Exception) {
                throw IllegalStateException(
                    "رونویسی صوت با سرویس اصلی و پشتیبان ناموفق بود. خطای اصلی: " +
                        (primaryError.message ?: "نامشخص") + "؛ خطای پشتیبان: " +
                        (fallbackError.message ?: "نامشخص")
                )
            }
        }
    }

    private fun request(config: ProviderConfig, messages: JSONArray, maxTokens: Int): String {
        if (config.apiKey.isBlank()) throw IllegalStateException("کلید API وارد نشده است.")
        if (config.baseUrl.isBlank() || config.model.isBlank()) throw IllegalStateException("آدرس یا نام مدل وارد نشده است.")
        val urlText = config.baseUrl.trimEnd('/') + "/chat/completions"
        val connection = URL(urlText).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 20000
        connection.readTimeout = 90000
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer " + config.apiKey)
        connection.setRequestProperty("Content-Type", "application/json")
        val body = JSONObject()
            .put("model", config.model)
            .put("messages", messages)
            .put("max_tokens", maxTokens)
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        connection.disconnect()
        if (code !in 200..299) {
            val detail = runCatching { JSONObject(response).optJSONObject("error")?.optString("message") }.getOrNull()
            throw IllegalStateException("HTTP $code: " + (detail?.takeIf { !it.isNullOrBlank() } ?: response.take(500)))
        }
        val content = JSONObject(response).optJSONArray("choices")
            ?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
        return content?.takeIf { it.isNotBlank() } ?: "پاسخ سرویس‌دهنده خالی بود."
    }
}

object ProviderStore {
    private const val PREFS = "avs_provider"
    private const val KEY_ALIAS = "avs_provider_key_v1"

    fun load(context: Context): ProviderConfig {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val encrypted = prefs.getString("api_key", null)
        return ProviderConfig(
            baseUrl = prefs.getString("base_url", "https://api.openai.com/v1") ?: "https://api.openai.com/v1",
            apiKey = encrypted?.let { decrypt(it) }.orEmpty(),
            model = prefs.getString("model", "gpt-4o-mini") ?: "gpt-4o-mini",
            fallbackBaseUrl = prefs.getString("fallback_base_url", "").orEmpty(),
            fallbackApiKey = prefs.getString("fallback_api_key", null)?.let { decrypt(it) }.orEmpty(),
            fallbackModel = prefs.getString("fallback_model", "").orEmpty()
        )
    }

    fun save(context: Context, config: ProviderConfig) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("base_url", config.baseUrl)
            .putString("api_key", if (config.apiKey.isBlank()) "" else encrypt(config.apiKey))
            .putString("model", config.model)
            .putString("fallback_base_url", config.fallbackBaseUrl)
            .putString("fallback_api_key", if (config.fallbackApiKey.isBlank()) "" else encrypt(config.fallbackApiKey))
            .putString("fallback_model", config.fallbackModel)
            .apply()
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        return runCatching {
            val parts = value.split(":", limit = 2)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
            String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrDefault("")
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
    }
}

private fun loadSessions(context: Context): List<ChatSession> = runCatching {
    val prefs = context.getSharedPreferences("studio_local", Context.MODE_PRIVATE)
    val raw = prefs.getString("sessions", null)
    if (raw == null) {
        val legacy = loadLegacyMessages(context)
        if (legacy.isEmpty()) emptyList() else listOf(ChatSession(
            java.util.UUID.randomUUID().toString(),
            legacy.firstOrNull { it.fromUser }?.text?.take(36) ?: "گفت‌وگوی قبلی",
            System.currentTimeMillis(), legacy
        ))
    } else {
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val messagesArray = item.optJSONArray("messages") ?: JSONArray()
                val messages = buildList {
                    for (j in 0 until messagesArray.length()) {
                        val m = messagesArray.getJSONObject(j)
                        add(ChatMessage(m.getLong("id"), m.getString("text"), m.getBoolean("user"),
                            m.optString("attachmentName").takeIf { it.isNotBlank() },
                            m.optString("attachmentUri").takeIf { it.isNotBlank() }))
                    }
                }
                add(ChatSession(item.getString("id"), item.optString("title", "گفت‌وگوی جدید"),
                    item.optLong("updatedAt", 0L), messages))
            }
        }
    }
}.getOrDefault(emptyList())

private fun loadLegacyMessages(context: Context): List<ChatMessage> = runCatching {
    val array = JSONArray(context.getSharedPreferences("studio_local", Context.MODE_PRIVATE)
        .getString("messages", "[]") ?: "[]")
    buildList {
        for (i in 0 until array.length()) {
            val m = array.getJSONObject(i)
            add(ChatMessage(m.getLong("id"), m.getString("text"), m.getBoolean("user"),
                m.optString("attachmentName").takeIf { it.isNotBlank() },
                m.optString("attachmentUri").takeIf { it.isNotBlank() }))
        }
    }
}.getOrDefault(emptyList())

private fun persistActiveSession(context: Context, sessions: MutableList<ChatSession>, activeId: String, messages: List<ChatMessage>) {
    val index = sessions.indexOfFirst { it.id == activeId }
    if (index < 0) return
    val generatedTitle = messages.firstOrNull { it.fromUser && it.attachmentName == null }?.text
        ?.replace(Regex("\\s+"), " ")?.trim()?.take(36)?.takeIf { it.isNotBlank() } ?: "گفت‌وگوی جدید"
    val existingTitle = sessions[index].title
    val title = if (existingTitle == "گفت‌وگوی جدید") generatedTitle else existingTitle
    sessions[index] = sessions[index].copy(title = title, updatedAt = System.currentTimeMillis(), messages = messages.toList())
    saveSessions(context, sessions)
}

private fun saveSessions(context: Context, sessions: List<ChatSession>) {
    val array = JSONArray()
    sessions.forEach { session ->
        val messageArray = JSONArray()
        session.messages.forEach { m ->
            messageArray.put(JSONObject().put("id", m.id).put("text", m.text).put("user", m.fromUser)
                .put("attachmentName", m.attachmentName).put("attachmentUri", m.attachmentUri))
        }
        array.put(JSONObject().put("id", session.id).put("title", session.title)
            .put("updatedAt", session.updatedAt).put("messages", messageArray))
    }
    context.getSharedPreferences("studio_local", Context.MODE_PRIVATE).edit()
        .putString("sessions", array.toString()).apply()
}

private fun loadProjects(context: Context): List<ProjectGroup> = runCatching {
    val raw = context.getSharedPreferences("studio_local", Context.MODE_PRIVATE)
        .getString("projects", "[]") ?: "[]"
    val array = JSONArray(raw)
    buildList {
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val ids = item.optJSONArray("chatIds") ?: JSONArray()
            add(ProjectGroup(item.getString("id"), item.getString("title"), item.optLong("createdAt", 0L),
                buildList { for (j in 0 until ids.length()) add(ids.getString(j)) }))
        }
    }
}.getOrDefault(emptyList())

private fun saveProjects(context: Context, projects: List<ProjectGroup>) {
    val array = JSONArray()
    projects.forEach { project ->
        val ids = JSONArray()
        project.chatIds.forEach { ids.put(it) }
        array.put(JSONObject().put("id", project.id).put("title", project.title)
            .put("createdAt", project.createdAt).put("chatIds", ids))
    }
    context.getSharedPreferences("studio_local", Context.MODE_PRIVATE).edit()
        .putString("projects", array.toString()).apply()
}
