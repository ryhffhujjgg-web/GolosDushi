package ru.golosdushi.app

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.*

private val ExtCyan = Color(0xFF69D8E8)
private val ExtGold = Color(0xFFE7C77A)
private val ExtPanel = Color(0xFF10243B)

@Composable
fun PeopleScreen() {
    val ctx = LocalContext.current
    val dao = remember(ctx) { AppDatabase.get(ctx).dao() }
    val people by dao.observePeople().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var deleteId by remember { mutableStateOf<Long?>(null) }
    Column(Modifier.fillMaxSize()) {
        Text("Профили близких", color = Color.White, style = MaterialTheme.typography.titleLarge)
        Text("Профили и привязанные к ним записи хранятся локально в базе данных телефона.", color = Color.LightGray)
        OutlinedTextField(name, { name = it }, label = { Text("Имя") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(note, { note = it }, label = { Text("Заметка") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            val n = name.trim()
            if (n.isNotEmpty()) {
                scope.launch { dao.insertPerson(PersonEntity(name = n, note = note.trim())) }
                name = ""; note = ""
            }
        }, modifier = Modifier.fillMaxWidth(), enabled = name.isNotBlank()) { Text("Сохранить профиль") }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(people, key = { it.id }) { person ->
                Card(colors = CardDefaults.cardColors(containerColor = ExtPanel)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(person.name, color = ExtGold)
                        Text(person.note.ifBlank { "Без заметки" }, color = Color.LightGray)
                        TextButton(onClick = { deleteId = person.id }) { Text("Удалить профиль") }
                    }
                }
            }
        }
        deleteId?.let { target ->
            AlertDialog(onDismissRequest = { deleteId = null },
                title = { Text("Удалить профиль?") },
                text = { Text("Связанные аудиозаписи сохранятся, но связь с профилем будет снята.") },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch { dao.deletePerson(target) }
                        deleteId = null
                    }) { Text("Удалить") }
                },
                dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Отмена") } })
        }
    }
}

@Composable
fun QuietRoomScreen() {
    var minutes by remember { mutableIntStateOf(5) }
    var left by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    LaunchedEffect(running) {
        while (running && left > 0) { delay(1000); left-- }
        if (left <= 0) running = false
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Тихая комната", color = Color.White, style = MaterialTheme.typography.titleLarge)
        Text("Таймер спокойного сеанса. Приложение не генерирует звук и не записывает окружающую среду.", color = Color.LightGray)
        if (!running) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(5, 10, 30, 60).forEach { m ->
                FilterChip(selected = minutes == m, onClick = { minutes = m }, label = { Text(m.toString() + " мин") })
            }
        }
        Text("%02d:%02d".format(left / 60, left % 60), color = ExtGold, style = MaterialTheme.typography.displayMedium)
        Button(onClick = {
            if (running) running = false else { left = minutes * 60; running = true }
        }, modifier = Modifier.fillMaxWidth()) { Text(if (running) "Завершить сеанс" else "Начать сеанс") }
    }
}

@Composable
fun RadioScreen() {
    val context = LocalContext.current
    val supported = remember(context) { context.packageManager.systemAvailableFeatures?.any { it.name == "android.hardware.radio" || it.name == "android.hardware.radio.fm" } == true }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Радиолаборатория", color = Color.White, style = MaterialTheme.typography.titleLarge)
        Text(if (supported) "Android сообщает о системном признаке RADIO." else "Системный признак RADIO не обнаружен.", color = ExtGold)
        Text("Этот признак не подтверждает доступность встроенного FM-тюнера. У Android нет универсального публичного API для сканирования FM на всех моделях телефонов.", color = Color.LightGray)
        Text("Поэтому приложение не имитирует сканирование и не показывает вымышленные станции. Если производитель предоставляет FM-приложение, проверять приёмник следует через него.", color = Color.LightGray)
    }
}

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var stop by remember { mutableIntStateOf(prefs.getInt("stop_minutes", 0)) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Настройки", color = Color.White, style = MaterialTheme.typography.titleLarge)
        Text("Автоостановка фоновой записи", color = ExtGold)
        listOf(0, 5, 10, 30, 60).forEach { m ->
            Row {
                RadioButton(selected = stop == m, onClick = {
                    stop = m
                    prefs.edit().putInt("stop_minutes", m).apply()
                })
                Text(if (m == 0) "Выключена" else m.toString() + " минут", color = Color.White)
            }
        }
        Divider(color = ExtCyan)
        Text("Защита оригиналов", color = ExtGold)
        Text("Оригинальные WAV всегда сохраняются без изменений. Это обязательное правило хранения: анализ не перезаписывает исходную запись.", color = Color.White)
        Text("Записи и профили хранятся локально на телефоне. Для сохранения файлов вне приложения используйте экспорт в архиве.", color = Color.LightGray)
    }
}

