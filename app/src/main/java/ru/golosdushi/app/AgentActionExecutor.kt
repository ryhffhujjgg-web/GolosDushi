package ru.golosdushi.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import org.json.JSONObject
import java.util.Locale

class AgentActionExecutor(context: Context) {
    private val appContext = context.applicationContext
    private val packageManager = appContext.packageManager

    fun execute(name: String, args: JSONObject): String {
        return when (name) {
            "launch_app" -> launchApp(args.optString("app_name"))
            "open_website" -> openWebsite(args.optString("url"))
            "search_web" -> searchWeb(args.optString("query"))
            "search_youtube" -> searchYouTube(args.optString("query"))
            "open_settings" -> openSettings(args.optString("section"))
            else -> "Функция '$name' не поддерживается."
        }
    }

    fun launchAppOrNull(appName: String): String? {
        if (appName.isBlank()) return null
        val apps = getLaunchableApps()
        val normalized = normalize(appName)
        val exact = apps.firstOrNull { normalize(it.label) == normalized }
        val matches = if (exact != null) listOf(exact) else apps.filter {
            val label = normalize(it.label)
            label.contains(normalized) || normalized.contains(label)
        }

        if (matches.size == 1) return launch(matches.first().packageName)
        return null
    }

    private fun launchApp(appName: String): String {
        if (appName.isBlank()) return "Укажи название приложения."
        val apps = getLaunchableApps()
        val normalized = normalize(appName)
        val exact = apps.firstOrNull { normalize(it.label) == normalized }
        val matches = if (exact != null) listOf(exact) else apps.filter {
            val label = normalize(it.label)
            label.contains(normalized) || normalized.contains(label)
        }

        if (matches.size == 1) return launch(matches.first().packageName)
        if (matches.size > 1) {
            return "Нашёл несколько приложений: " + matches.take(6).joinToString { it.label } +
                ". Уточни название."
        }
        val suggestions = apps.sortedBy { similarity(normalized, normalize(it.label)) }
            .take(5).joinToString { it.label }
        return if (suggestions.isBlank()) {
            "Не нашёл приложение '$appName' среди доступных для запуска."
        } else {
            "Не нашёл '$appName'. Вот некоторые приложения на телефоне: $suggestions."
        }
    }

    private data class LaunchableApp(val label: String, val packageName: String)

    @Suppress("DEPRECATION")
    private fun getLaunchableApps(): List<LaunchableApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .mapNotNull { info ->
                val activity = info.activityInfo ?: return@mapNotNull null
                val label = runCatching {
                    info.loadLabel(packageManager).toString()
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                LaunchableApp(label, activity.packageName)
            }
            .distinctBy { it.packageName }
    }

    private fun launch(packageName: String): String {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
            ?: return "Приложение найдено, но Android не предоставил команду запуска."
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            appContext.startActivity(intent)
            "Открываю приложение."
        }.getOrElse { "Не удалось открыть приложение: ${it.localizedMessage ?: "ошибка Android"}" }
    }

    private fun openWebsite(rawUrl: String): String {
        if (rawUrl.isBlank()) return "Не указан адрес сайта."
        val value = if (rawUrl.contains("://")) rawUrl else "https://$rawUrl"
        val uri = runCatching { Uri.parse(value) }.getOrNull()
            ?: return "Не удалось разобрать адрес."
        if (uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) {
            return "Разрешены только веб-адреса http и https."
        }
        return runCatching {
            appContext.startActivity(
                Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "Открываю сайт: ${uri.host}"
        }.getOrElse { "Не удалось открыть сайт: ${it.localizedMessage ?: "ошибка"}" }
    }

    private fun searchWeb(query: String): String {
        if (query.isBlank()) return "Не указан поисковый запрос."
        val uri = Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))
        return runCatching {
            appContext.startActivity(
                Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "Открываю поиск Google по запросу: $query"
        }.getOrElse { "Не удалось открыть поиск: ${it.localizedMessage ?: "ошибка"}" }
    }

    private fun searchYouTube(query: String): String {
        if (query.isBlank()) return "Не указан запрос для поиска в YouTube."
        val uri = Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query))
        return runCatching {
            appContext.startActivity(
                Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "Открываю результаты поиска YouTube: $query"
        }.getOrElse { "Не удалось открыть поиск YouTube: ${it.localizedMessage ?: "ошибка"}" }
    }

    private fun openSettings(section: String): String {
        val action = when (section.lowercase(Locale.ROOT)) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "general" -> Settings.ACTION_SETTINGS
            else -> return "Неизвестный раздел настроек."
        }
        return runCatching {
            appContext.startActivity(
                Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "Открываю системные настройки."
        }.getOrElse { "Не удалось открыть настройки: ${it.localizedMessage ?: "ошибка"}" }
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private fun similarity(a: String, b: String): Int {
        if (a.isBlank() || b.isBlank()) return Int.MAX_VALUE
        if (b.contains(a) || a.contains(b)) return 0
        return kotlin.math.abs(a.length - b.length) + a.zip(b).count { it.first != it.second }
    }
}
