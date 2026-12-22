package ru.golosdushi.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class GeminiClient {
    fun ask(apiKey: String, prompt: String): String {
        val endpoint =
            "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"
        val body = JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    org.json.JSONArray().put(
                        JSONObject().put(
                            "text",
                            "Ты — ИИ-мозг Android-помощника MobileAgent. Отвечай по-русски, кратко и точно. " +
                                "Пока ты только отвечаешь текстом и не можешь выполнять действия на телефоне. " +
                                "Не утверждай, что выполнил действие, если инструмент ещё не был вызван."
                        )
                    )
                )
            )
            .put(
                "contents",
                org.json.JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put(
                            "parts",
                            org.json.JSONArray().put(JSONObject().put("text", prompt))
                        )
                )
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.3)
                    .put("maxOutputTokens", 700)
            )

        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 30000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("x-goog-api-key", apiKey)
        }

        return try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(responseText) }.getOrNull()

            if (status !in 200..299) {
                val message = json?.optJSONObject("error")?.optString("message")
                    ?.takeIf { it.isNotBlank() }
                    ?: "HTTP $status"
                return when (status) {
                    400, 401 -> "Gemini не принял ключ или запрос: $message"
                    403 -> "Google отказал в доступе. Возможно, бесплатный уровень API недоступен для этого проекта: $message"
                    404 -> "Выбранная модель недоступна для проекта: $message"
                    429 -> "Достигнут лимит запросов Gemini. Если проект работает на бесплатном уровне, повторите позже. Не подключайте Cloud Billing, если не хотите расходов: $message"
                    else -> "Ошибка Gemini (HTTP $status): $message"
                }
            }

            val candidates = json?.optJSONArray("candidates")
            val parts = candidates?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
            val answer = buildString {
                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        val part = parts.optJSONObject(i)
                        val text = part?.optString("text").orEmpty()
                        if (text.isNotBlank()) {
                            if (isNotEmpty()) append("\n")
                            append(text)
                        }
                    }
                }
            }
            answer.ifBlank { "Gemini ответил, но текст ответа не найден." }
        } catch (e: Exception) {
            "Не удалось связаться с Gemini: ${e.localizedMessage ?: "проверь интернет-соединение"}"
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        // Stable, cost-efficient model listed in Google's current model catalog.
        private const val MODEL = "gemini-3.5-flash-lite"
    }
}
