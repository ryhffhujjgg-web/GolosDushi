package ru.golosdushi.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class GeminiClient {
    fun ask(
        apiKey: String,
        prompt: String,
        executeAction: (String, JSONObject) -> String
    ): String {
        val contents = JSONArray().put(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", prompt)))
        )
        val actionResults = mutableListOf<String>()
        val executedCalls = mutableSetOf<String>()

        // Agent loop: model -> tools -> observed results -> model.
        // Bound the loop so a malformed tool plan cannot run forever.
        repeat(MAX_AGENT_STEPS) {
            val response = post(apiKey, baseRequest().put("contents", contents))
            val candidate = response.optJSONArray("candidates")?.optJSONObject(0)
                ?: return actionResults.lastOrNull()
                    ?: "Gemini не вернул ответ."

            val candidateContent = candidate.optJSONObject("content")
                ?: return extractText(candidate).ifBlank {
                    actionResults.lastOrNull() ?: "Gemini вернул пустой ответ."
                }
            val parts = candidateContent.optJSONArray("parts") ?: JSONArray()
            val functionResponses = JSONArray()
            var callsInThisStep = 0

            for (index in 0 until parts.length()) {
                val functionCall = parts.optJSONObject(index)?.optJSONObject("functionCall") ?: continue
                val name = functionCall.optString("name").trim()
                if (name.isBlank()) continue
                val args = functionCall.optJSONObject("args") ?: JSONObject()
                val callFingerprint = name + ":" + args.toString()
                if (!executedCalls.add(callFingerprint)) {
                    functionResponses.put(functionResponse(name, "Повтор такого же вызова в рамках поручения остановлен."))
                    callsInThisStep++
                    continue
                }

                val result = runCatching { executeAction(name, args) }
                    .getOrElse { "Действие не выполнено: ${it.localizedMessage ?: it.javaClass.simpleName}" }
                actionResults.add("$name: $result")
                functionResponses.put(functionResponse(name, result))
                callsInThisStep++
            }

            if (callsInThisStep == 0) {
                val finalText = extractText(candidate).trim()
                return finalText.ifBlank {
                    actionResults.lastOrNull() ?: "Gemini вернул пустой ответ."
                }
            }

            // Preserve the model's function-call turn, then return tool observations
            // as a separate user turn, exactly as required by Gemini function calling.
            contents.put(candidateContent)
            contents.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", functionResponses)
            )
        }

        return actionResults.lastOrNull()
            ?: "Остановил выполнение: превышено число шагов агента."
    }

    private fun functionResponse(name: String, result: String): JSONObject {
        return JSONObject().put(
            "functionResponse",
            JSONObject()
                .put("name", name)
                .put("response", JSONObject().put("result", result))
        )
    }

    private fun baseRequest(): JSONObject {
        val declarations = JSONArray()
            .put(
                JSONObject()
                    .put("name", "launch_app")
                    .put("description", "Открывает установленное на телефоне приложение по его названию. Используй, когда пользователь просит открыть или запустить приложение.")
                    .put(
                        "parameters",
                        JSONObject()
                            .put("type", "OBJECT")
                            .put(
                                "properties",
                                JSONObject().put(
                                    "app_name",
                                    JSONObject().put("type", "STRING").put("description", "Название приложения, например Telegram, YouTube, Spotify или Яндекс Музыка.")
                                )
                            )
                            .put("required", JSONArray().put("app_name"))
                    )
            )
            .put(
                JSONObject()
                    .put("name", "open_website")
                    .put("description", "Открывает веб-сайт в браузере.")
                    .put(
                        "parameters",
                        JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", JSONObject().put("url", JSONObject().put("type", "STRING").put("description", "Адрес сайта.")))
                            .put("required", JSONArray().put("url"))
                    )
            )
            .put(
                JSONObject()
                    .put("name", "search_web")
                    .put("description", "Открывает поиск Google по запросу пользователя.")
                    .put(
                        "parameters",
                        JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", JSONObject().put("query", JSONObject().put("type", "STRING").put("description", "Что найти в интернете.")))
                            .put("required", JSONArray().put("query"))
                    )
            )
            .put(
                JSONObject()
                    .put("name", "search_youtube")
                    .put("description", "Ищет видео или музыку непосредственно в YouTube. Используй вместе с launch_app, если пользователь просит открыть YouTube и найти/включить что-либо.")
                    .put(
                        "parameters",
                        JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", JSONObject().put("query", JSONObject().put("type", "STRING").put("description", "Поисковая фраза для YouTube.")))
                            .put("required", JSONArray().put("query"))
                    )
            )
            .put(
                JSONObject()
                    .put("name", "open_settings")
                    .put("description", "Открывает соответствующий раздел системных настроек Android.")
                    .put(
                        "parameters",
                        JSONObject()
                            .put("type", "OBJECT")
                            .put(
                                "properties",
                                JSONObject().put(
                                    "section",
                                    JSONObject()
                                        .put("type", "STRING")
                                        .put("enum", JSONArray().put("wifi").put("bluetooth").put("sound").put("display").put("location").put("general"))
                                )
                            )
                            .put("required", JSONArray().put("section"))
                    )
            )

            .put(JSONObject().put("name", "device_info").put("description", "Показывает модель телефона, версию Android, заряд, ОЗУ и свободное хранилище.").put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject())))
            .put(JSONObject().put("name", "list_apps").put("description", "Показывает приложения, которые Android разрешает запускать. Можно передать фильтр по названию.").put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject().put("filter", JSONObject().put("type", "STRING")))))
            .put(JSONObject().put("name", "set_volume").put("description", "Устанавливает громкость мультимедиа от 0 до 100 процентов.").put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject().put("level", JSONObject().put("type", "INTEGER"))).put("required", JSONArray().put("level"))))

        return JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "text",
                            "Ты — ИИ-мозг Android-помощника MobileAgent. Отвечай по-русски. " +
                                "Если пользователь просит открыть приложение, сайт, выполнить поиск или открыть системные настройки, обязательно вызови подходящую функцию. " +
                                "Любой запрос найти видео, музыку, клип, ролик или канал на YouTube направляй в search_youtube, передавая только предмет поиска без слов «найди» и «на YouTube». Не открывай пустую страницу YouTube и не запускай YouTube вместо поиска. " +
                                "Если пользователь просит найти что-либо в интернете без уточнения YouTube, используй search_web. Если пользователь называет конкретный сайт и просит открыть его, используй open_website только с реальным URL; не пытайся имитировать ввод текста в адресную строку браузера. " +
                                "Не говори, что действие выполнено, пока не получишь результат функции. " +
                                "Используй device_info для сведений о телефоне, list_apps для списка приложений и set_volume для изменения громкости. Для одного поручения можно вызвать несколько безопасных функций. Не выдумывай действия, которых нет среди функций. Запросы на отправку сообщений, оплату, покупки, удаление данных " +
                                "и передачу личной информации не выполняй: объясни, что такие действия потребуют отдельного безопасного подтверждения."
                        )
                    )
                )
            )
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", declarations)))
            .put(
                "toolConfig",
                JSONObject().put(
                    "functionCallingConfig",
                    JSONObject().put("mode", "AUTO")
                )
            )
            .put(
                "generationConfig",
                JSONObject().put("temperature", 0.2).put("maxOutputTokens", 700)
            )
    }

    private fun post(apiKey: String, body: JSONObject): JSONObject {
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 30000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("x-goog-api-key", apiKey)
        }

        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(responseText) }.getOrNull()

            if (status !in 200..299) {
                val message = json?.optJSONObject("error")?.optString("message")
                    ?.takeIf { it.isNotBlank() } ?: "HTTP $status"
                val hint = when (status) {
                    400, 401 -> "Gemini не принял ключ или запрос: $message"
                    403 -> "Google отказал в доступе. Проверь доступность API для проекта: $message"
                    404 -> "Модель недоступна для проекта: $message"
                    429 -> "Достигнут лимит запросов Gemini. Если используешь бесплатный уровень, повтори позже. Не подключай Cloud Billing, если не хочешь расходов: $message"
                    else -> "Ошибка Gemini (HTTP $status): $message"
                }
                throw IllegalStateException(hint)
            }
            return json ?: throw IllegalStateException("Gemini вернул некорректный JSON.")
        } finally {
            connection.disconnect()
        }
    }

    private fun extractText(candidate: JSONObject): String {
        val parts = candidate.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        return buildString {
            for (i in 0 until parts.length()) {
                val text = parts.optJSONObject(i)?.optString("text").orEmpty()
                if (text.isNotBlank()) {
                    if (isNotEmpty()) append("\n")
                    append(text)
                }
            }
        }
    }

    companion object {
        private const val MODEL = "gemini-3.5-flash-lite"
        private const val MAX_AGENT_STEPS = 4
    }
}
