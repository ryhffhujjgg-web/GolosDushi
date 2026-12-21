package ru.golosdushi.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results -> permissionGranted = results[Manifest.permission.RECORD_AUDIO] == true }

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
                        permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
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
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(20.dp)) {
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
                    "Звуковая лаборатория" to Icons.Default.GraphicEq,
                    "Анализ записей" to Icons.Default.Analytics,
                    "Лаборатория голосов" to Icons.Default.GraphicEq,
                    "Настройки" to Icons.Default.Settings
                )
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(11.dp)) {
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
                Spacer(Modifier.height(12.dp))
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (page) {
                        "Мои близкие" -> PeopleScreen()
                        "Тихая комната" -> QuietRoomScreen()
                        "Настройки" -> SettingsScreen()
                        "Анализ записей" -> AnalysisScreen(recordingsDir)
                        "Голосовые записи" -> RecordingsScreen(recordingsDir)
                        "Звуковая лаборатория" -> RecorderScreen(
                            hasPermission, requestPermission, recordingsDir
                        )
                        "Лаборатория голосов" -> VoiceLabScreen(hasPermission, requestPermission)
                        else -> Text(
                            "Раздел предусмотрен проектом. Его функции будут добавляться поэтапно; фиктивные данные не показываются.",
                            color = Color.LightGray
                        )
                    }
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
    val context = androidx.compose.ui.platform.LocalContext.current
    var recording by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var status by remember { mutableStateOf("Исследование ещё не начато") }
    var savedPath by remember { mutableStateOf<String?>(null) }
    var level by remember { mutableFloatStateOf(0f) }
    val dao = remember(context) { AppDatabase.get(context).dao() }
    val people by dao.observePeople().collectAsState(initial = emptyList())
    var selectedPersonId by remember { mutableStateOf<Long?>(null) }
    var personMenu by remember { mutableStateOf(false) }

    DisposableEffect(context) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: android.content.Context?, intent: android.content.Intent?) {
                if (intent?.action != AudioRecordingService.EVENT) return
                when (intent.getStringExtra(AudioRecordingService.EXTRA_STATE)) {
                    "recording" -> {
                        recording = true
                        paused = false
                        level = intent.getFloatExtra(AudioRecordingService.EXTRA_LEVEL, level)
                    }
                    "paused" -> { recording = true; paused = true }
                    "saved" -> {
                        recording = false; paused = false; level = 0f
                        savedPath = intent.getStringExtra(AudioRecordingService.EXTRA_FILE)
                        status = intent.getStringExtra(AudioRecordingService.EXTRA_MESSAGE) ?: "Запись сохранена"
                    }
                    "stopped" -> { recording = false; paused = false; level = 0f; status = intent.getStringExtra(AudioRecordingService.EXTRA_MESSAGE) ?: "Остановлено" }
                    "error" -> { recording = false; paused = false; status = intent.getStringExtra(AudioRecordingService.EXTRA_MESSAGE) ?: "Ошибка записи" }
                }
                if (intent.hasExtra(AudioRecordingService.EXTRA_MESSAGE)) {
                    status = intent.getStringExtra(AudioRecordingService.EXTRA_MESSAGE) ?: status
                }
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            context, receiver, android.content.IntentFilter(AudioRecordingService.EVENT),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { context.unregisterReceiver(receiver) }
    }

    LaunchedEffect(recording, paused) {
        while (recording && !paused) {
            delay(1000)
            elapsed++
        }
    }

    fun sendServiceAction(action: String) {
        val intent = android.content.Intent(context, AudioRecordingService::class.java).setAction(action)
        androidx.core.content.ContextCompat.startForegroundService(context, intent)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
    Text("Формат: WAV · 48 кГц · моно · PCM 16 бит", color = Color.LightGray)
    Text("Запись продолжается через фоновую службу и отображается в системном уведомлении. Не закрывайте приложение принудительно во время записи.",
        color = Color.Gray, fontSize = 12.sp)
    Spacer(Modifier.height(16.dp))
    Text(
        "%02d:%02d:%02d".format(elapsed / 3600, (elapsed % 3600) / 60, elapsed % 60),
        color = Cyan, fontSize = 34.sp, fontWeight = FontWeight.Bold
    )
    Spacer(Modifier.height(10.dp))
    LinearProgressIndicator(progress = { level }, modifier = Modifier.fillMaxWidth(),
        color = Cyan, trackColor = Panel)
    Text("Уровень входящего сигнала", color = Color.Gray, fontSize = 12.sp)
    Spacer(Modifier.height(18.dp))
    Box {
        OutlinedButton(onClick = { personMenu = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Профиль: " + (people.firstOrNull { it.id == selectedPersonId }?.name ?: "Без привязки"))
        }
        DropdownMenu(expanded = personMenu, onDismissRequest = { personMenu = false }) {
            DropdownMenuItem(text = { Text("Без привязки") }, onClick = {
                selectedPersonId = null; personMenu = false
            })
            people.forEach { person ->
                DropdownMenuItem(text = { Text(person.name) }, onClick = {
                    selectedPersonId = person.id; personMenu = false
                })
            }
        }
    }
    Spacer(Modifier.height(12.dp))

    if (!hasPermission) {
        Button(onClick = requestPermission, modifier = Modifier.fillMaxWidth()) {
            Text("Разрешить доступ к микрофону")
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    try {
                        val prefs = context.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
                        val autoStop = prefs.getInt("stop_minutes", 0)
                        val intent = android.content.Intent(context, AudioRecordingService::class.java)
                            .setAction(AudioRecordingService.ACTION_START)
                            .putExtra(AudioRecordingService.EXTRA_AUTO_STOP_MINUTES, autoStop)
                            .putExtra(AudioRecordingService.EXTRA_PERSON_ID, selectedPersonId ?: -1L)
                        androidx.core.content.ContextCompat.startForegroundService(context, intent)
                        recording = true; paused = false; elapsed = 0L; savedPath = null
                        status = "Запускается фоновая запись…"
                    } catch (e: Exception) {
                        status = "Не удалось запустить службу: ${e.message ?: "ошибка"}"
                    }
                },
                enabled = !recording,
                modifier = Modifier.weight(1f)
            ) { Text("Начать") }
            Button(
                onClick = { sendServiceAction(if (paused) AudioRecordingService.ACTION_RESUME else AudioRecordingService.ACTION_PAUSE) },
                enabled = recording,
                modifier = Modifier.weight(1f)
            ) { Text(if (paused) "Продолжить" else "Пауза") }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { sendServiceAction(AudioRecordingService.ACTION_STOP) },
            enabled = recording,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Завершить исследование") }
    }
    Spacer(Modifier.height(16.dp))
    Text(status, color = Gold)
    savedPath?.let {
        Spacer(Modifier.height(8.dp))
        Text("Файл: ${File(it).name}", color = Cyan, fontSize = 12.sp)
        Text("Сохранён в архиве и зарегистрирован в локальной базе данных.", color = Color.Gray, fontSize = 12.sp)
    }
    Spacer(Modifier.height(14.dp))
    Text("После остановки запись появляется в архиве. Автоостановка берётся из настроек и выполняется фоновой службой.",
        color = Color.LightGray, fontSize = 13.sp)
    }
}
