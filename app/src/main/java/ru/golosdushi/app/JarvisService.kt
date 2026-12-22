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
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Reuses one SpeechRecognizer instance between utterances to reduce microphone handoffs.
 * Android speech recognition detects the wake phrase; Gemini interprets each command.
 */
class JarvisService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var waitingForCommand = false
    private var processing = false
    private var restarting = false
    private var ttsReady = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                tts?.language = Locale("ru", "RU")
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) = Unit
                    override fun onDone(id: String?) {
                        handler.post {
                            if (id == ANSWER_UTTERANCE) {
                                processing = false
                                scheduleRestart(250)
                            }
                        }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) {
                        handler.post {
                            if (id == ANSWER_UTTERANCE) {
                                processing = false
                                scheduleRestart(250)
                            }
                        }
                    }
                    override fun onError(id: String?, errorCode: Int) = onError(id)
                })
            }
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
        if (recognizer == null) createRecognizer()
        startRecognition()
        return START_STICKY
    }

    private fun createRecognizer() {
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
                    if (!processing) scheduleRestart(
                        if (error == SpeechRecognizer.ERROR_NO_MATCH ||
                            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) 250 else 700
                    )
                }
            })
        }
    }

    private fun startRecognition() {
        if (processing || restarting) return
        val speech = recognizer ?: run {
            createRecognizer()
            recognizer
        } ?: return
        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 600L)
        }
        runCatching { speech.startListening(request) }
            .onFailure { scheduleRestart(700) }
    }

    private fun handleRecognizedText(text: String) {
        val phrase = text.trim()
        if (phrase.isBlank()) {
            scheduleRestart(250)
            return
        }

        if (!waitingForCommand) {
            val normalized = phrase.lowercase(Locale.ROOT).replace("ё", "е")
            val wakeRegex = Regex("(джарвис|джарвес|жарвис|jarvis)")
            val match = wakeRegex.find(normalized)
            if (match == null) {
                scheduleRestart(250)
                return
            }
            val remainder = phrase.substring(match.range.last + 1).trim().trim(',', '.', '!', '?', ':', ';')
            if (remainder.isBlank()) {
                waitingForCommand = true
                updateNotification("Джарвис активирован — говорите поручение")
                scheduleRestart(250)
            } else {
                processCommand(remainder)
            }
            return
        }

        waitingForCommand = false
        processCommand(phrase)
    }

    private fun processCommand(phrase: String) {
        waitingForCommand = false
        processing = true
        updateNotification("Передаю поручение Gemini")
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
            updateNotification("Ответ готов")
            speakAnswer(answer)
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

    private fun speakAnswer(text: String) {
        if (text.isBlank() || !ttsReady || tts == null) {
            processing = false
            scheduleRestart(250)
            return
        }
        val result = tts?.speak(text.take(1800), TextToSpeech.QUEUE_FLUSH, null, ANSWER_UTTERANCE)
        if (result == TextToSpeech.ERROR) {
            processing = false
            scheduleRestart(250)
        }
    }

    private fun speak(text: String) {
        if (text.isNotBlank()) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis-notice")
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
        runCatching { recognizer?.cancel() }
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
        private const val ANSWER_UTTERANCE = "jarvis-answer"
    }
}
