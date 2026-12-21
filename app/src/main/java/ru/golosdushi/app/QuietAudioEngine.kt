package ru.golosdushi.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

enum class QuietSound(val title: String, val description: String) {
    RAIN("Мягкий дождь", "Ровный шелест и капли"),
    OCEAN("Морской прибой", "Медленные волны и мягкий шум"),
    WIND("Ночной ветер", "Низкий спокойный воздушный шум"),
    WHITE_NOISE("Белый шум", "Равномерный нейтральный фон")
}

/** Локальный генератор фоновых звуков. Микрофон не используется. */
object QuietAudioEngine {
    @Volatile private var running = false
    @Volatile private var volume = 0.55f
    private var worker: Thread? = null
    private var track: AudioTrack? = null

    @Synchronized
    fun start(sound: QuietSound, initialVolume: Float) {
        stop()
        volume = initialVolume.coerceIn(0f, 1f)
        val sampleRate = 44100
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        require(minBuffer > 0) { "Аудиоустройство не поддерживает нужный формат" }
        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuffer * 2, 8192))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        require(audioTrack.state == AudioTrack.STATE_INITIALIZED) { "Не удалось открыть аудиовыход" }
        track = audioTrack
        running = true
        audioTrack.play()
        worker = Thread({
            val random = Random(System.nanoTime())
            val buffer = ShortArray(2048)
            var low = 0.0
            var previous = 0.0
            var sampleIndex = 0L
            while (running && !Thread.currentThread().isInterrupted) {
                for (i in buffer.indices) {
                    val white = random.nextDouble(-1.0, 1.0)
                    val time = sampleIndex.toDouble() / sampleRate
                    val value = when (sound) {
                        QuietSound.RAIN -> {
                            low += 0.10 * (white - low)
                            (white - low) * 0.72 + low * 0.08
                        }
                        QuietSound.OCEAN -> {
                            low += 0.012 * (white - low)
                            val swell = 0.18 + 0.72 * (0.5 + 0.5 * sin(2.0 * PI * time / 8.5))
                            low * 2.4 * swell + white * 0.08 * swell
                        }
                        QuietSound.WIND -> {
                            low += 0.025 * (white - low)
                            val gust = 0.45 + 0.35 * sin(2.0 * PI * time / 13.0)
                            low * 1.7 * gust
                        }
                        QuietSound.WHITE_NOISE -> white * 0.42
                    }
                    val softened = value * 0.88 + previous * 0.12
                    previous = softened
                    buffer[i] = (softened * volume * 9000.0).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    sampleIndex++
                }
                val written = audioTrack.write(buffer, 0, buffer.size)
                if (written < 0) break
            }
        }, "QuietRoom-Audio").apply { isDaemon = true; start() }
    }

    fun setVolume(value: Float) {
        volume = value.coerceIn(0f, 1f)
    }

    @Synchronized
    fun stop() {
        running = false
        try { track?.pause() } catch (_: Exception) {}
        try { track?.flush() } catch (_: Exception) {}
        try { track?.stop() } catch (_: Exception) {}
        try { worker?.interrupt() } catch (_: Exception) {}
        try { worker?.join(500) } catch (_: Exception) {}
        try { track?.release() } catch (_: Exception) {}
        track = null
        worker = null
    }
}
