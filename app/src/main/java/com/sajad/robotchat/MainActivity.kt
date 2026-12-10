package com.sajad.robotchat

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private val Bg = Color(0xFF0E151B)
private val Panel = Color(0xFF17232B)
private val Panel2 = Color(0xFF202D35)
private val Teal = Color(0xFF27D7C2)
private val TextMain = Color(0xFFEAF3F5)
private val TextMuted = Color(0xFF9BAEB5)
private val UserBubble = Color(0xFF145D59)
private val BotBubble = Color(0xFF1B2931)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                ParsNextAgentApp(applicationContext)
            }
        }
    }
}

private data class ChatItem(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val pending: Boolean = false
)

private data class DeviceStatus(
    val state: String,
    val answer: String,
    val error: String,
    val busy: Boolean,
    val audioStarted: Boolean,
    val audioProgressMs: Long,
    val audioDurationMs: Long
)

private object RobotApi {
    private fun baseUrl(host: String): String {
        var clean = host.trim().trimEnd('/')
        if (clean.isBlank()) throw IllegalArgumentException("آدرس ESP32 را وارد کن")
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) clean = "http://$clean"
        return clean
    }

    private fun request(
        host: String,
        token: String,
        path: String,
        method: String = "GET",
        body: String? = null
    ): JSONObject {
        val connection = (URL(baseUrl(host) + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5000
            readTimeout = 20000
            setRequestProperty("Accept", "application/json")
            if (token.isNotBlank()) setRequestProperty("X-Device-Token", token)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val content = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = try { JSONObject(content) } catch (_: Exception) { JSONObject() }
            if (code !in 200..299) {
                val message = json.optString("error").ifBlank { "HTTP $code" }
                throw IllegalStateException(message)
            }
            return json
        } finally {
            connection.disconnect()
        }
    }

    fun health(host: String, token: String): JSONObject = request(host, token, "/api/health")

    fun enqueue(host: String, token: String, message: String): Long {
        val json = JSONObject().put("message", message)
        return request(host, token, "/api/chat", "POST", json.toString()).getLong("id")
    }

    fun status(host: String, token: String, id: Long): DeviceStatus {
        val encoded = URLEncoder.encode(id.toString(), "UTF-8")
        val json = request(host, token, "/api/status?id=$encoded")
        return DeviceStatus(
            state = json.optString("state", "unknown"),
            answer = json.optString("answer", ""),
            error = json.optString("error", ""),
            busy = json.optBoolean("busy", false),
            audioStarted = json.optBoolean("audio_started", false),
            audioProgressMs = json.optLong("audio_progress_ms", 0L),
            audioDurationMs = json.optLong("audio_duration_ms", 0L)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ParsNextAgentApp(context: Context) {
    val prefs = remember { context.getSharedPreferences("parsnext_agent_settings", Context.MODE_PRIVATE) }
    var host by rememberSaveable { mutableStateOf(prefs.getString("host", "") ?: "") }
    var token by rememberSaveable { mutableStateOf(prefs.getString("token", "") ?: "") }
    var input by rememberSaveable { mutableStateOf("") }
    var busy by rememberSaveable { mutableStateOf(false) }
    var online by rememberSaveable { mutableStateOf(false) }
    var connectionLabel by rememberSaveable { mutableStateOf("آدرس ربات را تنظیم کن") }
    var showSettings by remember { mutableStateOf(host.isBlank()) }
    var testingConnection by remember { mutableStateOf(false) }
    val messages = remember {
        mutableStateListOf(
            ChatItem(1, false, "سلام! من ParsNext Agent هستم؛ یک ربات هوش مصنوعی نمایشگاهی. پیامت را بنویس؛ نمایش متن پاسخ هم‌زمان با شروع پخش صدا در بلندگوی ربات آغاز می‌شود.")
        )
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(messages.size, messages.lastOrNull()?.text) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    LaunchedEffect(Unit) {
        if (host.isNotBlank()) {
            try {
                val health = withContext(Dispatchers.IO) { RobotApi.health(host, token) }
                online = health.optBoolean("connected", true) && health.optBoolean("speaker_ready", true)
                connectionLabel = if (online) "ربات متصل · ${health.optString("ip", "")}" else "ربات پاسخ داد اما آماده نیست"
            } catch (_: Exception) {
                online = false
                connectionLabel = "ربات در دسترس نیست · تنظیمات اتصال را بررسی کن"
            }
        }
    }

    MaterialTheme {
        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding(),
            contentWindowInsets = WindowInsets.navigationBars,
            containerColor = Bg,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("PARSNEXT AGENT", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text("دستیار هوشمند نمایشگاهی", color = TextMuted, fontSize = 11.sp)
                        }
                    },
                    actions = {
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "تنظیمات اتصال", tint = Teal)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg)
                )
            },
            bottomBar = {
                Column(
                    modifier = Modifier.fillMaxWidth().background(Bg).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Box(Modifier.size(8.dp).background(if (online) Teal else Color(0xFFE3A64B), CircleShape))
                        Text(connectionLabel, color = TextMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        if (busy) Text("ParsNext Agent در حال پاسخ…", color = Teal, fontSize = 11.sp)
                    }
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("پیامت را اینجا بنویس…", color = TextMuted) },
                            enabled = !busy,
                            minLines = 1,
                            maxLines = 4,
                            shape = RoundedCornerShape(22.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextMain,
                                unfocusedTextColor = TextMain,
                                focusedBorderColor = Teal,
                                unfocusedBorderColor = Panel2,
                                cursorColor = Teal,
                                focusedContainerColor = Panel,
                                unfocusedContainerColor = Panel
                            ),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Send
                            ),
                            keyboardActions = KeyboardActions(onSend = {
                                if (!busy && input.isNotBlank()) {
                                    val message = input.trim(); input = ""
                                    submitMessage(message, host, token, messages, scope) { busy = it; connectionLabel = if (it) "در حال ارتباط با ربات…" else if (online) "ربات آماده است" else "اتصال برقرار نیست" }
                                }
                            })
                        )
                        IconButton(
                            onClick = {
                                val message = input.trim()
                                if (message.isNotEmpty() && !busy) {
                                    input = ""
                                    submitMessage(message, host, token, messages, scope) { busy = it; connectionLabel = if (it) "در حال ارتباط با ربات…" else if (online) "ربات آماده است" else "اتصال برقرار نیست" }
                                }
                            },
                            enabled = input.isNotBlank() && !busy,
                            modifier = Modifier.size(52.dp).background(if (input.isNotBlank() && !busy) Teal else Panel2, CircleShape)
                        ) {
                            if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Teal, strokeWidth = 2.dp)
                            else Icon(Icons.Default.Send, contentDescription = "ارسال", tint = if (input.isNotBlank()) Color(0xFF08201E) else TextMuted)
                        }
                    }
                    Text("متن پاسخ هم‌زمان با شروع پخش صدا روی ربات نمایش داده می‌شود", color = TextMuted, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                Divider(color = Panel2)
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().weight(1f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(messages, key = { it.id }) { item -> ChatBubble(item) }
                }
            }
        }

        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                containerColor = Panel,
                title = { Text("اتصال به ربات ESP32", color = TextMain, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("گوشی و ربات باید به یک Wi-Fi متصل باشند. IP را از Serial Monitor برد ESP32 وارد کن.", color = TextMuted, fontSize = 12.sp)
                        OutlinedTextField(
                            value = host,
                            onValueChange = { host = it },
                            label = { Text("IP یا آدرس ربات") },
                            placeholder = { Text("مثلاً 192.168.1.50") },
                            singleLine = true,
                            colors = settingsFieldColors()
                        )
                        OutlinedTextField(
                            value = token,
                            onValueChange = { token = it },
                            label = { Text("Device Token (اختیاری)") },
                            singleLine = true,
                            colors = settingsFieldColors()
                        )
                        if (testingConnection) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(Modifier.size(17.dp), color = Teal, strokeWidth = 2.dp)
                                Text(connectionLabel, color = TextMuted, fontSize = 12.sp)
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            prefs.edit().putString("host", host).putString("token", token).apply()
                            testingConnection = true
                            connectionLabel = "در حال بررسی اتصال…"
                            scope.launch {
                                try {
                                    val health = withContext(Dispatchers.IO) { RobotApi.health(host, token) }
                                    online = health.optBoolean("connected", true) && health.optBoolean("speaker_ready", true)
                                    connectionLabel = if (online) "ربات متصل · ${health.optString("ip", "")}" else "ربات پاسخ داد اما آماده نیست"
                                    showSettings = false
                                } catch (e: Exception) {
                                    online = false
                                    connectionLabel = "اتصال ناموفق: ${e.message ?: "خطای شبکه"}"
                                } finally { testingConnection = false }
                            }
                        },
                        enabled = !testingConnection && host.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = Teal, contentColor = Color(0xFF08201E))
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("ذخیره و تست اتصال")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSettings = false }) {
                        Icon(Icons.Default.Close, contentDescription = null, tint = TextMuted)
                        Text("بستن", color = TextMuted)
                    }
                }
            )
        }
    }
}

