package ru.golosdushi.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class AudioRecordingService : Service() {
    companion object {
        const val ACTION_START = "ru.golosdushi.action.START"
        const val ACTION_PAUSE = "ru.golosdushi.action.PAUSE"
        const val ACTION_RESUME = "ru.golosdushi.action.RESUME"
        const val ACTION_STOP = "ru.golosdushi.action.STOP"
        const val EVENT = "ru.golosdushi.event.RECORDING"
        const val EXTRA_STATE = "state"
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_LEVEL = "level"
        const val EXTRA_FILE = "file"
        const val EXTRA_AUTO_STOP_MINUTES = "auto_stop_minutes"
        const val EXTRA_PERSON_ID = "person_id"
        private const val CHANNEL_ID = "golos_recording"
        private const val NOTIFICATION_ID = 4107
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var recorder: AudioRecorder? = null
    private var autoStopAt = 0L
    private var personId: Long? = null
    @Volatile private var stopped = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startCapture(intent)
            ACTION_PAUSE -> {
                recorder?.pause()
                publish("paused", "Запись приостановлена")
                updateNotification("Запись приостановлена")
            }
            ACTION_RESUME -> {
                recorder?.resume()
                publish("recording", "Запись продолжается")
                updateNotification("Идёт запись")
            }
            ACTION_STOP -> finishCapture()
        }
        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent) {
        if (recorder != null) return
        createChannel()
        startForeground(NOTIFICATION_ID, notification("Подготовка микрофона…"))
        stopped = false
        personId = intent.takeIf { it.hasExtra(EXTRA_PERSON_ID) }?.getLongExtra(EXTRA_PERSON_ID, -1L)
            ?.takeIf { it >= 0 }
        val minutes = intent.getIntExtra(EXTRA_AUTO_STOP_MINUTES, 0).coerceIn(0, 1440)
        autoStopAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L

        try {
            val dir = File(getExternalFilesDir(null), "Recordings")
            val r = AudioRecorder(dir) { level ->
                sendBroadcast(Intent(EVENT).setPackage(packageName)
                    .putExtra(EXTRA_STATE, "recording").putExtra(EXTRA_LEVEL, level))
            }
            val file = r.start()
            recorder = r
            publish("recording", "Идёт фоновая запись")
            updateNotification("Идёт запись")
            if (autoStopAt > 0) {
                serviceScope.launch {
                    while (!stopped && System.currentTimeMillis() < autoStopAt) {
                        kotlinx.coroutines.delay(1000)
                    }
                    if (!stopped && recorder != null) finishCapture()
                }
            }
        } catch (e: Exception) {
            publish("error", "Не удалось начать запись: ${e.message ?: "ошибка микрофона"}")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    @Synchronized
    private fun finishCapture() {
        if (stopped) return
        stopped = true
        val file = try { recorder?.stop() } catch (_: Exception) { null }
        recorder = null
        if (file != null && file.exists() && file.length() > 44L) {
            val dataBytes = (file.length() - 44L).coerceAtLeast(0L)
            val duration = dataBytes * 1000L / (48_000L * 2L)
            serviceScope.launch {
                AppDatabase.get(applicationContext).dao().insertRecording(
                    RecordingEntity(
                        fileName = file.name,
                        displayName = file.nameWithoutExtension,
                        createdAt = file.lastModified(),
                        durationMillis = duration,
                        sampleRate = 48_000,
                        personId = personId
                    )
                )
            }
            publish("saved", "Запись сохранена: ${file.name}", file.absolutePath)
        } else {
            publish("stopped", "Запись остановлена")
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun publish(state: String, message: String, file: String? = null) {
        val event = Intent(EVENT).setPackage(packageName)
            .putExtra(EXTRA_STATE, state).putExtra(EXTRA_MESSAGE, message)
        if (file != null) event.putExtra(EXTRA_FILE, file)
        sendBroadcast(event)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Запись Голос души", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun notification(message: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Голос души")
            .setContentText(message)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    override fun onDestroy() {
        if (!stopped && recorder != null) {
            try { recorder?.stop() } catch (_: Exception) {}
            recorder = null
        }
        super.onDestroy()
    }
}
