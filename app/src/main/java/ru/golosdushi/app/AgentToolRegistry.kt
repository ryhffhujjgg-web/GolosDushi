package ru.golosdushi.app

import org.json.JSONArray
import org.json.JSONObject

/**
 * Single source of truth for the tools exposed to Gemini and supported by the executor.
 * Keep declarations here; execution remains isolated in AgentActionExecutor.
 */
object AgentToolRegistry {
    private val toolNames = setOf(
        "launch_app",
        "open_website",
        "search_web",
        "search_youtube",
        "open_settings",
        "device_info",
        "list_apps",
        "set_volume"
    )

    fun isKnown(name: String): Boolean = name in toolNames

    fun declarations(): JSONArray {
        val declarations = JSONArray()
            .put(
                JSONObject()
                    .put("name", "launch_app")
                    .put("description", "Открывает установленное на телефоне приложение по его названию.")
                    .put("parameters", objectSchema(
                        JSONObject().put("app_name", stringProperty("Название приложения.")),
                        "app_name"
                    ))
            )
            .put(
                JSONObject()
                    .put("name", "open_website")
                    .put("description", "Открывает конкретный веб-сайт в браузере.")
                    .put("parameters", objectSchema(
                        JSONObject().put("url", stringProperty("Полный адрес сайта, например https://example.com.")),
                        "url"
                    ))
            )
            .put(
                JSONObject()
                    .put("name", "search_web")
                    .put("description", "Ищет информацию в интернете через Google.")
                    .put("parameters", objectSchema(
                        JSONObject().put("query", stringProperty("Поисковый запрос.")),
                        "query"
                    ))
            )
            .put(
                JSONObject()
                    .put("name", "search_youtube")
                    .put("description", "Ищет видео, музыку или каналы в YouTube.")
                    .put("parameters", objectSchema(
                        JSONObject().put("query", stringProperty("Поисковая фраза для YouTube.")),
                        "query"
                    ))
            )
            .put(
                JSONObject()
                    .put("name", "open_settings")
                    .put("description", "Открывает раздел системных настроек Android.")
                    .put("parameters", objectSchema(
                        JSONObject().put(
                            "section",
                            JSONObject().put("type", "STRING")
                                .put("enum", JSONArray().put("wifi").put("bluetooth").put("sound").put("display").put("location").put("general"))
                        ),
                        "section"
                    ))
            )
            .put(
                JSONObject().put("name", "device_info")
                    .put("description", "Показывает модель телефона, Android, заряд, ОЗУ и свободное хранилище.")
                    .put("parameters", objectSchema(JSONObject(), null))
            )
            .put(
                JSONObject().put("name", "list_apps")
                    .put("description", "Показывает доступные для запуска приложения; можно передать фильтр.")
                    .put("parameters", objectSchema(JSONObject().put("filter", stringProperty("Фильтр по названию.")), null))
            )
            .put(
                JSONObject().put("name", "set_volume")
                    .put("description", "Устанавливает громкость мультимедиа от 0 до 100 процентов.")
                    .put("parameters", objectSchema(
                        JSONObject().put("level", JSONObject().put("type", "INTEGER")),
                        "level"
                    ))
            )
        return declarations
    }

    private fun stringProperty(description: String): JSONObject =
        JSONObject().put("type", "STRING").put("description", description)

    private fun objectSchema(properties: JSONObject, required: String?): JSONObject {
        val schema = JSONObject().put("type", "OBJECT").put("properties", properties)
        if (required != null) schema.put("required", JSONArray().put(required))
        return schema
    }
}