@Composable
private fun settingsFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextMain,
    unfocusedTextColor = TextMain,
    focusedBorderColor = Teal,
    unfocusedBorderColor = Panel2,
    focusedLabelColor = Teal,
    unfocusedLabelColor = TextMuted,
    cursorColor = Teal
)

@Composable
private fun ChatBubble(item: ChatItem) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (item.isUser) Arrangement.Start else Arrangement.End
    ) {
        Surface(
            color = if (item.isUser) UserBubble else BotBubble,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (item.isUser) 18.dp else 5.dp,
                bottomEnd = if (item.isUser) 5.dp else 18.dp
            ),
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                Text(if (item.isUser) "شما" else "ParsNext Agent", color = if (item.isUser) Color(0xFFB9FFF5) else Teal, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                if (item.pending) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        CircularProgressIndicator(Modifier.size(15.dp), color = Teal, strokeWidth = 2.dp)
                        Text(item.text, color = TextMuted, fontSize = 14.sp)
                    }
                } else {
                    Text(item.text, color = TextMain, fontSize = 14.sp, lineHeight = 23.sp)
                }
            }
        }
    }
}

private fun codePointPrefix(value: String, codePoints: Int): String {
    val count = value.codePointCount(0, value.length)
    val safeCount = codePoints.coerceIn(0, count)
    return value.substring(0, value.offsetByCodePoints(0, safeCount))
}

