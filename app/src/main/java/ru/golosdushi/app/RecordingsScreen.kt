package ru.golosdushi.app

import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.launch

@Composable
fun RecordingsScreen(recordingsDir: File) {
    var files by remember { mutableStateOf(loadRecordings(recordingsDir)) }
    var playingPath by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("Записи хранятся только на этом телефоне.") }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    val context = LocalContext.current
    val dao = remember(context) { AppDatabase.get(context).dao() }
    val recordings by dao.observeRecordings().collectAsState(initial = emptyList())
    val people by dao.observePeople().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var exportFile by remember { mutableStateOf<File?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/wav")
    ) { uri ->
        val source = exportFile
        if (uri != null && source != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    source.inputStream().use { input -> input.copyTo(output) }
                } ?: throw IllegalStateException("Не удалось открыть файл назначения")
                status = "Экспортировано: " + source.name
            } catch (e: Exception) {
                status = "Ошибка экспорта: " + (e.message ?: "неизвестная ошибка")
            }
        }
        exportFile = null
    }

    DisposableEffect(Unit) {
        onDispose {
            player?.release()
            player = null
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text("Архив аудиозаписей", color = Color.White, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text("Здесь отображаются только реально сохранённые WAV-файлы.", color = Color.LightGray)
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = { files = loadRecordings(recordingsDir); status = "Список обновлён" }) {
            Text("Обновить список")
        }
        Text(status, color = Color(0xFF69D8E8), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        if (files.isEmpty()) {
            Text("Пока нет сохранённых записей. Создайте запись в звуковой лаборатории.", color = Color.LightGray)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(files, key = { it.absolutePath }) { file ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF10243B))) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(file.name, color = Color.White)
                            val metadata = recordings.firstOrNull { it.fileName == file.name }
                            val personName = people.firstOrNull { it.id == metadata?.personId }?.name
                            Text(formatBytes(file.length()) + (personName?.let { " · Профиль: " + it } ?: " · Без привязки"), color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = {
                                    if (playingPath == file.absolutePath) {
                                        player?.pause()
                                        player?.release()
                                        player = null
                                        playingPath = null
                                        status = "Воспроизведение остановлено"
                                    } else {
                                        try {
                                            player?.release()
                                            player = MediaPlayer().apply {
                                                setDataSource(file.absolutePath)
                                                setOnCompletionListener {
                                                    it.release()
                                                    player = null
                                                    playingPath = null
                                                }
                                                prepare()
                                                start()
                                            }
                                            playingPath = file.absolutePath
                                            status = "Воспроизводится: ${file.name}"
                                        } catch (e: Exception) {
                                            player?.release()
                                            player = null
                                            playingPath = null
                                            status = "Не удалось воспроизвести файл: ${e.message ?: "ошибка"}"
                                        }
                                    }
                                }) {
                                    Icon(if (playingPath == file.absolutePath) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = "Воспроизвести или остановить", tint = Color(0xFF69D8E8))
                                }
                                TextButton(onClick = {
                                    exportFile = file
                                    exportLauncher.launch(file.name)
                                }) { Text("Экспорт") }
                                TextButton(onClick = {
                                    if (playingPath == file.absolutePath) {
                                        player?.release()
                                        player = null
                                        playingPath = null
                                    }
                                    val deleted = file.delete()
                                    if (deleted) scope.launch { dao.deleteRecordingByFileName(file.name) }
                                    files = loadRecordings(recordingsDir)
                                    status = if (deleted) "Файл удалён" else "Не удалось удалить файл"
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = null)
                                    Text("Удалить")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun loadRecordings(dir: File): List<File> =
    if (!dir.exists()) emptyList() else dir.walkTopDown()
        .filter { it.isFile && it.extension.equals("wav", true) }
        .sortedByDescending { it.lastModified() }
        .toList()

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes Б"
    bytes < 1024 * 1024 -> "${bytes / 1024} КБ"
    else -> String.format("%.2f МБ", bytes / (1024.0 * 1024.0))
}
