package ru.golosdushi.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import android.content.pm.PackageManager
import android.Manifest
import android.os.Build
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val keyStore by lazy { ApiKeyStore(applicationContext) }
    private val geminiClient by lazy { GeminiClient() }
    private val actionExecutor by lazy { AgentActionExecutor(applicationContext) }
    private var textToSpeech: TextToSpeech? = null
    private val shizukuStatus = mutableStateOf("Проверяем Shizuku…")
    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, _ ->
        if (requestCode == SHIZUKU_REQUEST_CODE) refreshShizukuStatus()
    }

    private fun refreshShizukuStatus() {
        shizukuStatus.value = when {
            !Shizuku.pingBinder() -> "Shizuku не отвечает. Запусти службу в приложении Shizuku."
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED ->
                "Подключено: разрешение выдано (UID ${Shizuku.getUid()})."
            else -> "Сервер Shizuku работает. Нужно выдать разрешение MobileAgent."
        }
    }


    private fun runShizukuDiagnostics(): String {
        if (!Shizuku.pingBinder()) return "Shizuku не запущен. Запусти службу и повтори."
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return "Нет разрешения Shizuku для MobileAgent."
        return try {
            // Shizuku 13.1.5 marks newProcess private; invoke the library method reflectively.
            // Commands are fixed here and cannot be supplied by the user or AI.
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            method.isAccessible = true
            val process = method.invoke(
                null,
                arrayOf("sh", "-c", "getprop ro.product.model; getprop ro.product.manufacturer; getprop ro.build.version.release; getprop ro.build.version.sdk; id"),
                null,
                null
            ) as Process
            val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
            val error = process.errorStream.bufferedReader().use { it.readText() }.trim()
            val exitCode = process.waitFor()
            if (exitCode == 0 && output.isNotBlank()) {
                val parts = output.lines()
                "Модель: ${parts.getOrNull(0).orEmpty()}\nПроизводитель: ${parts.getOrNull(1).orEmpty()}\nAndroid: ${parts.getOrNull(2).orEmpty()}\nSDK: ${parts.getOrNull(3).orEmpty()}\nПрава процесса: ${parts.getOrNull(4).orEmpty()}"
            } else "Команда завершилась с кодом $exitCode. ${error.ifBlank { output }}"
        } catch (e: Exception) {
            "Ошибка Shizuku: ${e.localizedMessage ?: e.javaClass.simpleName}"
        }
    }

    private fun requestShizukuPermission() {
        if (!Shizuku.pingBinder()) {
            refreshShizukuStatus()
            return
        }
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            refreshShizukuStatus()
            return
        }
        Shizuku.requestPermission(SHIZUKU_REQUEST_CODE)
    }

    companion object {
        private const val SHIZUKU_REQUEST_CODE = 2402
        private const val JARVIS_PERMISSION_REQUEST = 2403
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        textToSpeech = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) textToSpeech?.language = Locale("ru", "RU")
        }
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        refreshShizukuStatus()
        setContent {
            AgentHome(
                shizukuStatus = shizukuStatus.value,
                onRefreshShizuku = { refreshShizukuStatus() },
                onRequestShizukuPermission = { requestShizukuPermission() },
                onRunShizukuDiagnostics = { runShizukuDiagnostics() },
                hasSavedKey = keyStore.read() != null,
                onSaveKey = { keyStore.save(it) },
                onClearKey = { keyStore.clear() },
                onAskGemini = { prompt ->
                    val key = keyStore.read() ?: error("Сначала сохрани API-ключ Gemini.")
                    geminiClient.ask(key, prompt) { name, args ->
                        actionExecutor.execute(name, args)
                    }
                },
                onRunCommand = { command -> runAgentCommand(command) },
                onStartJarvis = { startJarvisService() },
                onStopJarvis = { stopJarvisService() },
                onSpeak = { text ->
                    if (text.isNotBlank()) textToSpeech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "mobile-agent-answer")
                }
            )
        }
    }

    private fun startJarvisService() {
        val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = permissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), JARVIS_PERMISSION_REQUEST)
            return
        }
        val intent = Intent(this, JarvisService::class.java).setAction(JarvisService.ACTION_START)
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        } catch (e: Exception) {
            shizukuStatus.value = "Не удалось запустить Джарвис: ${e.localizedMessage}"
        }
    }

    private fun stopJarvisService() {
        stopService(Intent(this, JarvisService::class.java).setAction(JarvisService.ACTION_STOP))
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == JARVIS_PERMISSION_REQUEST && grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) startJarvisService()
    }

    override fun onResume() {
        super.onResume()
        refreshShizukuStatus()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        super.onDestroy()
    }

    private fun runAgentCommand(rawCommand: String): String {
        val command = rawCommand.trim()
        val lower = command.lowercase(Locale.ROOT)

        val youtubePrefixes = listOf("найди в ютубе ", "найди на ютубе ", "поищи в ютубе ", "поищи на ютубе ")
        val youtubePrefix = youtubePrefixes.firstOrNull { lower.startsWith(it) }
        if (youtubePrefix != null) {
            val query = command.drop(youtubePrefix.length).trim()
            if (query.isBlank()) return "Укажи, какое видео или музыку искать на YouTube."
            return actionExecutor.execute("search_youtube", JSONObject().put("query", query))
        }
        if (lower.startsWith("найди видео ") || lower.startsWith("найди музыку ")) {
            val query = command.substringAfter(" ", "").trim()
            if (query.isNotBlank()) return actionExecutor.execute("search_youtube", JSONObject().put("query", query))
        }

        val searchPrefixes = listOf("найди ", "поиск ", "ищи ")
        val searchPrefix = searchPrefixes.firstOrNull { lower.startsWith(it) }
        if (searchPrefix != null) {
            val query = command.drop(searchPrefix.length).trim()
            if (query.isBlank()) return "Напиши, что нужно найти."
            return actionExecutor.execute("search_web", JSONObject().put("query", query))
        }

        val launchPrefixes = listOf("запусти ", "открой приложение ", "запусти приложение ")
        val launchPrefix = launchPrefixes.firstOrNull { lower.startsWith(it) }
        if (launchPrefix != null) {
            val app = command.drop(launchPrefix.length).trim()
            if (app.isBlank()) return "Укажи название приложения."
            return actionExecutor.execute("launch_app", JSONObject().put("app_name", app))
        }

        if (lower.startsWith("открой ")) {
            val target = command.drop("открой ".length).trim()
            if (target.isBlank()) return "Укажи приложение или адрес сайта."
            if (!target.contains(".") && !target.contains("://")) {
                val result = actionExecutor.launchAppOrNull(target)
                if (result != null) return result
            }
            return actionExecutor.execute("open_website", JSONObject().put("url", target))
        }

        val volumeMatch = Regex("""(?:громкость|звук)(?:\s+на)?\s+(?:установи\s+)?(\d{1,3})""").find(lower)
            ?: Regex("""(?:установи|сделай|поставь)\s+(?:громкость|звук)\s+(?:на\s+)?(\d{1,3})""").find(lower)
        return when {
            lower == "device_info" || lower.contains("информация об устройстве") || lower.contains("характеристики телефона") ->
                actionExecutor.execute("device_info", JSONObject())
            lower == "list_apps" || lower.contains("список приложений") || lower.contains("какие приложения установлены") ->
                actionExecutor.execute("list_apps", JSONObject())
            volumeMatch != null ->
                actionExecutor.execute("set_volume", JSONObject().put("level", volumeMatch.groupValues[1].toIntOrNull() ?: -1))
            else -> "Команда не распознана локально. Для сложных поручений используй Gemini."
        }
    }
}