private data class Metrics(val seconds: Double, val rms: Double, val peak: Int, val crossings: Double, val dominant: Double, val size: Long)

@Composable
fun AnalysisScreen(dir: File) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var files by remember { mutableStateOf(dir.listFiles()?.filter { it.extension.equals("wav", true) }?.sortedByDescending { it.lastModified() } ?: emptyList()) }
    var metrics by remember { mutableStateOf<Metrics?>(null) }
    var selected by remember { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf("") }
    var transcript by remember { mutableStateOf("") }
    var speechStatus by remember { mutableStateOf("Выберите WAV-запись и нажмите «Расшифровать речь».") }
    var working by remember { mutableStateOf(false) }

    fun savedTranscript(file: File): File =
        File(File(context.filesDir, "transcriptions").apply { mkdirs() }, file.nameWithoutExtension + ".txt")

    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
        Text("Анализ записей", color = Color.White, style = MaterialTheme.typography.titleLarge)
        Text("Расшифровка выполняется на телефоне. После первой загрузки языковой модели интернет для распознавания не нужен.", color = Color.LightGray)
        OutlinedButton(onClick = { files = dir.listFiles()?.filter { it.extension.equals("wav", true) }?.sortedByDescending { it.lastModified() } ?: emptyList() }) { Text("Обновить список") }
        files.forEach { f ->
            TextButton(onClick = {
                selected = f
                error = ""
                try { metrics = measureWav(f) } catch (e: Exception) { metrics = null; error = e.message ?: "Ошибка чтения" }
                val saved = savedTranscript(f)
                transcript = if (saved.exists()) saved.readText(Charsets.UTF_8) else ""
                speechStatus = if (transcript.isNotBlank()) "Найдена сохранённая расшифровка." else "Запись выбрана. Можно начать распознавание."
            }, modifier = Modifier.fillMaxWidth()) {
                Text((if (selected == f) "✓ " else "") + f.name, color = ExtCyan)
            }
        }
        if (files.isEmpty()) Text("WAV-записей пока нет.", color = Color.LightGray)
        if (error.isNotEmpty()) Text(error, color = ExtGold)
        selected?.let { file ->
            Divider(color = ExtCyan)
            Text("Выбрана запись: " + file.name, color = ExtGold)
            metrics?.let { m ->
                Text("Длительность: %.2f с".format(m.seconds), color = Color.White)
                Text("RMS: %.4f · Пик: %d / 32767".format(m.rms, m.peak), color = Color.White)
                Text("Переходы через ноль: %.4f".format(m.crossings), color = Color.White)
                Text("Оценка доминирующей частоты: %.1f Гц".format(m.dominant), color = Color.White)
            }
            Spacer(Modifier.height(10.dp))
            Button(onClick = {
                if (!working) {
                    working = true
                    transcript = ""
                    error = ""
                    speechStatus = "Подготовка…"
                    scope.launch {
                        try {
                            val result = SpeechTranscriber.transcribe(context, file) { message ->
                                speechStatus = message
                            }
                            transcript = result
                            if (result.isBlank()) {
                                speechStatus = "Речь не распознана. Возможно, в записи нет разборчивой речи."
                            } else {
                                savedTranscript(file).writeText(result, Charsets.UTF_8)
                                speechStatus = "Расшифровка готова и сохранена на телефоне."
                            }
                        } catch (e: Exception) {
                            error = e.message ?: "Не удалось распознать запись."
                            speechStatus = "Ошибка распознавания."
                        } finally { working = false }
                    }
                }
            }, enabled = !working, modifier = Modifier.fillMaxWidth()) {
                Text(if (working) "Идёт распознавание…" else if (transcript.isNotBlank()) "Распознать заново" else "Расшифровать речь")
            }
            if (working) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(speechStatus, color = ExtGold)
            if (error.isNotBlank()) Text(error, color = Color(0xFFFF8A80))
            if (transcript.isNotBlank()) {
                Text("Распознанный текст", color = ExtGold, style = MaterialTheme.typography.titleMedium)
                Surface(color = ExtPanel, shape = MaterialTheme.shapes.medium) {
                    Text(transcript, color = Color.White, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(transcript))
                        speechStatus = "Текст скопирован."
                    }) { Text("Копировать") }
                    OutlinedButton(onClick = {
                        try {
                            val out = savedTranscript(file)
                            out.writeText(transcript, Charsets.UTF_8)
                            speechStatus = "Текст сохранён: " + out.name
                        } catch (e: Exception) {
                            error = "Не удалось сохранить текст: " + (e.message ?: "ошибка")
                        }
                    }) { Text("Сохранить текст") }
                }
                Text("Распознавание может ошибаться на фоне шума, музыки, тихой или неразборчивой речи. Результат — автоматическая расшифровка, а не гарантированно дословная стенограмма.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun measureWav(file: File): Metrics {
    val b = file.readBytes()
    require(b.size >= 44 && String(b, 0, 4, Charsets.US_ASCII) == "RIFF" && String(b, 8, 4, Charsets.US_ASCII) == "WAVE") { "Некорректный WAV" }
    val rate = leInt(b, 24)
    val channels = leShort(b, 22)
    val bits = leShort(b, 34)
    var p = 12
    var data = -1
    while (p + 8 <= b.size) {
        val id = String(b, p, 4, Charsets.US_ASCII)
        val len = leInt(b, p + 4).coerceAtLeast(0)
        if (id == "data") { data = p + 8; break }
        p += 8 + len + (len and 1)
    }
    require(data >= 0 && channels == 1 && bits == 16 && rate > 0) { "Поддерживается WAV PCM 16 бит, моно" }
    val count = (b.size - data) / 2
    require(count > 0) { "Нет аудиоданных" }
    var sum = 0.0; var peak = 0; var cross = 0; var prev = 0
    val n = min(count, 2048)
    val samples = DoubleArray(n)
    val step = max(1, count / n)
    var j = 0
    for (i in 0 until count) {
        val q = data + i * 2
        val s = ((b[q + 1].toInt() shl 8) or (b[q].toInt() and 255)).toShort().toInt()
        sum += s.toDouble() * s
        peak = max(peak, abs(s))
        if (i > 0 && ((s >= 0 && prev < 0) || (s < 0 && prev >= 0))) cross++
        prev = s
        if (i % step == 0 && j < n) samples[j++] = s / 32768.0
    }
    var bestHz = 0.0; var bestPower = 0.0
    val fftN = Integer.highestOneBit(n)
    for (k in 1 until max(2, fftN / 2)) {
        var re = 0.0; var im = 0.0
        for (t in 0 until fftN) {
            val a = 2.0 * Math.PI * k * t / fftN
            re += samples[t] * cos(a); im -= samples[t] * sin(a)
        }
        val power = re * re + im * im
        if (power > bestPower) { bestPower = power; bestHz = k * rate.toDouble() / fftN }
    }
    return Metrics(count.toDouble() / rate, sqrt(sum / count) / 32768.0, peak, cross.toDouble() / count, bestHz, b.size.toLong())
}
private fun leInt(b: ByteArray, p: Int): Int = (b[p].toInt() and 255) or ((b[p+1].toInt() and 255) shl 8) or ((b[p+2].toInt() and 255) shl 16) or (b[p+3].toInt() shl 24)
private fun leShort(b: ByteArray, p: Int): Int = (b[p].toInt() and 255) or ((b[p+1].toInt() and 255) shl 8)
