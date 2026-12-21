package ru.golosdushi.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.io.File

private val Night = Color(0xFF071426)
private val Panel = Color(0xFF10243B)
private val Cyan = Color(0xFF69D8E8)
private val Gold = Color(0xFFE7C77A)

class MainActivity : ComponentActivity() {
    private var permissionGranted by mutableStateOf(false)
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> permissionGranted = granted }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissionGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Night, surface = Panel, primary = Cyan,
                secondary = Gold, onBackground = Color.White, onSurface = Color.White
            )) {
                MainUi(
                    hasPermission = permissionGranted,
                    requestPermission = {
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    recordingsDir = File(getExternalFilesDir(null), "Recordings")
                )
            }
        }
    }
}

@Composable
private fun MainUi(
    hasPermission: Boolean,
    requestPermission: () -> Unit,
    recordingsDir: File
) {
    var page by remember { mutableStateOf("Главная") }
    Surface(Modifier.fillMaxSize(), color = Night) {
        Column(Modifier.fillMaxSize().padding(20.dp)) {
            Text("ГОЛОС ДУШИ", color = Gold, fontSize = 13.sp, letterSpacing = 3.sp)
            Spacer(Modifier.height(7.dp))
            Text("Память. Звук. Исследование.", color = Color.White,
                fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(7.dp))
            Text("Только реальные записи и проверяемые результаты.",
                color = Cyan, fontSize = 13.sp)
            Spacer(Modifier.height(20.dp))

            if (page == "Главная") {
                val items = listOf(
                    "Мои близкие" to Icons.Default.FavoriteBorder,
                    "Голосовые записи" to Icons.Default.LibraryMusic,
                    "Тихая комната" to Icons.Default.NightsStay,
                    "Звуковая лаборатория" to Icons.Default.GraphicEq,\n                    "Анализ записей" to Icons.Default.Analytics,
                    "Радиолаборатория" to Icons.Default.Radio,
                    "Настройки" to Icons.Default.Settings
                )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    items(items.size) { index ->
                        val (label, icon) = items[index]
                        Card(
                            Modifier.fillMaxWidth().clickable { page = label },
                            colors = CardDefaults.cardColors(containerColor = Panel),
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(icon, null, tint = Cyan, modifier = Modifier.size(27.dp))
                                Spacer(Modifier.width(14.dp))
                                Text(label, color = Color.White, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.weight(1f))
                                Icon(Icons.Default.ChevronRight, null, tint = Gold)
                            }
                        }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { page = "Главная" }) {
                        Icon(Icons.Default.ArrowBack, "Назад", tint = Cyan)
                    }
                    Text(page, color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(16.dp))
                when (page) {
                    "Мои близкие" -> PeopleScreen()\n                    "Тихая комната" -> QuietRoomScreen()\n                    "Настройки" -> SettingsScreen()\n                    "Анализ записей" -> AnalysisScreen(recordingsDir)\n                    "Голосовые записи" -> RecordingsScreen(recordingsDir)
                    "Звуковая лаборатория" -> RecorderScreen(
                        hasPermission, requestPermission, recordingsDir
                    )
                    "Радиолаборатория" -> Text(
                        "Радиопоиск будет доступен только при наличии аппаратного FM-тюнера и поддержки Android-производителя. Эта версия пока не сканирует радиочастоты.",
                        color = Color.LightGray
                    )
                    else -> Text(
                        "Раздел предусмотрен проектом. Его функции будут добавляться поэтапно; фиктивные данные не показываются.",
                        color = Color.LightGray
                    )
                }
            }
        }
    }
}

@Composable
private fun RecorderScreen(
    hasPermission: Boolean,
    requestPermission: () -> Unit,
    recordingsDir: File
) {
    var recorder by remember { mutableStateOf<AudioRecorder?>(null) }
    var recording by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var status by remember { mutableStateOf("Исследование ещё не начато") }
    var savedPath by remember { mutableStateOf<String?>(null) }
    var level by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(recording, paused) {
        while (recording && !paused) {
            delay(1000)
            elapsed++
        }
    }

    fun startRecording() {
        try {
            val r = AudioRecorder(recordingsDir) { level = it }
            val file = r.start()
            recorder = r
            recording = true
            paused = false
            elapsed = 0L
            savedPath = null
            status = "Идёт реальная запись с микрофона"
        } catch (e: Exception) {
            status = "Не удалось начать запись: ${e.message ?: "ошибка микрофона"}"
        }
    }

    Text("Формат: WAV · 48 кГц · моно · PCM 16 бит", color = Color.LightGray)
    Text("Разрядность 16 бит используется в этой первой версии. Более высокая разрядность будет добавлена только при реальной поддержке устройства.",
        color = Color.Gray, fontSize = 12.sp)
    Spacer(Modifier.height(16.dp))
    Text(
        "%02d:%02d:%02d".format(elapsed / 3600, (elapsed % 3600) / 60, elapsed % 60),
        color = Cyan, fontSize = 34.sp, fontWeight = FontWeight.Bold
    )
    Spacer(Modifier.height(10.dp))
    LinearProgressIndicator(progress = { level }, modifier = Modifier.fillMaxWidth(),
        color = Cyan, trackColor = Panel)
    Text("Уровень входящего сигнала (не анализ речи)", color = Color.Gray, fontSize = 12.sp)
    Spacer(Modifier.height(18.dp))

    if (!hasPermission) {
        Button(onClick = requestPermission, modifier = Modifier.fillMaxWidth()) {
            Text("Разрешить доступ к микрофону")
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { if (!recording) startRecording() },
                enabled = !recording,
                modifier = Modifier.weight(1f)
            ) { Text("Начать") }
            Button(
                onClick = {
                    if (recording && !paused) {
                        recorder?.pause()
                        paused = true
                        status = "Запись приостановлена"
                    } else if (recording && paused) {
                        recorder?.resume()
                        paused = false
                        status = "Запись продолжена"
                    }
                },
                enabled = recording,
                modifier = Modifier.weight(1f)
            ) { Text(if (paused) "Продолжить" else "Пауза") }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                val file = recorder?.stop()
                recording = false
                paused = false
                recorder = null
                savedPath = file?.absolutePath
                status = if (file != null) "Запись сохранена" else "Запись не была сохранена"
            },
            enabled = recording,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Завершить исследование") }
    }
    Spacer(Modifier.height(16.dp))
    Text(status, color = Gold)
    savedPath?.let {
        Spacer(Modifier.height(8.dp))
        Text("Файл: ${File(it).name}", color = Cyan, fontSize = 12.sp)
        Text("Сохранён во внутренней папке приложения: Recordings",
            color = Color.Gray, fontSize = 12.sp)
    }
    Spacer(Modifier.height(14.dp))
    Text(
        "Для расчёта параметров сохранённого WAV откройте раздел «Анализ записей». Там вычисляются длительность, RMS, пик, переходы через ноль и оценка доминирующей частоты по реальным PCM-данным.",
        color = Color.LightGray, fontSize = 13.sp
    )
}