@androidx.compose.runtime.Composable
private fun AgentHome(
    shizukuStatus: String,
    onRefreshShizuku: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onRunShizukuDiagnostics: () -> String,
    hasSavedKey: Boolean,
    onSaveKey: (String) -> Unit,
    onClearKey: () -> Unit,
    onAskGemini: (String) -> String,
    onRunCommand: (String) -> String,
    onStartJarvis: () -> Unit,
    onStopJarvis: () -> Unit,
    onSpeak: (String) -> Unit
) {
    var apiKeyInput by remember { mutableStateOf("") }
    var keySaved by remember { mutableStateOf(hasSavedKey) }
    var prompt by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("Gemini подключён. Можно вводить поручения текстом или голосом.") }
    var busy by remember { mutableStateOf(false) }
    var diagnosticsBusy by remember { mutableStateOf(false) }
    var diagnosticsResult by remember { mutableStateOf("Результат проверки пока отсутствует.") }
    var command by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val log = remember { mutableStateListOf("MobileAgent 4.2.0: сведения об устройстве, список приложений, громкость и запуск приложений.") }

    fun addLog(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        log.add(0, "[$time] $message")
    }
    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                prompt = spoken
                addLog("Распознана голосовая команда: $spoken")
            }
        }
    }

    fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Скажите поручение для MobileAgent")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { speechLauncher.launch(intent) }
            .onFailure { answer = "Голосовой ввод недоступен: проверьте службу распознавания речи Google." }
    }

    val agentColors = darkColorScheme(
        primary = Color(0xFF70E1D1),
        onPrimary = Color(0xFF06211F),
        secondary = Color(0xFF9AB8FF),
        background = Color(0xFF0A1020),
        surface = Color(0xFF151F33),
        surfaceVariant = Color(0xFF202C43),
        onBackground = Color(0xFFEAF1FF),
        onSurface = Color(0xFFEAF1FF),
        onSurfaceVariant = Color(0xFFAAB8D0)
    )

    MaterialTheme(colorScheme = agentColors) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF172A3C))
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("MOBILE AGENT", style = MaterialTheme.typography.labelLarge, color = Color(0xFF70E1D1))
                        Text("Джарвис", style = MaterialTheme.typography.headlineLarge, color = Color.White)
                        Text("Голосовое управление • Gemini • Android", style = MaterialTheme.typography.bodyMedium, color = Color(0xFFB8C9DD))
                    }
                }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Системный доступ Shizuku", style = MaterialTheme.typography.titleMedium)
                        Text(shizukuStatus, style = MaterialTheme.typography.bodySmall)
                        Button(onClick = onRefreshShizuku, modifier = Modifier.fillMaxWidth()) {
                            Text("Проверить подключение")
                        }
                        Button(onClick = onRequestShizukuPermission, modifier = Modifier.fillMaxWidth()) {
                            Text("Разрешить доступ MobileAgent")
                        }
                        Button(
                            onClick = {
                                if (!diagnosticsBusy) {
                                    diagnosticsBusy = true
                                    diagnosticsResult = "Выполняется проверка…"
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            runCatching { onRunShizukuDiagnostics() }
                                                .getOrElse { "Ошибка проверки: " + (it.localizedMessage ?: it.javaClass.simpleName) }
                                        }
                                        diagnosticsResult = result
                                        diagnosticsBusy = false
                                        addLog("Диагностика Shizuku: " + result)
                                    }
                                }
                            },
                            enabled = !diagnosticsBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (diagnosticsBusy) "Проверка…" else "Проверить системный доступ") }
                        Text(diagnosticsResult, style = MaterialTheme.typography.bodySmall)
                        Text("Shizuku не даёт root. Доступ ограничен полномочиями ADB и разрешениями Android.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(
                    "Голосовой ввод распознаёт русскую речь, Gemini понимает поручение, а ответы озвучиваются системным голосом Android.",
                    style = MaterialTheme.typography.bodyMedium
                )

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Фоновый режим «Джарвис»", style = MaterialTheme.typography.titleMedium)
                        Text("После фразы «Джарвис» следующая команда автоматически отправляется в Gemini. Во время ожидания Android показывает постоянное уведомление и индикатор микрофона.", style = MaterialTheme.typography.bodySmall)
                        Button(onClick = onStartJarvis, modifier = Modifier.fillMaxWidth()) { Text("Включить Джарвис") }
                        Button(onClick = onStopJarvis, modifier = Modifier.fillMaxWidth()) { Text("Выключить прослушивание") }
                    }
                }

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Подключение Gemini", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (keySaved) "API-ключ сохранён на устройстве в зашифрованном виде."
                            else "Вставь API-ключ из Google AI Studio. Не публикуй его и не добавляй в GitHub.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = apiKeyInput,
                            onValueChange = { apiKeyInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("API-ключ Gemini") },
                            placeholder = { Text("Вставь ключ сюда") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true
                        )
                        Button(
                            onClick = {
                                if (apiKeyInput.isNotBlank()) {
                                    runCatching { onSaveKey(apiKeyInput) }
                                        .onSuccess {
                                            keySaved = true
                                            apiKeyInput = ""
                                            answer = "Ключ сохранён на этом устройстве."
                                            addLog("API-ключ Gemini сохранён локально.")
                                        }
                                        .onFailure {
                                            answer = "Не удалось сохранить ключ: ${it.localizedMessage}"
                                        }
                                }
                            },
                            enabled = apiKeyInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Сохранить ключ на телефоне") }
                        if (keySaved) {
                            Button(
                                onClick = {
                                    onClearKey()
                                    keySaved = false
                                    apiKeyInput = ""
                                    answer = "Ключ удалён с устройства."
                                    addLog("API-ключ Gemini удалён.")
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Удалить сохранённый ключ") }
                        }
                    }
                }

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Поручение агенту", style = MaterialTheme.typography.titleMedium)
                        Button(onClick = { startVoiceInput() }, modifier = Modifier.fillMaxWidth()) {
                            Text("🎙 Сказать поручение")
                        }
                        OutlinedTextField(
                            value = prompt,
                            onValueChange = { prompt = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Например: открой YouTube или найди новости") },
                            minLines = 2
                        )
                        Button(
                            onClick = {
                                val question = prompt.trim()
                                if (question.isNotBlank() && !busy) {
                                    busy = true
                                    val normalized = question.lowercase(Locale.ROOT)
                                    val localCommand = normalized.startsWith("найди ") ||
                                        normalized.startsWith("поиск ") || normalized.startsWith("ищи ") ||
                                        normalized.startsWith("запусти ") || normalized.startsWith("открой ") ||
                                        normalized.startsWith("открой приложение ") ||
                                        normalized.contains("информация об устройстве") ||
                                        normalized.contains("характеристики телефона") ||
                                        normalized.contains("список приложений") ||
                                        normalized.contains("какие приложения установлены") ||
                                        Regex("""(?:громкость|звук).*\d{1,3}""").containsMatchIn(normalized) ||
                                        Regex("""(?:установи|сделай|поставь).*?(?:громкость|звук).*?\d{1,3}""").containsMatchIn(normalized)
                                    if (localCommand) {
                                        answer = "Выполняю команду на телефоне…"
                                    } else {
                                        if (!keySaved) {
                                            answer = "Для сложных поручений сначала сохрани API-ключ Gemini."
                                            busy = false
                                            return@Button
                                        }
                                        answer = "Gemini анализирует поручение…"
                                    }
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            runCatching { if (localCommand) onRunCommand(question) else onAskGemini(question) }
                                                .getOrElse { "Ошибка: ${it.localizedMessage ?: "не удалось выполнить запрос"}" }
                                        }
                                        answer = result
                                        onSpeak(result)
                                        addLog(if (result.startsWith("Ошибка") || result.startsWith("Gemini не")) "Запрос завершился с ошибкой." else "Поручение обработано.")
                                        busy = false
                                    }
                                }
                            },
                            enabled = prompt.isNotBlank() && !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (busy) "Выполняю…" else "Выполнить поручение") }
                        Spacer(Modifier.height(8.dp))
                        Text(answer, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Быстрые команды", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = command,
                            onValueChange = { command = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Например: открой Telegram") },
                            minLines = 1
                        )
                        Button(
                            onClick = {
                                if (command.isNotBlank()) {
                                    addLog(onRunCommand(command))
                                    command = ""
                                }
                            },
                            enabled = command.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Выполнить команду") }
                    }
                }

                Text("Журнал действий", style = MaterialTheme.typography.titleMedium)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(log) { entry -> Text(entry, style = MaterialTheme.typography.bodySmall) }
                }
                Text("MOBILE AGENT  •  4.2.0", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
