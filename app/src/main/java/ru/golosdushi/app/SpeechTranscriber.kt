package ru.golosdushi.app

import android.content.Context
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object SpeechTranscriber {
    private const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip"
    private const val MODEL_DIR = "vosk-model-small-ru-0.22"

    fun modelDirectory(context: Context): File = File(context.filesDir, MODEL_DIR)

    suspend fun ensureModelReady(context: Context, onProgress: (String) -> Unit = {}): File =
        withContext(Dispatchers.IO) {
            val modelDirectory = modelDirectory(context)
            if (!isModelReady(modelDirectory)) {
                val zipFile = File(context.cacheDir, "$MODEL_DIR.zip")
                onProgress("Загрузка русской модели распознавания…")
                downloadModel(zipFile) { downloaded, total ->
                    onProgress(if (total > 0) "Загрузка модели: " + (downloaded / 1024 / 1024) +
                        " из " + (total / 1024 / 1024) + " МБ" else
                        "Загружено: " + (downloaded / 1024 / 1024) + " МБ")
                }
                onProgress("Распаковка модели…")
                if (modelDirectory.exists()) modelDirectory.deleteRecursively()
                modelDirectory.mkdirs()
                unzipModel(zipFile, modelDirectory)
                zipFile.delete()
                check(isModelReady(modelDirectory)) {
                    "Русская модель распаковалась некорректно. Повторите загрузку."
                }
            }
            modelDirectory
        }

    suspend fun transcribe(context: Context, wavFile: File, onProgress: (String) -> Unit): String =
        withContext(Dispatchers.IO) {
            val modelDirectory = File(context.filesDir, MODEL_DIR)
            if (!isModelReady(modelDirectory)) {
                val zipFile = File(context.cacheDir, "$MODEL_DIR.zip")
                onProgress("Загрузка русской модели распознавания (около 45 МБ)…")
                downloadModel(zipFile) { downloaded, total ->
                    onProgress(if (total > 0) "Загрузка модели: " + (downloaded / 1024 / 1024) +
                        " из " + (total / 1024 / 1024) + " МБ" else
                        "Загружено: " + (downloaded / 1024 / 1024) + " МБ")
                }
                onProgress("Распаковка модели…")
                if (modelDirectory.exists()) modelDirectory.deleteRecursively()
                modelDirectory.mkdirs()
                unzipModel(zipFile, modelDirectory)
                zipFile.delete()
                check(isModelReady(modelDirectory)) { "Модель распаковалась некорректно. Попробуйте загрузить её ещё раз." }
            }

            onProgress("Подготовка аудиозаписи…")
            val audio = readWavAs16kMono(wavFile)
            onProgress("Распознавание речи…")
            val model = Model(modelDirectory.absolutePath)
            try {
                val recognizer = Recognizer(model, 16000.0f)
                try {
                    val parts = StringBuilder()
                    val chunkSize = 8000
                    var offset = 0
                    while (offset < audio.size) {
                        val length = minOf(chunkSize, audio.size - offset)
                        val chunk = audio.copyOfRange(offset, offset + length)
                        if (recognizer.acceptWaveForm(chunk, chunk.size)) {
                            val text = JSONObject(recognizer.result).optString("text").trim()
                            if (text.isNotEmpty()) {
                                if (parts.isNotEmpty()) parts.append(' ')
                                parts.append(text)
                            }
                        }
                        offset += length
                        if (offset % 160000 < chunkSize) onProgress("Распознано аудио: " + (offset / 32000) + " с")
                    }
                    val last = JSONObject(recognizer.finalResult).optString("text").trim()
                    if (last.isNotEmpty()) {
                        if (parts.isNotEmpty()) parts.append(' ')
                        parts.append(last)
                    }
                    parts.toString().trim()
                } finally { recognizer.close() }
            } finally { model.close() }
        }

    private fun isModelReady(dir: File): Boolean =
        File(dir, "am").exists() && File(dir, "conf").exists() && File(dir, "graph").exists()

    private fun downloadModel(destination: File, progress: (Long, Long) -> Unit) {
        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = true
            requestMethod = "GET"
        }
        try {
            connection.connect()
            check(connection.responseCode in 200..299) { "Не удалось загрузить модель: HTTP " + connection.responseCode }
            val total = connection.contentLengthLong
            var copied = 0L
            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        copied += count
                        progress(copied, total)
                    }
                    output.fd.sync()
                }
            }
        } finally { connection.disconnect() }
    }

    private fun unzipModel(zipFile: File, destination: File) {
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zip ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val entry = zip.nextEntry ?: break
                val normalized = entry.name.replace('\\', '/')
                val parts = normalized.split('/').filter { it.isNotBlank() }
                val relative = if (parts.size > 1) parts.drop(1).joinToString("/") else parts.firstOrNull().orEmpty()
                if (relative.isNotEmpty()) {
                    val out = File(destination, relative)
                    check(out.canonicalPath.startsWith(destination.canonicalPath + File.separator)) {
                        "Некорректный путь в архиве модели"
                    }
                    if (entry.isDirectory) out.mkdirs() else {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { output ->
                            while (true) {
                                val count = zip.read(buffer)
                                if (count <= 0) break
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                }
                zip.closeEntry()
            }
        }
    }

    private fun readWavAs16kMono(file: File): ByteArray {
        val bytes = file.readBytes()
        require(bytes.size >= 44 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE") { "Файл не является WAV." }
        val channels = u16(bytes, 22)
        val sampleRate = i32(bytes, 24)
        val bits = u16(bytes, 34)
        require(channels == 1 && bits == 16 && sampleRate > 0) {
            "Для расшифровки нужен WAV PCM 16 бит, моно."
        }
        var position = 12
        var dataOffset = -1
        var dataLength = 0
        while (position + 8 <= bytes.size) {
            val size = i32(bytes, position + 4).coerceAtLeast(0)
            if (String(bytes, position, 4, Charsets.US_ASCII) == "data") {
                dataOffset = position + 8
                dataLength = minOf(size, bytes.size - dataOffset)
                break
            }
            position += 8 + size + (size and 1)
        }
        require(dataOffset >= 0 && dataLength >= 2) { "В WAV не найден аудиоблок data." }
        val sampleCount = dataLength / 2
        val samples = ShortArray(sampleCount)
        for (i in 0 until sampleCount) {
            val p = dataOffset + i * 2
            samples[i] = ((bytes[p + 1].toInt() shl 8) or (bytes[p].toInt() and 255)).toShort()
        }
        val targetCount = (sampleCount.toLong() * 16000L / sampleRate).toInt().coerceAtLeast(1)
        val output = ByteArray(targetCount * 2)
        for (i in 0 until targetCount) {
            val sourcePosition = i.toDouble() * sampleRate / 16000.0
            val left = sourcePosition.toInt().coerceIn(0, sampleCount - 1)
            val right = (left + 1).coerceAtMost(sampleCount - 1)
            val fraction = sourcePosition - left
            val value = (samples[left] * (1.0 - fraction) + samples[right] * fraction)
                .toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            output[i * 2] = (value and 255).toByte()
            output[i * 2 + 1] = ((value shr 8) and 255).toByte()
        }
        return output
    }

    private fun u16(b: ByteArray, p: Int): Int =
        (b[p].toInt() and 255) or ((b[p + 1].toInt() and 255) shl 8)
    private fun i32(b: ByteArray, p: Int): Int =
        (b[p].toInt() and 255) or ((b[p + 1].toInt() and 255) shl 8) or
            ((b[p + 2].toInt() and 255) shl 16) or (b[p + 3].toInt() shl 24)
}
