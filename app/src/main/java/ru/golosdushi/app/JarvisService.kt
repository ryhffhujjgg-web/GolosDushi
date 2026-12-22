package ru.golosdushi.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * MobileAgent 4.0 voice assistant service.
 * Visible microphone foreground service. The Android speech provider detects the wake phrase;
 * every actual user command is sent to Gemini for interpretation and function calling.
 */
class JarvisService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var waitingForCommand = false
    private var processing = false
    private var restarting = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) tts?.language = Locale("ru", "RU")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, buildNotification("Ожидаю команду «Джарвис»"))
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            speak("На телефоне не найдена служба распознавания речи.")
            stopSelf()
            return START_NOT_STICKY
        }
        startRecognition()
        return START_STICKY
    }

    private fun startRecognition() {
        if (processing || restarting) return
        handler.post {
            runCatching { recognizer?.destroy() }
            recognizer = SpeechRecognizer.createSpeechRecognizer(applicationContext).also { speech ->
                speech.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: android.os.Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit
                    override fun onPartialResults(partialResults: android.os.Bundle?) = Unit
                    override fun onEvent(eventType: Int, params: android.os.Bundle?) = Unit

                    override fun onResults(results: android.os.Bundle?) {
                        val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull().orEmpty()
                        handleRecognizedText(heard)
                    }

                    override fun onError(error: Int) {
                        if (!processing) scheduleRestart(1200)
                    }
                })
                val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
                runCatching { speech.startListening(request) }
                    .onFailure { scheduleRestart(1800) }
            }
        }
    }

    private fun handleRecognizedText(text: String) {
        val phrase = text.trim()
        if (phrase.isBlank()) {
            scheduleRestart(700)
            return
        }
        if (!waitingForCommand) {
            val normalized = phrase.lowercase(Locale.ROOT).replace("ё", "е")
            val wake = normalized.contains("джарвис") || normalized.contains("джарвес") ||
                normalized.contains("жарвис") || normalized.contains("jarvis")
            if (wake) {
                waitingForCommand = true
                updateNotification("Джарвис активирован — говорите поручение")
                speak("Слушаю")
                scheduleRestart(900)
            } else {
                scheduleRestart(500)
            }
            return
        }

        waitingForCommand = false
        processing = true
        updateNotification("Передаю поручение Gemini")
        runCatching { recognizer?.destroy() }
        recognizer = null
        scope.launch {
            val answer = withContext(Dispatchers.IO) {
                runCatching {
                    val key = ApiKeyStore(applicationContext).read()
                        ?: error("Сначала сохраните API-ключ Gemini в приложении.")
                    GeminiClient().ask(key, phrase) { name, args ->
                        AgentActionExecutor(applicationContext).execute(name, args)
                    }
                }.getOrElse { "Ошибка Gemini: ${it.localizedMessage ?: "не удалось обработать поручение"}" }
            }
            updateNotification("Ожидаю команду «Джарвис»")
            speak(answer)
            processing = false
            scheduleRestart(700)
        }
    }

    private fun scheduleRestart(delay: Long) {
        if (restarting || processing) return
        restarting = true
        handler.postDelayed({
            restarting = false
            if (!processing) startRecognition()
        }, delay)
    }

    private fun speak(text: String) {
        if (text.isBlank()) return
        tts?.speak(text.take(3500), TextToSpeech.QUEUE_FLUSH, null, "jarvis-answer")
    }

    private fun buildNotification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("MobileAgent — Джарвис")
            .setContentText(message)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Голосовой помощник", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { recognizer?.destroy() }
        recognizer = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "ru.golosdushi.app.action.START_JARVIS"
        const val ACTION_STOP = "ru.golosdushi.app.action.STOP_JARVIS"
        private const val CHANNEL_ID = "mobile_agent_voice"
        private const val NOTIFICATION_ID = 4401
    }
}
