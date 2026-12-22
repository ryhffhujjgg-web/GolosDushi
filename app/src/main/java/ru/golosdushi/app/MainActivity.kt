package ru.golosdushi.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import ru.golosdushi.app.accessibility.AgentAccessibilityService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AgentHome(
            onOpenAccessibility = {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
            onOpenBrowser = { openBrowser() },
            onReadScreen = { AgentAccessibilityService.readVisibleScreen() }
        ) }
    }

    private fun openBrowser() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
        runCatching { startActivity(intent) }
            .onFailure {
                // The UI log reports that no browser could handle the request.
            }
    }
}

@androidx.compose.runtime.Composable
private fun AgentHome(
    onOpenAccessibility: () -> Unit,
    onOpenBrowser: () -> Unit,
    onReadScreen: () -> String
) {
    var command by remember { mutableStateOf("") }
    var screenText by remember { mutableStateOf("Экран ещё не прочитан.") }
    var serviceEnabled by remember { mutableStateOf(false) }
    val log = remember {
        mutableStateListOf("MobileAgent запущен. Локальный демонстрационный режим.")
    }

    fun addLog(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        log.add(0, "[$time] $message")
    }

    MaterialTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("МОЙ АГЕНТ", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Этап 1 · Основа и подключение Android",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Подключение управления", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (serviceEnabled) "Сервис доступности включён (обнови экран после изменения настройки)."
                            else "Сервис доступности пока не подключён.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Button(
                            onClick = {
                                onOpenAccessibility()
                                addLog("Открыты системные настройки специальных возможностей.")
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Настроить доступ к экрану") }
                        Text(
                            "Android попросит включить сервис вручную. Он нужен для чтения интерфейса и будущего управления приложениями.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            onOpenBrowser()
                            addLog("Отправлен запрос на открытие Google в браузере.")
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Открыть Chrome / браузер") }
                    OutlinedButton(
                        onClick = {
                            serviceEnabled = AgentAccessibilityService.isConnected()
                            screenText = onReadScreen().ifBlank {
                                "Нет доступного текста. Убедись, что сервис включён и браузер открыт."
                            }
                            addLog(
                                if (AgentAccessibilityService.isConnected()) "Текст активного экрана получен."
                                else "Сервис доступности не подключён."
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Прочитать экран") }
                }

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Распознанный текст экрана", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        Text(screenText, style = MaterialTheme.typography.bodySmall)
                    }
                }

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Команда агенту", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = command,
                            onValueChange = { command = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Например: открой браузер и найди Blender") },
                            minLines = 2
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                if (command.isNotBlank()) {
                                    addLog("Команда записана: $command")
                                    addLog("Автономное планирование подключим на следующем этапе.")
                                    command = ""
                                }
                            },
                            enabled = command.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Принять команду") }
                    }
                }

                Text("Журнал", style = MaterialTheme.typography.titleMedium)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(log) { entry ->
                        Text(entry, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(
                    "MobileAgent 0.1.0 · Команды пока не исполняются автоматически",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