private fun submitMessage(
    text: String,
    host: String,
    token: String,
    messages: MutableList<ChatItem>,
    scope: kotlinx.coroutines.CoroutineScope,
    onBusyChange: (Boolean) -> Unit
) {
    val userId = System.nanoTime()
    val answerId = userId + 1
    messages.add(ChatItem(userId, true, text))
    messages.add(ChatItem(answerId, false, "در انتظار شروع صدای ربات…", pending = true))
    onBusyChange(true)
    scope.launch {
        try {
            val jobId = withContext(Dispatchers.IO) { RobotApi.enqueue(host, token, text) }
            var finalState = "unknown"
            var sourceAnswer = ""
            var audioStartWallClock = 0L
            var lastVisibleCodePoints = 0
            val start = System.currentTimeMillis()

            while (System.currentTimeMillis() - start < 180_000L) {
                val status = withContext(Dispatchers.IO) { RobotApi.status(host, token, jobId) }
                finalState = status.state

                if (status.audioStarted && status.answer.isNotBlank()) {
                    if (sourceAnswer.isBlank()) {
                        sourceAnswer = status.answer
                        audioStartWallClock = System.currentTimeMillis()
                    }
                    val totalCodePoints = sourceAnswer.codePointCount(0, sourceAnswer.length)
                    val estimatedDuration = if (status.audioDurationMs > 0L) {
                        status.audioDurationMs
                    } else {
                        // Temporary fallback until the streamed WAV length is known.
                        (totalCodePoints * 42L).coerceAtLeast(900L)
                    }
                    val progress = if (status.audioDurationMs > 0L) {
                        status.audioProgressMs.coerceAtMost(status.audioDurationMs)
                    } else {
                        (System.currentTimeMillis() - audioStartWallClock).coerceAtMost(estimatedDuration)
                    }
                    val progressChars = ((totalCodePoints.toDouble() * progress.toDouble()) /
                        estimatedDuration.toDouble()).toInt().coerceIn(0, totalCodePoints)
                    lastVisibleCodePoints = maxOf(lastVisibleCodePoints, progressChars)
                    val visibleText = codePointPrefix(sourceAnswer, lastVisibleCodePoints)
                    val index = messages.indexOfFirst { it.id == answerId }
                    if (index >= 0) messages[index] = ChatItem(answerId, false, visibleText)
                }

                if (status.state == "done" || status.state == "error") {
                    val finalText = when {
                        sourceAnswer.isNotBlank() -> sourceAnswer
                        status.answer.isNotBlank() -> status.answer
                        status.error.isNotBlank() -> "پاسخ ربات آماده نشد: ${status.error}"
                        else -> "پاسخی از ربات دریافت نشد."
                    }
                    val withNotice = if (!status.audioStarted && status.answer.isNotBlank()) {
                        "$finalText\n\n(متن آماده شد، اما پخش صدا شروع نشد.)"
                    } else if (status.error.isNotBlank() && status.answer.isNotBlank()) {
                        "$finalText\n\n(پخش صدا با خطا متوقف شد.)"
                    } else finalText
                    val index = messages.indexOfFirst { it.id == answerId }
                    if (index >= 0) messages[index] = ChatItem(answerId, false, withNotice)
                    break
                }
                delay(if (status.audioStarted) 130 else 280)
            }

            if (finalState != "done" && finalState != "error") {
                val index = messages.indexOfFirst { it.id == answerId }
                if (index >= 0) messages[index] = ChatItem(
                    answerId, false,
                    sourceAnswer.ifBlank { "مهلت انتظار تمام شد. وضعیت ربات را بررسی کن." }
                )
            }
        } catch (e: Exception) {
            val index = messages.indexOfFirst { it.id == answerId }
            if (index >= 0) messages[index] = ChatItem(answerId, false, "اتصال به ربات ناموفق بود: ${e.message ?: "خطای ناشناخته"}")
        } finally {
            onBusyChange(false)
        }
    }
}
