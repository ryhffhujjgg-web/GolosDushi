package ru.golosdushi.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaPlayer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

private val VoiceGold = Color(0xFFE7C77A)
private val VoiceCyan = Color(0xFF69D8E8)
private val VoicePanel = Color(0xFF10243B)

@Composable
fun VoiceLabScreen(hasPermission: Boolean, requestPermission: () -> Unit) {
    val context = LocalContext.current
    var scanning by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var level by remember { mutableFloatStateOf(0f) }
    var count by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Готово к акустическому сканированию") }
    var fullArchive by remember { mutableStateOf(false) }
    var fragments by remember { mutableStateOf(VoiceLabStore.all(context)) }
    var question by rememberSaveable { mutableStateOf("") }
    var latestTranscript by rememberSaveable { mutableStateOf(VoiceLabStore.all(context).firstOrNull()?.text.orEmpty()) }
    var partialTranscript by remember { mutableStateOf("") }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var answer by remember { mutableStateOf<VoiceAnswer?>(null) }
    var archiveSearch by remember { mutableStateOf("") }
    var elapsedSeconds by remember { mutableIntStateOf(0) }
    var playingFile by remember { mutableStateOf<String?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != VoiceLabService.EVENT) return
                val state = intent.getStringExtra(VoiceLabService.EXTRA_STATE) ?: ""
                status = intent.getStringExtra(VoiceLabService.EXTRA_MESSAGE) ?: status
                if (intent.hasExtra(VoiceLabService.EXTRA_LEVEL)) {
                    level = intent.getFloatExtra(VoiceLabService.EXTRA_LEVEL, 0f)
                }
                if (intent.hasExtra(VoiceLabService.EXTRA_COUNT)) {
                    count = intent.getIntExtra(VoiceLabService.EXTRA_COUNT, count)
                }
                when (state) {
                    "preparing" -> { preparing = true; scanning = true; paused = false }
                    "scanning" -> { preparing = false; scanning = true; paused = false }
                    "paused" -> { preparing = false; scanning = true; paused = true }
                    "stopping" -> { status = intent.getStringExtra(VoiceLabService.EXTRA_MESSAGE) ?: status }
                    "stopped", "error" -> {
                        preparing = false; scanning = false; paused = false; level = 0f
                        fragments = VoiceLabStore.all(context)
                        latestTranscript = fragments.firstOrNull()?.text.orEmpty()
                        partialTranscript = ""
                    }
                    "partial" -> { partialTranscript = intent.getStringExtra(VoiceLabService.EXTRA_MESSAGE).orEmpty() }
                    "fragment" -> {
                        fragments = VoiceLabStore.all(context)
                        latestTranscript = intent.getStringExtra(VoiceLabService.EXTRA_MESSAGE).orEmpty().ifBlank { fragments.firstOrNull()?.text.orEmpty() }
                        partialTranscript = ""
                    }
                }
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(VoiceLabService.EVENT), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose {
            context.unregisterReceiver(receiver)
            try { mediaPlayer?.release() } catch (_: Exception) {}
            mediaPlayer = null
        }
    }

    LaunchedEffect(scanning) {
        while (scanning) {
            fragments = VoiceLabStore.all(context)
            if (latestTranscript.isBlank()) latestTranscript = fragments.firstOrNull()?.text.orEmpty()
            delay(2000)
        }
    }
    LaunchedEffect(scanning, paused) {
        while (scanning && !paused) {
            delay(1000)
            elapsedSeconds++
        }
    }

    fun sendAction(action: String) {
        val intent = Intent(context, VoiceLabService::class.java).setAction(action)
        ContextCompat.startForegroundService(context, intent)
    }

    Column(
        Modifier.fillMaxSize().imePadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Лаборатория голосов", color = Color.White, style = MaterialTheme.typography.titleLarge)
        Text(
            "Приложение анализирует звук с микрофона, выделяет предполагаемую речь, распознаёт русские слова и сохраняет найденные фрагменты. Сканирование запускается только по твоей команде.",
            color = Color.LightGray, style = MaterialTheme.typography.bodySmall
        )

        Card(colors = CardDefaults.cardColors(containerColor = VoicePanel)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Состояние микрофона", color = VoiceGold, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    AssistChip(
                        onClick = {},
                        label = { Text(if (scanning && !paused) "СКАНИРОВАНИЕ" else if (paused) "ПАУЗА" else "ОЖИДАНИЕ") }
                    )
                }
                LinearProgressIndicator(
                    progress = { level.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = VoiceCyan,
                    trackColor = Color(0xFF263B50)
                )
                Text("Уровень входящего звука", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                Text("Время сеанса: %02d:%02d".format(elapsedSeconds / 60, elapsedSeconds % 60), color = Color.White)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text(count.toString(), color = VoiceGold, style = MaterialTheme.typography.headlineMedium)
                        Text("фрагментов в сеансе", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(fragments.size.toString(), color = VoiceCyan, style = MaterialTheme.typography.headlineMedium)
                        Text("всего в архиве", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(status, color = VoiceCyan, style = MaterialTheme.typography.bodySmall)
                if (preparing) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (!hasPermission) {
                    Button(onClick = requestPermission, modifier = Modifier.fillMaxWidth()) {
                        Text("Разрешить доступ к микрофону")
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                try {
                                    val intent = Intent(context, VoiceLabService::class.java)
                                        .setAction(VoiceLabService.ACTION_START)
                                        .putExtra(VoiceLabService.EXTRA_FULL_ARCHIVE, fullArchive)
                                    ContextCompat.startForegroundService(context, intent)
                                    scanning = true
                                    preparing = true
                                    count = 0
                                    elapsedSeconds = 0
                                    status = "Запуск лаборатории…"
                                } catch (e: Exception) {
                                    status = "Не удалось запустить: " + (e.message ?: "ошибка Android")
                                }
                            },
                            enabled = !scanning,
                            modifier = Modifier.weight(1f)
                        ) { Text("Начать") }
                        OutlinedButton(
                            onClick = { sendAction(if (paused) VoiceLabService.ACTION_RESUME else VoiceLabService.ACTION_PAUSE) },
                            enabled = scanning && !preparing,
                            modifier = Modifier.weight(1f)
                        ) { Text(if (paused) "Продолжить" else "Пауза") }
                    }
                    OutlinedButton(
                        onClick = { sendAction(VoiceLabService.ACTION_STOP) },
                        enabled = scanning,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Завершить сканирование") }
                }
                Divider(color = VoiceCyan.copy(alpha = 0.4f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = fullArchive, onCheckedChange = { fullArchive = it }, enabled = !scanning)
                    Column(Modifier.weight(1f)) {
                        Text("Сохранять полный аудиоархив", color = Color.White)
                        Text("Выключено по умолчанию. При включении расход памяти около 115 МБ за час.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        if (partialTranscript.isNotBlank() || latestTranscript.isNotBlank()) {
            Card(colors = CardDefaults.cardColors(containerColor = VoicePanel)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (partialTranscript.isNotBlank()) {
                        Text("Распознаётся сейчас", color = VoiceCyan, style = MaterialTheme.typography.titleMedium)
                        Text(partialTranscript, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                    }
                    if (latestTranscript.isNotBlank()) {
                        Text("Последняя сохранённая расшифровка", color = VoiceGold, style = MaterialTheme.typography.titleMedium)
                        Text(latestTranscript, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                    }
                    Text("Завершённые фразы сохраняются в архиве фрагментов.", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = VoicePanel)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Задать вопрос по услышанному", color = VoiceGold, style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = question,
                    onValueChange = { question = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Например: какие слова повторялись чаще всего?") },
                    minLines = 2,
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    })
                )
                Button(
                    onClick = {
                        answer = VoiceLabAnswerEngine.answer(question, fragments)
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = question.isNotBlank()
                ) { Text("Найти ответ") }
                answer?.let { result ->
                    Text(result.title, color = VoiceCyan, style = MaterialTheme.typography.titleMedium)
                    Text(result.body, color = Color.White)
                    if (result.isInterpretation) {
                        Text("Это предположение по статистике текста, а не установленный факт.", color = VoiceGold, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        Text("Архив голосовых фрагментов", color = VoiceGold, style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = archiveSearch,
            onValueChange = { archiveSearch = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Поиск по распознанным словам") },
            singleLine = true
        )
        val visibleFragments = fragments.filter { archiveSearch.isBlank() || it.text.contains(archiveSearch, ignoreCase = true) }
        if (fragments.isEmpty()) {
            Text("Пока нет распознанных фрагментов. Запусти сканирование и дождись обнаружения разборчивой речи.", color = Color.LightGray)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                visibleFragments.take(50).forEach { fragment ->
                    Card(colors = CardDefaults.cardColors(containerColor = VoicePanel)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(VoiceLabStore.formatTime(fragment.timestamp), color = VoiceCyan, style = MaterialTheme.typography.labelSmall)
                                Spacer(Modifier.weight(1f))
                                Text(
                                    if (fragment.confidence > 0) "Уверенность " + String.format(Locale.getDefault(), "%.0f%%", fragment.confidence * 100) else "Уверенность не оценена",
                                    color = VoiceGold, style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Text(fragment.text, color = Color.White)
                            if (fragment.words.isNotEmpty()) {
                                Text(
                                    "Слова с отметками времени: " + fragment.words.joinToString(" · ") {
                                        it.word + " (" + String.format(Locale.getDefault(), "%.1f", it.startSeconds) + " с)"
                                    },
                                    color = Color.LightGray,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Text(
                                "Длительность: " + String.format(Locale.getDefault(), "%.1f", fragment.durationMs / 1000.0) + " с · " + fragment.fileName,
                                color = Color.Gray, style = MaterialTheme.typography.bodySmall
                            )
                            OutlinedButton(onClick = {
                                try {
                                    mediaPlayer?.release()
                                    val audioFile = File(VoiceLabStore.clipsDir(context), fragment.fileName)
                                    if (!audioFile.exists()) {
                                        status = "Оригинальный аудиофрагмент не найден."
                                    } else {
                                        val player = MediaPlayer()
                                        mediaPlayer = player
                                        playingFile = fragment.fileName
                                        player.setDataSource(audioFile.absolutePath)
                                        player.setOnPreparedListener { it.start() }
                                        player.setOnCompletionListener {
                                            it.release()
                                            if (playingFile == fragment.fileName) playingFile = null
                                            mediaPlayer = null
                                        }
                                        player.prepareAsync()
                                        status = "Подготовка воспроизведения оригинала…"
                                    }
                                } catch (e: Exception) {
                                    status = "Не удалось воспроизвести фрагмент: " + (e.message ?: "ошибка")
                                }
                            }) { Text(if (playingFile == fragment.fileName) "Воспроизводится" else "Прослушать оригинал") }
                        }
                    }
                }
            }
        }
        if (fragments.isNotEmpty() && visibleFragments.isEmpty()) Text("По этому запросу совпадений нет.", color = Color.LightGray)
        Text("Фрагменты сохраняются локально. Микрофон не передаёт звук в интернет. Распознавание может ошибаться на шуме и при наложении голосов.", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
    }
}
