package ru.golosdushi.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val keyStore by lazy { ApiKeyStore(applicationContext) }
    private val geminiClient by lazy { GeminiClient() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AgentHome(
                hasSavedKey = keyStore.read() != null,
                onSaveKey = { keyStore.save(it) },
                onClearKey = { keyStore.clear() },
                onAskGemini = { prompt ->
                    val key = keyStore.read() ?: error("Сначала сохрани API-ключ Gemini.")
                    geminiClient.ask(key, prompt)
                },
                onRunCommand = { command -> runAgentCommand(command) }
            )
        }
    }

    private fun openUrl(url: String): String {
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            "Открываю: $url"
        } catch (_: ActivityNotFoundException) {
            "Не найдено приложение для открытия ссылок."
        } catch (e: Exception) {
            "Не удалось открыть ссылку: ${e.localizedMessage ?: "неизвестная ошибка"}"
        }
    }

    private fun runAgentCommand(rawCommand: String): String {
        val command = rawCommand.trim()
        val lower = command.lowercase(Locale.ROOT)

        val searchPrefixes = listOf("найди ", "поиск ", "ищи ")
        val searchPrefix = searchPrefixes.firstOrNull { lower.startsWith(it) }
        if (searchPrefix != null) {
            val query = command.drop(searchPrefix.length).trim()
            if (query.isBlank()) return "Напиши, что нужно найти."
            return openUrl("https://www.google.com/search?q=" + Uri.encode(query))
        }

        val openPrefixes = listOf("открой ", "открыть ", "перейди ", "перейти ")
        val openPrefix = openPrefixes.firstOrNull { lower.startsWith(it) }
        if (openPrefix != null) {
            var target = command.drop(openPrefix.length).trim()
            if (target.isBlank()) return "Укажи адрес сайта, например: открой wikipedia.org"
            if (!target.contains("://")) target = "https://$target"
            val uri = runCatching { Uri.parse(target) }.getOrNull()
            if (uri == null || uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) {
                return "Пока поддерживаются только обычные веб-ссылки http и https."
            }
            return openUrl(uri.toString())
        }

        return "Пока доступны команды «найди запрос» и «открой сайт.ru». Для диалога с ИИ используй поле Gemini."
    }
}

@androidx.compose.runtime.Composable
private fun AgentHome(
    hasSavedKey: Boolean,
    onSaveKey: (String) -> Unit,
    onClearKey: () -> Unit,
    onAskGemini: (String) -> String,
    onRunCommand: (String) -> String
) {
    var apiKeyInput by remember { mutableStateOf("") }
    var keySaved by remember { mutableStateOf(hasSavedKey) }
    var prompt by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("Gemini пока не подключён.") }
    var busy by remember { mutableStateOf(false) }
    var command by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val log = remember { mutableStateListOf("MobileAgent 1.0.5: подготовлено подключение Gemini. Служба Accessibility удалена.") }

    fun addLog(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        log.add(0, "[$time] $message")
    }

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("МОЙ АГЕНТ", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "ИИ-мозг Gemini и исполнительные функции телефона будут подключаться поэтапно.",
                    style = MaterialTheme.typography.bodyMedium
                )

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
                        Text("Спросить Gemini", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = prompt,
                            onValueChange = { prompt = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Например: составь план создания приложения") },
                            minLines = 2
                        )
                        Button(
                            onClick = {
                                val question = prompt.trim()
                                if (question.isNotBlank() && keySaved && !busy) {
                                    busy = true
                                    answer = "Gemini обрабатывает запрос…"
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            runCatching { onAskGemini(question) }
                                                .getOrElse { "Ошибка: ${it.localizedMessage ?: "не удалось выполнить запрос"}" }
                                        }
                                        answer = result
                                        addLog(if (result.startsWith("Ошибка") || result.startsWith("Gemini не")) "Ответ Gemini получен с ошибкой." else "Получен ответ Gemini.")
                                        busy = false
                                    }
                                }
                            },
                            enabled = keySaved && prompt.isNotBlank() && !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (busy) "Ожидание ответа…" else "Отправить запрос Gemini") }
                        Spacer(Modifier.height(8.dp))
                        Text(answer, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Базовые команды телефона", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = command,
                            onValueChange = { command = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Например: найди новости технологий") },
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
                Text("MobileAgent 1.0.5", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
