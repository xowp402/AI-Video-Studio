package com.aivideostudio

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Send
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
import androidx.compose.material3.rememberDrawerState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.launch

private const val CHAT_PAGE = "گفت‌وگوی جدید"

data class ChatMessage(
    val id: Long,
    val text: String,
    val fromUser: Boolean,
    val attachmentName: String? = null,
    val attachmentUri: String? = null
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioApp(context: Context) {
    val messages = remember {
        mutableStateListOf<ChatMessage>().apply { addAll(loadMessages(context)) }
    }
    var draft by rememberSaveable { mutableStateOf("") }
    var selectedPage by rememberSaveable { mutableStateOf(CHAT_PAGE) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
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
            messages.add(
                ChatMessage(
                    id = System.currentTimeMillis(),
                    text = "فایل مرجع انتخاب شد.",
                    fromUser = true,
                    attachmentName = name,
                    attachmentUri = uri.toString()
                )
            )
            saveMessages(context, messages)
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
                    Text(
                        "AI VIDEO STUDIO",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "فضای تولید محتوای هوشمند",
                        color = Color(0xFFAAAAB8),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.size(18.dp))
                    NavigationDrawerItem(
                        label = { Text(CHAT_PAGE) },
                        selected = selectedPage == CHAT_PAGE,
                        onClick = {
                            messages.clear()
                            saveMessages(context, messages)
                            selectedPage = CHAT_PAGE
                            scope.launch { drawerState.close() }
                        },
                        icon = { Icon(Icons.Default.Add, contentDescription = null) }
                    )
                    Divider(Modifier.padding(vertical = 12.dp), color = Color(0xFF343642))
                    listOf(
                        "مرکز هوش مصنوعی",
                        "کتابخانه مهارت‌ها و پروتکل‌ها",
                        "سناریو و صحنه‌ها",
                        "استودیوی صدا",
                        "تدوین و خروجی",
                        "پروژه‌های من",
                        "فایل‌ها و رسانه‌ها",
                        "تنظیمات"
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
                    title = {
                        Text(if (selectedPage == CHAT_PAGE) "AI Video Studio" else selectedPage)
                    },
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF191B23))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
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
                            shape = RoundedCornerShape(24.dp)
                        )
                        IconButton(
                            onClick = {
                                val clean = draft.trim()
                                if (clean.isNotEmpty()) {
                                    messages.add(
                                        ChatMessage(
                                            id = System.currentTimeMillis(),
                                            text = clean,
                                            fromUser = true
                                        )
                                    )
                                    saveMessages(context, messages)
                                    draft = ""
                                }
                            },
                            enabled = draft.isNotBlank()
                        ) {
                            Icon(
                                Icons.Default.Send,
                                contentDescription = "ارسال",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        ) { padding ->
            if (selectedPage == CHAT_PAGE) {
                ChatContent(messages, Modifier.padding(padding))
            } else {
                FeaturePlaceholder(selectedPage, Modifier.padding(padding))
            }
        }
    }
}

@Composable
private fun ChatContent(messages: List<ChatMessage>, modifier: Modifier = Modifier) {
    if (messages.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .size(58.dp)
                        .background(Color(0xFF29243F), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("AI", color = Color(0xFFC9BEFF), fontWeight = FontWeight.Bold)
                }
                Text(
                    "چه ویدیویی بسازیم؟",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "ایده‌ات را بنویس یا یک فایل مرجع اضافه کن.",
                    color = Color(0xFFAAAAB8)
                )
            }
        }
    } else {
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp),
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
                            message.attachmentName?.let { name ->
                                Spacer(Modifier.size(6.dp))
                                Text(
                                    "پیوست: $name",
                                    color = Color(0xFFC9BEFF),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturePlaceholder(title: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "این بخش در نقشه راه توسعه قرار دارد و هنوز به سرویس عملیاتی متصل نشده است.",
                color = Color(0xFFAAAAB8)
            )
        }
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
        } else null
    }
}

private fun loadMessages(context: Context): List<ChatMessage> {
    return runCatching {
        val raw = context.getSharedPreferences("studio_local", Context.MODE_PRIVATE)
            .getString("messages", "[]") ?: "[]"
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                add(
                    ChatMessage(
                        id = item.getLong("id"),
                        text = item.getString("text"),
                        fromUser = item.getBoolean("user"),
                        attachmentName = item.optString("attachmentName").takeIf { it.isNotBlank() },
                        attachmentUri = item.optString("attachmentUri").takeIf { it.isNotBlank() }
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}

private fun saveMessages(context: Context, messages: List<ChatMessage>) {
    val array = JSONArray()
    messages.forEach { message ->
        array.put(
            JSONObject()
                .put("id", message.id)
                .put("text", message.text)
                .put("user", message.fromUser)
                .put("attachmentName", message.attachmentName)
                .put("attachmentUri", message.attachmentUri)
        )
    }
    context.getSharedPreferences("studio_local", Context.MODE_PRIVATE)
        .edit()
        .putString("messages", array.toString())
        .apply()
}
