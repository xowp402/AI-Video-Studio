package com.aivideostudio

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

private data class VideoHistoryItem(
    val uri: String,
    val title: String,
    val sceneCount: Int,
    val audioIncluded: Boolean,
    val createdAt: Long
)

@Composable
fun VideoGenerationScreen(context: Context, modifier: Modifier = Modifier) {
    val prefs = remember { context.getSharedPreferences("avs_video_engine", Context.MODE_PRIVATE) }
    var engineUrl by remember { mutableStateOf(prefs.getString("base_url", "http://10.0.2.2:8765") ?: "http://10.0.2.2:8765") }
    var engineToken by remember { mutableStateOf(EngineTokenStore.load(context)) }
    var prompt by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("آدرس موتور ویدیوساز را وارد کن. موتور باید روی رایانه یا سرور اجرا و از گوشی قابل دسترسی باشد.") }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    val history = remember {
        mutableStateListOf<VideoHistoryItem>().apply { addAll(loadVideoHistory(prefs)) }
    }
    val scope = rememberCoroutineScope()

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("ساخت ویدیو واقعی", style = MaterialTheme.typography.titleLarge)
        Text("موتور Python و FFmpeg سناریو را می‌سازد، صحنه‌ها را رندر می‌کند و فایل MP4 را به گوشی می‌فرستد.")
        OutlinedTextField(
            value = engineUrl,
            onValueChange = { engineUrl = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("آدرس موتور (Base URL)") },
            singleLine = true,
            enabled = !busy
        )
        OutlinedTextField(
            value = engineToken,
            onValueChange = { engineToken = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("توکن امنیتی موتور (در صورت فعال‌بودن روی سرور)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            enabled = !busy
        )
        Button(
            onClick = {
                scope.launch {
                    busy = true
                    status = "در حال بررسی سلامت موتور…"
                    try {
                        withContext(Dispatchers.IO) { checkEngine(engineUrl, engineToken) }
                        prefs.edit().putString("base_url", engineUrl.trim().trimEnd('/')).apply()
                        EngineTokenStore.save(context, engineToken)
                        status = "موتور در دسترس است."
                    } catch (e: Exception) {
                        status = "اتصال برقرار نشد: " + (e.message ?: "خطای نامشخص")
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy && engineUrl.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text("بررسی اتصال موتور") }

        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("توضیح ویدیوی موردنظر") },
            placeholder = { Text("مثلاً یک ویدیوی آموزشی فارسی درباره چرخه آب، با گویندگی و زیرنویس…") },
            minLines = 4,
            enabled = !busy
        )
        Button(
            onClick = {
                val base = engineUrl.trim().trimEnd('/')
                val idea = prompt.trim()
                scope.launch {
                    busy = true
                    progress = 0f
                    savedUri = null
                    status = "در حال ثبت درخواست ساخت ویدیو…"
                    try {
                        val savedProvider = ProviderStore.load(context)
                        val fallbackIsSafe = savedProvider.fallbackApiKey.isBlank() ||
                            savedProvider.fallbackBaseUrl.startsWith("https://", ignoreCase = true)
                        val canTransferProvider = savedProvider.apiKey.isNotBlank() &&
                            canSafelySendProviderConfig(base) &&
                            savedProvider.baseUrl.startsWith("https://", ignoreCase = true) &&
                            fallbackIsSafe
                        if (savedProvider.apiKey.isNotBlank() && !canTransferProvider) {
                            status = "برای امنیت، تنظیمات API فقط وقتی به موتور فرستاده می‌شوند که نشانی موتور محلی/HTTPS و نشانی سرویس‌دهنده HTTPS باشد؛ در غیر این صورت موتور از تنظیمات محیطی خودش استفاده می‌کند."
                        }
                        val providerForEngine = if (canTransferProvider) savedProvider else null
                        val jobId = withContext(Dispatchers.IO) { submitGeneration(base, idea, providerForEngine, engineToken) }
                        var finished: JSONObject? = null
                        var attempts = 0
                        while (finished == null && attempts < 900) {
                            delay(2000)
                            val job = withContext(Dispatchers.IO) { readJob(base, jobId, engineToken) }
                            progress = (job.optInt("progress", 0).coerceIn(0, 100) / 100f)
                            status = "${job.optString("message", "در حال پردازش")} — ${(progress * 100).toInt()}٪"
                            when (job.optString("status")) {
                                "completed" -> finished = job
                                "failed" -> throw IllegalStateException(job.optString("error", "ساخت ویدیو ناموفق بود"))
                            }
                            attempts++
                        }
                        val result = finished ?: throw IllegalStateException("زمان انتظار برای ساخت ویدیو بیش از حد شد. شناسه کار: $jobId")
                        status = "ویدیو آماده شد؛ در حال دریافت فایل MP4…"
                        val saved = withContext(Dispatchers.IO) { downloadAndSave(context, base, result, engineToken) }
                        savedUri = saved.uri
                        history.add(0, VideoHistoryItem(
                            uri = saved.uri.toString(),
                            title = saved.title,
                            sceneCount = saved.sceneCount,
                            audioIncluded = saved.audioIncluded,
                            createdAt = System.currentTimeMillis()
                        ))
                        while (history.size > 10) history.removeAt(history.lastIndex)
                        saveVideoHistory(prefs, history)
                        progress = 1f
                        val voice = if (saved.audioIncluded) "همراه گویندگی" else "بدون گویندگی"
                        status = "ویدیوی «${saved.title}» با ${saved.sceneCount} صحنه، $voice ساخته و ذخیره شد."
                    } catch (e: Exception) {
                        status = "ساخت ویدیو ناموفق بود: " + (e.message ?: "خطای نامشخص")
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy && prompt.trim().length >= 5 && engineUrl.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "در حال ساخت…" else "ساخت و ذخیره ویدیو") }

        if (busy) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        Text(status, color = MaterialTheme.colorScheme.secondary)
        savedUri?.let { uri ->
            Text("فایل ذخیره‌شده: $uri", style = MaterialTheme.typography.bodySmall)
            Button(
                onClick = {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "video/mp4")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(intent)
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("پخش ویدیوی ساخته‌شده") }
        }
        if (history.isNotEmpty()) {
            Text("ویدیوهای اخیر", style = MaterialTheme.typography.titleMedium)
            history.forEach { item ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(item.title, style = MaterialTheme.typography.bodyMedium)
                    Text("${item.sceneCount} صحنه • " + if (item.audioIncluded) "دارای گویندگی" else "بدون گویندگی",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(
                        onClick = { playVideo(context, Uri.parse(item.uri)) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("پخش این ویدیو") }
                }
            }
        }
        Text("توجه: موتور فعلاً روی رایانه یا سرور جداگانه اجرا می‌شود و تولید کاملاً آفلاین روی گوشی هنوز فعال نیست. تنظیم API موتور نیز باید روی سرور انجام شود.", style = MaterialTheme.typography.bodySmall)
    }
}

private fun checkEngine(baseUrl: String, engineToken: String) {
    val connection = URL(baseUrl.trimEnd('/') + "/health").openConnection() as HttpURLConnection
    connection.connectTimeout = 10000
    connection.readTimeout = 10000
    if (engineToken.isNotBlank()) connection.setRequestProperty("X-AVS-Engine-Token", engineToken)
    try {
        val code = connection.responseCode
        val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299 || JSONObject(body).optString("status") != "ok") {
            throw IllegalStateException("HTTP $code: $body")
        }
    } finally {
        connection.disconnect()
    }
}

private data class VideoSaveResult(
    val uri: Uri,
    val title: String,
    val sceneCount: Int,
    val audioIncluded: Boolean
)

private fun canSafelySendProviderConfig(baseUrl: String): Boolean {
    val parsed = runCatching { URI(baseUrl) }.getOrNull() ?: return false
    val scheme = parsed.scheme?.lowercase().orEmpty()
    val host = parsed.host?.lowercase().orEmpty()
    return scheme == "https" || (scheme == "http" && host in setOf("localhost", "127.0.0.1", "10.0.2.2", "::1"))
}

private fun submitGeneration(baseUrl: String, prompt: String, provider: ProviderConfig?, engineToken: String): String {
    val request = URL(baseUrl + "/v1/generate").openConnection() as HttpURLConnection
    request.requestMethod = "POST"
    request.connectTimeout = 20000
    request.readTimeout = 30000
    request.doOutput = true
    request.setRequestProperty("Content-Type", "application/json; charset=utf-8")
    if (engineToken.isNotBlank()) request.setRequestProperty("X-AVS-Engine-Token", engineToken)
    val payload = JSONObject().put("prompt", prompt).put("qa_passes", 1)
    provider?.let { config ->
        payload.put("provider_base_url", config.baseUrl)
            .put("provider_api_key", config.apiKey)
            .put("provider_model", config.model)
        if (config.fallbackApiKey.isNotBlank()) {
            payload.put("fallback_base_url", config.fallbackBaseUrl)
                .put("fallback_api_key", config.fallbackApiKey)
                .put("fallback_model", config.fallbackModel)
        }
    }
    request.outputStream.use {
        it.write(payload.toString().toByteArray(Charsets.UTF_8))
    }
    val code = request.responseCode
    val response = (if (code in 200..299) request.inputStream else request.errorStream)
        ?.bufferedReader()?.use { it.readText() }.orEmpty()
    request.disconnect()
    if (code !in 200..299) throw IllegalStateException("HTTP $code: $response")
    return JSONObject(response).optString("job_id").takeIf { it.isNotBlank() }
        ?: throw IllegalStateException("سرور شناسه کار را برنگرداند.")
}

private fun readJob(baseUrl: String, jobId: String, engineToken: String): JSONObject {
    val connection = URL("$baseUrl/v1/jobs/$jobId").openConnection() as HttpURLConnection
    connection.connectTimeout = 15000
    connection.readTimeout = 20000
    if (engineToken.isNotBlank()) connection.setRequestProperty("X-AVS-Engine-Token", engineToken)
    try {
        val code = connection.responseCode
        val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IllegalStateException("دریافت وضعیت کار ناموفق بود: HTTP $code $body")
        return JSONObject(body)
    } finally {
        connection.disconnect()
    }
}

private fun downloadAndSave(context: Context, baseUrl: String, result: JSONObject, engineToken: String): VideoSaveResult {
    val videoPath = result.optString("video_url")
    if (videoPath.isBlank()) throw IllegalStateException("پاسخ موتور نشانی فایل ویدیو ندارد.")
    val videoUrl = if (videoPath.startsWith("http://") || videoPath.startsWith("https://")) {
        videoPath
    } else {
        baseUrl + "/" + videoPath.trimStart('/')
    }
    val download = URL(videoUrl).openConnection() as HttpURLConnection
    download.connectTimeout = 20000
    download.readTimeout = 180000
    if (engineToken.isNotBlank()) download.setRequestProperty("X-AVS-Engine-Token", engineToken)
    val downloadCode = download.responseCode
    if (downloadCode !in 200..299) {
        val detail = download.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        download.disconnect()
        throw IllegalStateException("دریافت MP4 ناموفق بود: HTTP $downloadCode $detail")
    }

    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, "AI-Video-Studio-${System.currentTimeMillis()}.mp4")
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/AI Video Studio")
        put(MediaStore.Video.Media.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val outputUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        ?: throw IllegalStateException("امکان ایجاد فایل در حافظه گوشی وجود ندارد.")
    try {
        val output = resolver.openOutputStream(outputUri)
            ?: throw IllegalStateException("امکان نوشتن فایل ویدیو وجود ندارد.")
        download.inputStream.use { input -> output.use { input.copyTo(it) } }
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(outputUri, values, null, null)
        return VideoSaveResult(
            outputUri,
            result.optString("title", "ویدیوی جدید"),
            result.optInt("scene_count", 0),
            result.optBoolean("audio_included", false)
        )
    } catch (e: Exception) {
        resolver.delete(outputUri, null, null)
        throw e
    } finally {
        download.disconnect()
    }
}


private fun playVideo(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "video/mp4")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(intent)
}

private fun loadVideoHistory(prefs: android.content.SharedPreferences): List<VideoHistoryItem> {
    return runCatching {
        val array = JSONArray(prefs.getString("history", "[]") ?: "[]")
        buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                add(VideoHistoryItem(
                    uri = item.getString("uri"),
                    title = item.optString("title", "ویدیوی ذخیره‌شده"),
                    sceneCount = item.optInt("sceneCount", 0),
                    audioIncluded = item.optBoolean("audioIncluded", false),
                    createdAt = item.optLong("createdAt", 0L)
                ))
            }
        }
    }.getOrDefault(emptyList())
}

private fun saveVideoHistory(
    prefs: android.content.SharedPreferences,
    history: List<VideoHistoryItem>
) {
    val array = JSONArray()
    history.forEach { item ->
        array.put(JSONObject()
            .put("uri", item.uri)
            .put("title", item.title)
            .put("sceneCount", item.sceneCount)
            .put("audioIncluded", item.audioIncluded)
            .put("createdAt", item.createdAt))
    }
    prefs.edit().putString("history", array.toString()).apply()
}
