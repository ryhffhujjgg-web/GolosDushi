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
    val context = LocalContext.current
    var minutes by remember { mutableIntStateOf(10) }
    var secondsLeft by remember { mutableIntStateOf(0) }
    var active by remember { mutableStateOf(false) }
    var selectedSound by remember { mutableStateOf(QuietSound.RAIN) }
    var volume by remember { mutableFloatStateOf(0.55f) }
    var soundError by remember { mutableStateOf("") }
    var breathing by remember { mutableStateOf(false) }
    var breathPhase by remember { mutableStateOf("Вдох") }
    var breathSeconds by remember { mutableIntStateOf(4) }

    DisposableEffect(Unit) {
        onDispose { QuietAudioEngine.stop() }
    }

    LaunchedEffect(active) {
        while (active && secondsLeft > 0) {
            delay(1000)
            secondsLeft--
        }
        if (active && secondsLeft <= 0) {
            active = false
            QuietAudioEngine.stop()
        }
    }

    LaunchedEffect(breathing) {
        val phases = listOf("Вдох" to 4, "Пауза" to 2, "Выдох" to 6)
        var index = 0
        while (breathing) {
            val phase = phases[index % phases.size]
            breathPhase = phase.first
            for (s in phase.second downTo 1) {
                breathSeconds = s
                delay(1000)
                if (!breathing) break
            }
            index++
        }
    }

    fun beginSession() {
        try {
            QuietAudioEngine.start(selectedSound, volume)
            soundError = ""
            secondsLeft = minutes * 60
            active = true
        } catch (e: Exception) {
            soundError = "Не удалось запустить звук: ${e.message ?: "ошибка аудиосистемы"}"
            QuietAudioEngine.stop()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Пространство для отдыха", color = Color.White, style = MaterialTheme.typography.titleLarge)
        Text("Выберите мягкий звуковой фон, настройте громкость и продолжительность. Звук создаётся приложением локально — интернет не нужен.",
            color = Color.LightGray, style = MaterialTheme.typography.bodyMedium)

        Card(colors = CardDefaults.cardColors(containerColor = ExtPanel)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Атмосфера", color = ExtGold, style = MaterialTheme.typography.titleMedium)
                QuietSound.values().forEach { sound ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedSound == sound,
                            onClick = {
                                selectedSound = sound
                                if (active) {
                                    try { QuietAudioEngine.start(sound, volume); soundError = "" }
                                    catch (e: Exception) { soundError = "Ошибка звука: ${e.message ?: "неизвестно"}" }
                                }
                            }
                        )
                        Column(Modifier.weight(1f)) {
                            Text(sound.title, color = Color.White)
                            Text(sound.description, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Text("Громкость · ${(volume * 100).toInt()}%", color = ExtGold)
                Slider(
                    value = volume,
                    onValueChange = { volume = it; QuietAudioEngine.setVolume(it) },
                    valueRange = 0f..1f,
                    enabled = true
                )
                Text("Это синтезированные звуковые текстуры, а не записи настоящего дождя или моря.",
                    color = Color.Gray, style = MaterialTheme.typography.bodySmall)
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = ExtPanel)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Сеанс отдыха", color = ExtGold, style = MaterialTheme.typography.titleMedium)
                if (!active) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(5, 10, 20, 30, 60).forEach { m ->
                            FilterChip(
                                selected = minutes == m,
                                onClick = { minutes = m },
                                label = { Text("${m}м") }
                            )
                        }
                    }
                }
                Text(
                    "%02d:%02d".format(secondsLeft / 60, secondsLeft % 60),
                    color = ExtGold,
                    style = MaterialTheme.typography.displayMedium
                )
                Button(
                    onClick = {
                        if (active) {
                            active = false
                            QuietAudioEngine.stop()
                        } else beginSession()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (active) "Завершить сеанс" else "Начать сеанс")
                }
                if (active) Text("Звуковой фон включён. По окончании таймера он остановится автоматически.",
                    color = ExtCyan, style = MaterialTheme.typography.bodySmall)
                if (soundError.isNotBlank()) Text(soundError, color = Color(0xFFFF8A80))
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = ExtPanel)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Дыхательная практика", color = ExtGold, style = MaterialTheme.typography.titleMedium)
                Text("Спокойный цикл: вдох 4 секунды, пауза 2 секунды, плавный выдох 6 секунд. Дышите без усилия и остановитесь, если почувствуете дискомфорт.",
                    color = Color.LightGray)
                Text(if (breathing) breathPhase.uppercase() else "ГОТОВЫ К ПРАКТИКЕ",
                    color = ExtCyan, style = MaterialTheme.typography.headlineSmall)
                Text(if (breathing) "${breathSeconds} сек." else "4 · 2 · 6",
                    color = ExtGold, style = MaterialTheme.typography.titleLarge)
                OutlinedButton(
                    onClick = { breathing = !breathing },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (breathing) "Остановить дыхательную практику" else "Начать дыхательную практику") }
            }
        }
        Text("Звуковой фон не использует микрофон, не записывает окружающую среду и работает без подключения к сети.",
            color = Color.Gray, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun RadioScreen() {
    val context = LocalContext.current
    val candidates = remember { listOf("com.transsion.fmradio", "com.funbase.xradio") }
    val radioPackage = remember(context) {
        candidates.firstOrNull { pkg ->
            try {
                context.packageManager.getPackageInfo(pkg, 0)
                true
            } catch (_: Exception) { false }
        }
    }
    val radioLabel = if (radioPackage == null) null else "WOW FM"
    var launchError by remember { mutableStateOf("") }
    var componentDiagnostics by remember { mutableStateOf("") }

    fun inspectRadioComponents() {
        val pkg = radioPackage ?: return
        componentDiagnostics = try {
            val info = context.packageManager.getPackageInfo(
                pkg,
                android.content.pm.PackageManager.GET_ACTIVITIES
            )
            val activities = info.activities.orEmpty()
            if (activities.isEmpty()) {
                "В пакете $pkg Android не обнаружил объявленных экранов (Activity)."
            } else {
                "Пакет: $pkg\\nВерсия: ${info.versionName ?: "неизвестна"}\\n" +
                    activities.joinToString("\\n") { activity ->
                        "${activity.name} — " +
                            (if (activity.exported) "доступна внешним приложениям" else "закрыта для внешних приложений") +
                            (if (activity.enabled) "" else ", отключена")
                    }
            }
        } catch (e: Exception) {
            "Не удалось прочитать компоненты WOW FM: ${e.message ?: "ошибка Android"}"
        }
    }

    fun openRadio() {
        val pkg = radioPackage ?: return
        try {
            val pm = context.packageManager
            val launchIntent = pm.getLaunchIntentForPackage(pkg)
                ?: pm.getLeanbackLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                launchError = ""
            } else {
                launchError = "У WOW FM нет доступной Android-команды запуска. Откройте сведения о приложении и нажмите «Открыть», если такая кнопка есть."
                val settingsIntent = android.content.Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:$pkg")
                )
                settingsIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(settingsIntent)
            }
        } catch (e: Exception) {
            launchError = "Android запретил запуск WOW FM: ${e.message ?: "неизвестная ошибка"}"
            try {
                val settingsIntent = android.content.Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:$pkg")
                )
                settingsIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(settingsIntent)
            } catch (_: Exception) { }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Радиолаборатория", color = Color.White, style = MaterialTheme.typography.titleLarge)
        Card(colors = CardDefaults.cardColors(containerColor = ExtPanel)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("FM-приёмник телефона", color = ExtGold, style = MaterialTheme.typography.titleMedium)
                if (radioPackage != null) {
                    Text("Обнаружено установленное приложение: $radioLabel", color = ExtCyan)
                    Text(
                        "Android не предоставил обычную команду запуска WOW FM. Кнопка попробует открыть радио напрямую, а если это невозможно — откроет страницу сведений о приложении.",
                        color = Color.LightGray
                    )
                    Button(onClick = { openRadio() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Открыть WOW FM")
                    }
                    OutlinedButton(onClick = { inspectRadioComponents() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Проверить компоненты WOW FM")
                    }
                    if (componentDiagnostics.isNotBlank()) {
                        Text(componentDiagnostics, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Диагностика покажет, есть ли у WOW FM экран, который разрешено открывать другим приложениям.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("Штатное приложение WOW FM не обнаружено по известным идентификаторам пакета.", color = ExtGold)
                }
                if (launchError.isNotBlank()) Text(launchError, color = Color(0xFFFF8A80))
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = ExtPanel)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Возможности и ограничения", color = ExtGold, style = MaterialTheme.typography.titleMedium)
                Text("• Приём и сканирование FM выполняются штатным радиоприложением телефона.", color = Color.White)
                Text("• «Голос души» пока не получает аудиопоток напрямую от FM-тюнера.", color = Color.White)
                Text("• Для распознавания речи и поиска фраз потребуется отдельная проверка доступа к аудиовыходу тюнера.", color = Color.LightGray)
            }
        }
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
