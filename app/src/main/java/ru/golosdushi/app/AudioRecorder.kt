package ru.golosdushi.app

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Real microphone capture to PCM16 WAV.
 * The recorder does not synthesize, infer, or fabricate audio.
 */
class AudioRecorder(
    private val outputDir: File,
    private val onLevel: (Float) -> Unit = {}
) {
    companion object {
        const val SAMPLE_RATE = 48_000
        private const val CHANNELS = 1
        private const val BITS_PER_SAMPLE = 16
    }

    private var audioRecord: AudioRecord? = null
    private var worker: Thread? = null
    private var rawFile: File? = null
    private var wavFile: File? = null
    private val running = AtomicBoolean(false)
    @Volatile private var paused = false
    @Volatile private var bytesWritten = 0L

    @Synchronized
    fun start(): File {
        check(!running.get()) { "Запись уже запущена" }
        outputDir.mkdirs()
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        check(minBuffer > 0) { "Телефон не поддерживает выбранный режим записи" }

        val stamp = System.currentTimeMillis()
        rawFile = File(outputDir, "recording_$stamp.pcm")
        wavFile = File(outputDir, "Голос_души_$stamp.wav")

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer * 2, 8192)
        )
        check(recorder.state == AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            "Не удалось инициализировать микрофон"
        }

        audioRecord = recorder
        bytesWritten = 0L
        paused = false
        running.set(true)
        recorder.startRecording()

        worker = Thread {
            val buffer = ByteArray(4096)
            try {
                BufferedOutputStream(FileOutputStream(rawFile!!)).use { out ->
                    while (running.get()) {
                        if (paused) {
                            Thread.sleep(40)
                            continue
                        }
                        val count = recorder.read(buffer, 0, buffer.size)
                        if (count > 0) {
                            out.write(buffer, 0, count)
                            bytesWritten += count
                            var sum = 0.0
                            var i = 0
                            while (i + 1 < count) {
                                val sample = ((buffer[i + 1].toInt() shl 8) or
                                    (buffer[i].toInt() and 0xff)).toShort().toInt()
                                sum += sample.toDouble() * sample.toDouble()
                                i += 2
                            }
                            val rms = if (count > 0) kotlin.math.sqrt(sum / (count / 2)) else 0.0
                            onLevel((rms / 32768.0).toFloat().coerceIn(0f, 1f))
                        }
                    }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                try { recorder.stop() } catch (_: Exception) {}
            }
        }.apply { name = "GolosDushiAudioCapture"; start() }

        return wavFile!!
    }

    fun pause() { paused = true }
    fun resume() { paused = false }
    fun isPaused(): Boolean = paused
    fun isRecording(): Boolean = running.get()

    @Synchronized
    fun stop(): File? {
        if (!running.getAndSet(false)) return wavFile?.takeIf { it.exists() }
        paused = false
        val activeRecorder = audioRecord
        try { activeRecorder?.stop() } catch (_: Exception) {}
        val captureThread = worker
        captureThread?.join(5000)
        if (captureThread?.isAlive == true) {
            captureThread.interrupt()
            captureThread.join(1000)
        }
        check(captureThread?.isAlive != true) { "Не удалось безопасно завершить поток записи" }
        worker = null
        activeRecorder?.release()
        audioRecord = null

        val raw = rawFile
        val wav = wavFile
        if (raw == null || wav == null || !raw.exists()) return null
        writeWav(raw, wav, bytesWritten)
        raw.delete()
        return wav
    }

    private fun writeWav(raw: File, wav: File, dataSize: Long) {
        BufferedOutputStream(FileOutputStream(wav)).use { out ->
            out.write("RIFF".toByteArray(Charsets.US_ASCII))
            writeIntLE(out, (36L + dataSize).toInt())
            out.write("WAVE".toByteArray(Charsets.US_ASCII))
            out.write("fmt ".toByteArray(Charsets.US_ASCII))
            writeIntLE(out, 16)
            writeShortLE(out, 1)
            writeShortLE(out, CHANNELS)
            writeIntLE(out, SAMPLE_RATE)
            writeIntLE(out, SAMPLE_RATE * CHANNELS * BITS_PER_SAMPLE / 8)
            writeShortLE(out, CHANNELS * BITS_PER_SAMPLE / 8)
            writeShortLE(out, BITS_PER_SAMPLE)
            out.write("data".toByteArray(Charsets.US_ASCII))
            writeIntLE(out, dataSize.toInt())
            raw.inputStream().use { input -> input.copyTo(out) }
        }
    }

    private fun writeIntLE(out: OutputStream, value: Int) {
        out.write(value and 0xff)
        out.write((value shr 8) and 0xff)
        out.write((value shr 16) and 0xff)
        out.write((value shr 24) and 0xff)
    }

    private fun writeShortLE(out: OutputStream, value: Int) {
        out.write(value and 0xff)
        out.write((value shr 8) and 0xff)
    }
}
