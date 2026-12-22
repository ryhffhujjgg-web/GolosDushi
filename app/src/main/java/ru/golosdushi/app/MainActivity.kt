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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AgentHome(
                onOpenBrowser = { openUrl("https://www.google.com") },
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

        return "Команда пока не распознана. Примеры: «найди погоду в Хельсинки» или «открой wikipedia.org»."
    }
}

@androidx.compose.runtime.Composable
private fun AgentHome(
    onOpenBrowser: () -> String,
    onRunCommand: (String) -> String
) {
    var command by remember { mutableStateOf("") }
    val log = remember { mutableStateListOf("MobileAgent 1.0.3 запущен. Обработчик команд готов.") }

    fun addLog(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        log.add(0, "[$time] $message")
    }

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("МОЙ АГЕНТ", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Этап 1: простые команды для открытия сайтов и поиска в интернете.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Что уже умеет", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "«найди запрос» — поиск в Google.\n«открой сайт.ru» — открытие сайта в выбранном браузере.\nДругие команды пока не выполняются.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Button(
                    onClick = { addLog(onOpenBrowser()) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Открыть Google")
                }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Команда агенту", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = command,
                            onValueChange = { command = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Например: найди новости технологий") },
                            minLines = 2
                        )
                        Spacer(Modifier.height(8.dp))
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
                Text("MobileAgent 1.0.3", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
