package ru.golosdushi.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.ArrayDeque
import java.util.Locale
import kotlin.math.sqrt

class VoiceLabService : Service() {
    companion object {
        const val ACTION_START = "ru.golosdushi.voicelab.START"
        const val ACTION_STOP = "ru.golosdushi.voicelab.STOP"
        const val ACTION_PAUSE = "ru.golosdushi.voicelab.PAUSE"
        const val ACTION_RESUME = "ru.golosdushi.voicelab.RESUME"
        const val EVENT = "ru.golosdushi.voicelab.EVENT"
        const val EXTRA_STATE = "state"
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_LEVEL = "level"
        const val EXTRA_COUNT = "count"
        const val EXTRA_FULL_ARCHIVE = "full_archive"
        private const val CHANNEL_ID = "golos_voice_lab"
        private const val NOTIFICATION_ID = 4110
        private const val SAMPLE_RATE = 16000
        private const val FRAME_BYTES = 3200 // 100 ms, PCM16 mono
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    @Volatile private var paused = false
    @Volatile private var recorder: AudioRecord? = null
    private var startedAt = 0L
    private var autoStopAt = 0L
    private var sessionId = ""
    private var fullArchive = false
    private var fragmentCount = 0
    private var model: Model? = null
    private var rawArchive: File? = null
    private var archiveStream: BufferedOutputStream? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startSession(intent)
            ACTION_STOP -> stopSession("Сканирование остановлено пользователем")
            ACTION_PAUSE -> {
                paused = true
                publish("paused", "Сканирование приостановлено")
                updateNotification("Сканирование приостановлено")
            }
            ACTION_RESUME -> {
                paused = false
                publish("scanning", "Сканирование продолжается")
                updateNotification("Идёт анализ звука")
            }
        }
        return START_NOT_STICKY
    }

    private fun startSession(intent: Intent) {
        if (running) return
        createChannel()
        startForeground(NOTIFICATION_ID, notification("Подготовка русской модели…"))
        running = true
        paused = false
        fragmentCount = 0
        startedAt = System.currentTimeMillis()
        sessionId = startedAt.toString()
        fullArchive = intent.getBooleanExtra(EXTRA_FULL_ARCHIVE, false)
        val minutes = getSharedPreferences("settings", MODE_PRIVATE).getInt("stop_minutes", 0)
        autoStopAt = if (minutes > 0) startedAt + minutes * 60_000L else 0L
        publish("preparing", "Подготовка автономного распознавания речи…")
        scope.launch {
            try {
                val modelDir = SpeechTranscriber.ensureModelReady(applicationContext) { message ->
                    publish("preparing", message)
                    updateNotification(message)
                }
                if (!running) {
                    stopResources()
                    main.post { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
                    return@launch
                }
                model = Model(modelDir.absolutePath)
                runCapture()
            } catch (e: Exception) {
                publish("error", "Не удалось запустить лабораторию: " + (e.message ?: "ошибка распознавания"))
                running = false
                stopResources()
                main.post { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
            }
        }
    }

    private fun runCapture() {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        check(minBuffer > 0) { "Телефон не поддерживает запись PCM 16 кГц" }
        val audio = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer * 2, FRAME_BYTES * 4)
        )
        check(audio.state == AudioRecord.STATE_INITIALIZED) {
            audio.release()
            "Не удалось открыть микрофон"
        }
        recorder = audio
        if (fullArchive) {
            val archiveDir = File(VoiceLabStore.clipsDir(this), "Полные_сеансы").apply { mkdirs() }
            rawArchive = File(archiveDir, "Сеанс_" + sessionId + ".pcm")
            archiveStream = BufferedOutputStream(FileOutputStream(rawArchive!!))
        }
        audio.startRecording()
        publish("scanning", "Микрофон активен. Идёт обнаружение речи.")
        updateNotification("Идёт анализ звука через микрофон")

        val preRoll = ArrayDeque<ByteArray>()
        val segment = ArrayList<ByteArray>()
        var speechFrames = 0
        var silenceFrames = 0
        var segmentRecognizer: Recognizer? = null
        var lastPartialAt = 0L
        var lastLevelBroadcast = 0L
        val buffer = ByteArray(FRAME_BYTES)
        val threshold = 0.012
        try {
            while (running) {
                if (autoStopAt > 0 && System.currentTimeMillis() >= autoStopAt) {
                    running = false
                    break
                }
                val count = audio.read(buffer, 0, buffer.size)
                if (count <= 0) continue
                val frame = buffer.copyOf(count)
                if (!paused) {
                    archiveStream?.write(frame)
                    val rms = calculateRms(frame)
                    val now = System.currentTimeMillis()
                    if (now - lastLevelBroadcast >= 300) {
                        publish("scanning", "Сканирование звука", level = (rms * 5.0).toFloat().coerceIn(0f, 1f))
                        lastLevelBroadcast = now
                    }
                    if (segment.isEmpty()) {
                        if (rms >= threshold) {
                            segmentRecognizer = Recognizer(model ?: error("Модель распознавания не загружена"), SAMPLE_RATE.toFloat()).apply { setWords(true) }
                            while (preRoll.isNotEmpty()) {
                                val prior = preRoll.removeFirst()
                                segment.add(prior)
                                segmentRecognizer?.acceptWaveForm(prior, prior.size)
                            }
                            segment.add(frame)
                            segmentRecognizer?.acceptWaveForm(frame, frame.size)
                            speechFrames = 1
                            silenceFrames = 0
                            lastPartialAt = now
                        } else {
                            preRoll.addLast(frame)
                            while (preRoll.size > 3) preRoll.removeFirst()
                        }
                    } else {
                        segment.add(frame)
                        segmentRecognizer?.acceptWaveForm(frame, frame.size)
                        if (now - lastPartialAt >= 700) {
                            val partial = try {
                                JSONObject(segmentRecognizer?.partialResult ?: "{}").optString("partial").trim()
                            } catch (_: Exception) { "" }
                            if (partial.isNotBlank()) publish("partial", partial)
                            lastPartialAt = now
                        }
                        if (rms >= threshold) {
                            speechFrames++
                            silenceFrames = 0
                        } else {
                            silenceFrames++
                        }
                        if (silenceFrames >= 8 || segment.size >= 200) {
                            processSegment(segment, speechFrames, segmentRecognizer)
                            segmentRecognizer = null
                            segment.clear()
                            preRoll.clear()
                            speechFrames = 0
                            silenceFrames = 0
                        }
                    }
                }
            }
            if (segment.isNotEmpty()) processSegment(segment, speechFrames, segmentRecognizer)
            else try { segmentRecognizer?.close() } catch (_: Exception) {}
        } finally {
            try { audio.stop() } catch (_: Exception) {}
            audio.release()
            recorder = null
            try { archiveStream?.flush(); archiveStream?.close() } catch (_: Exception) {}
            archiveStream = null
            finishFullArchive()
            stopResources()
            publish("stopped", "Сеанс завершён. Сохранено речевых фрагментов: " + fragmentCount, count = fragmentCount)
            main.post { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
        }
    }

    private fun processSegment(frames: List<ByteArray>, activeFrames: Int, recognizer: Recognizer?) {
        if (activeFrames < 3) {
            try { recognizer?.close() } catch (_: Exception) {}
            return
        }
        val bytes = ByteArrayOutputStream()
        frames.forEach { bytes.write(it) }
        val pcm = bytes.toByteArray()
        if (pcm.size < SAMPLE_RATE * 2 / 2) return
        val activeRecognizer = recognizer ?: return
        var resultJson = "{}"
        try {
            resultJson = activeRecognizer.finalResult
        } finally {
            activeRecognizer.close()
        }
        val parsedResult = JSONObject(resultJson)
        val text = parsedResult.optString("text").trim()
        if (text.isBlank()) return
        val resultWords = parsedResult.optJSONArray("result")
        val wordDetails = if (resultWords == null) emptyList() else (0 until resultWords.length()).mapNotNull { i ->
            resultWords.optJSONObject(i)?.let { word ->
                VoiceWord(word.optString("word"), word.optDouble("start"), word.optDouble("end"), word.optDouble("conf"))
            }
        }
        val confidence = if (resultWords == null || resultWords.length() == 0) 0.0 else {
            var sum = 0.0
            for (i in 0 until resultWords.length()) {
                sum += resultWords.optJSONObject(i)?.optDouble("conf", 0.0) ?: 0.0
            }
            (sum / resultWords.length()).coerceIn(0.0, 1.0)
        }

        val stamp = System.currentTimeMillis()
        val fileName = "Фрагмент_" + stamp + ".wav"
        val clip = File(VoiceLabStore.clipsDir(this), fileName)
        writeWav(clip, pcm)
        val fragment = VoiceFragment(
            id = stamp.toString(),
            sessionId = sessionId,
            timestamp = stamp,
            durationMs = pcm.size * 1000L / (SAMPLE_RATE * 2L),
            text = text,
            fileName = fileName,
            confidence = confidence,
            words = wordDetails
        )
        VoiceLabStore.add(this, fragment)
        fragmentCount++
        publish("fragment", text, count = fragmentCount)
        updateNotification("Распознано фрагментов: " + fragmentCount)
    }

    private fun finishFullArchive() {
        val raw = rawArchive ?: return
        if (!raw.exists() || raw.length() == 0L) return
        val wav = File(raw.parentFile, raw.nameWithoutExtension + ".wav")
        try {
            BufferedOutputStream(FileOutputStream(wav)).use { out ->
                writeHeader(out, raw.length())
                raw.inputStream().use { it.copyTo(out) }
            }
            raw.delete()
            publish("archive", "Полный аудиоархив сохранён: " + wav.name)
        } catch (e: Exception) {
            publish("warning", "Не удалось завершить полный архив: " + (e.message ?: "ошибка"))
        }
        rawArchive = null
    }

    private fun writeWav(file: File, pcm: ByteArray) {
        BufferedOutputStream(FileOutputStream(file)).use { out ->
            writeHeader(out, pcm.size.toLong())
            out.write(pcm)
        }
    }

    private fun writeHeader(out: java.io.OutputStream, dataSize: Long) {
        fun intLe(v: Int) {
            out.write(v and 255); out.write((v shr 8) and 255)
            out.write((v shr 16) and 255); out.write((v shr 24) and 255)
        }
        fun shortLe(v: Int) { out.write(v and 255); out.write((v shr 8) and 255) }
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        intLe((36L + dataSize).toInt())
        out.write("WAVEfmt ".toByteArray(Charsets.US_ASCII))
        intLe(16); shortLe(1); shortLe(1); intLe(SAMPLE_RATE)
        intLe(SAMPLE_RATE * 2); shortLe(2); shortLe(16)
        out.write("data".toByteArray(Charsets.US_ASCII))
        intLe(dataSize.toInt())
    }

    private fun calculateRms(bytes: ByteArray): Double {
        var sum = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < bytes.size) {
            val value = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 255)).toShort().toInt()
            sum += value.toDouble() * value
            samples++
            i += 2
        }
        return if (samples == 0) 0.0 else sqrt(sum / samples) / 32768.0
    }

    private fun stopSession(message: String) {
        if (!running) return
        running = false
        try { recorder?.stop() } catch (_: Exception) {}
        publish("stopping", message)
    }

    private fun stopResources() {
        try { archiveStream?.close() } catch (_: Exception) {}
        archiveStream = null
        try { model?.close() } catch (_: Exception) {}
        model = null
    }

    private fun publish(state: String, message: String, level: Float? = null, count: Int? = null) {
        val event = Intent(EVENT).setPackage(packageName)
            .putExtra(EXTRA_STATE, state).putExtra(EXTRA_MESSAGE, message)
        if (level != null) event.putExtra(EXTRA_LEVEL, level)
        if (count != null) event.putExtra(EXTRA_COUNT, count)
        sendBroadcast(event)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Лаборатория голосов", NotificationManager.IMPORTANCE_LOW)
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
            .setContentTitle("Голос души · Лаборатория голосов")
            .setContentText(message)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    override fun onDestroy() {
        running = false
        try { recorder?.stop() } catch (_: Exception) {}
        stopResources()
        scope.cancel()
        super.onDestroy()
    }
}
