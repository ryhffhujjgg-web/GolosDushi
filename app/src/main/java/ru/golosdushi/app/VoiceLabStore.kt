package ru.golosdushi.app

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class VoiceWord(val word: String, val startSeconds: Double, val endSeconds: Double, val confidence: Double)

data class VoiceFragment(
    val id: String,
    val sessionId: String,
    val timestamp: Long,
    val durationMs: Long,
    val text: String,
    val fileName: String,
    val confidence: Double,
    val words: List<VoiceWord> = emptyList()
)

object VoiceLabStore {
    private fun root(context: Context) = File(context.filesDir, "voice_lab").apply { mkdirs() }
    fun clipsDir(context: Context) = File(context.getExternalFilesDir(null), "Recordings/VoiceLab").apply { mkdirs() }
    private fun index(context: Context) = File(root(context), "fragments.jsonl")

    @Synchronized
    fun add(context: Context, fragment: VoiceFragment) {
        val json = JSONObject()
            .put("id", fragment.id)
            .put("sessionId", fragment.sessionId)
            .put("timestamp", fragment.timestamp)
            .put("durationMs", fragment.durationMs)
            .put("text", fragment.text)
            .put("fileName", fragment.fileName)
            .put("confidence", fragment.confidence)
            .put("words", org.json.JSONArray().apply {
                fragment.words.forEach { word ->
                    put(JSONObject().put("word", word.word).put("start", word.startSeconds)
                        .put("end", word.endSeconds).put("conf", word.confidence))
                }
            })
        index(context).appendText(json.toString() + "\n", Charsets.UTF_8)
    }

    fun all(context: Context): List<VoiceFragment> {
        val file = index(context)
        if (!file.exists()) return emptyList()
        return file.readLines(Charsets.UTF_8).mapNotNull { line ->
            try {
                val j = JSONObject(line)
                VoiceFragment(
                    id = j.optString("id"),
                    sessionId = j.optString("sessionId"),
                    timestamp = j.optLong("timestamp"),
                    durationMs = j.optLong("durationMs"),
                    text = j.optString("text"),
                    fileName = j.optString("fileName"),
                    confidence = j.optDouble("confidence", 0.0),
                    words = (j.optJSONArray("words")?.let { array ->
                        (0 until array.length()).mapNotNull { index ->
                            array.optJSONObject(index)?.let { w ->
                                VoiceWord(w.optString("word"), w.optDouble("start"), w.optDouble("end"), w.optDouble("conf"))
                            }
                        }
                    } ?: emptyList())
                )
            } catch (_: Exception) { null }
        }.sortedByDescending { it.timestamp }
    }

    fun formatTime(timestamp: Long): String =
        SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(Date(timestamp))
}

data class VoiceAnswer(
    val title: String,
    val body: String,
    val evidence: List<VoiceFragment>,
    val isInterpretation: Boolean
)

object VoiceLabAnswerEngine {
    private val stopWords = setOf(
        "это", "как", "что", "где", "когда", "куда", "почему", "зачем", "кто",
        "мне", "меня", "тебя", "его", "ее", "они", "она", "оно", "мы", "вы",
        "и", "а", "но", "или", "да", "нет", "не", "ни", "в", "во", "на", "за",
        "из", "у", "к", "по", "с", "со", "от", "до", "при", "для", "же", "ли",
        "бы", "то", "этот", "эта", "эти", "там", "тут", "здесь", "вот", "уже"
    )

    private fun words(text: String): List<String> =
        Regex("[\\p{L}\\p{N}]+").findAll(text.lowercase(Locale("ru"))
            .replace("ё", "е")).map { it.value }.filter { it.length > 2 && it !in stopWords }.toList()

    fun answer(question: String, fragments: List<VoiceFragment>): VoiceAnswer {
        if (fragments.isEmpty()) return VoiceAnswer(
            "Пока нет материала",
            "Запусти сканирование. Когда микрофон обнаружит разборчивую речь, здесь появятся реальные фрагменты и по ним можно будет задавать вопросы.",
            emptyList(), false
        )
        val q = question.trim().lowercase(Locale("ru")).replace("ё", "е")
        if (q.isBlank()) return VoiceAnswer("Уточни вопрос", "Напиши, что именно нужно найти в сохранённых фрагментах.", emptyList(), false)

        val allWords = fragments.flatMap { words(it.text) }
        val frequencies = allWords.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
        val latest = fragments.sortedByDescending { it.timestamp }
        val asksRepeated = listOf("повтор", "чаще", "часто", "повторял").any { q.contains(it) }
        val asksLatest = listOf("послед", "недав", "сейчас", "свеж").any { q.contains(it) }

        if (asksLatest) {
            val evidence = latest.take(5)
            return VoiceAnswer(
                "Последние распознанные фрагменты",
                evidence.joinToString("\n\n") { formatEvidence(it) },
                evidence, false
            )
        }

        if (asksRepeated) {
            if (frequencies.isEmpty()) return VoiceAnswer("Повторы не найдены", "В распознанном тексте пока недостаточно слов для подсчёта.", emptyList(), false)
            val top = frequencies.take(10)
            val body = top.joinToString("\n") { it.key + " — " + it.value + " раз(а)" }
            val evidence = fragments.filter { f -> top.any { f.text.lowercase(Locale("ru")).replace("ё", "е").contains(it.key) } }.take(8)
            return VoiceAnswer("Часто встречающиеся слова", body, evidence, false)
        }

        val queryWords = words(q)
        val matching = if (queryWords.isEmpty()) emptyList() else fragments.filter { f ->
            val fw = words(f.text).toSet()
            queryWords.any { it in fw }
        }.take(12)
        if (matching.isNotEmpty()) {
            val exact = matching.joinToString("\n\n") { formatEvidence(it) }
            val note = if (queryWords.size == 1) "Найдены фрагменты, в которых встречается искомое слово." else
                "Найдены фрагменты с одним или несколькими значимыми словами из вопроса. Это поиск совпадений, а не доказательство смысловой связи."
            return VoiceAnswer("Найденные совпадения", note + "\n\n" + exact, matching, false)
        }

        val top = frequencies.take(6)
        if (top.isEmpty()) return VoiceAnswer(
            "Недостаточно данных",
            "В имеющихся фрагментах пока нет достаточно разборчивых слов для интерпретации.",
            emptyList(), true
        )
        val evidence = fragments.take(8)
        return VoiceAnswer(
            "Осторожная интерпретация",
            "В записях чаще всего встречаются слова: " +
                top.joinToString(", ") { it.key + " (" + it.value + ")" } +
                ". Это статистика распознанного текста. Она сама по себе не устанавливает тему разговора и не доказывает, что фрагменты адресованы тебе. Для более точного вывода нужны более длинные и разборчивые фразы.",
            evidence, true
        )
    }

    private fun formatEvidence(fragment: VoiceFragment): String =
        VoiceLabStore.formatTime(fragment.timestamp) + " · " +
            String.format(Locale.getDefault(), "%.0f%%", fragment.confidence * 100.0) +
            "\n«" + fragment.text + "»"
}
