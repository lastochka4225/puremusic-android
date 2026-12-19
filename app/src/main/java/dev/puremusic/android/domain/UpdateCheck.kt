package dev.puremusic.android.domain

import org.json.JSONObject

data class UpdateInfo(
    val version: String,
    val tag: String,
    val downloadUrl: String?,
    val releaseUrl: String,
    val notes: String,
)

/**
 * Проверка обновлений по последнему GitHub-релизу: чаще одного раза в сутки не проверяем,
 * диалог показываем только если удалённая версия новее установленной.
 */
object UpdateCheck {
    const val CHECK_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L
    const val RELEASES_LATEST_URL =
        "https://api.github.com/repos/lastochka4225/puremusic-android/releases/latest"

    /** Имя файла установщика обновления: «PureMusic-0.1.36.apk» без опасных символов. */
    fun updateApkFileName(version: String): String {
        val safe = version.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "update" }
        return "PureMusic-$safe.apk"
    }

    fun shouldCheck(nowMs: Long, lastCheckMs: Long): Boolean =
        lastCheckMs <= 0L || nowMs - lastCheckMs >= CHECK_INTERVAL_MS

    /** "v0.1.27", "0.1.27-beta" → [0, 1, 27]; префиксы и суффиксы игнорируются. */
    fun parseVersion(text: String): List<Int>? {
        val match = Regex("(\\d+(?:\\.\\d+)*)").find(text.trim()) ?: return null
        val parts = match.groupValues[1].split('.').mapNotNull { it.toIntOrNull() }
        return parts.takeIf { it.isNotEmpty() }
    }

    fun isNewer(remote: String, current: String): Boolean {
        val r = parseVersion(remote) ?: return false
        val c = parseVersion(current) ?: return false
        val size = maxOf(r.size, c.size)
        for (i in 0 until size) {
            val rv = r.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    /**
     * Разбор ответа GitHub `releases/latest`. Возвращает null, если версия не новее текущей,
     * тег не читается или ответ не JSON. Ссылка на скачивание — первый APK-ассет релиза.
     */
    fun parseLatestRelease(json: String, currentVersion: String): UpdateInfo? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val tag = root.optString("tag_name").trim()
        val version = tag.removePrefix("v").removePrefix("V").trim()
        if (version.isEmpty() || parseVersion(version) == null) return null
        if (!isNewer(version, currentVersion)) return null
        var apkUrl: String? = null
        val assets = root.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    val url = asset.optString("browser_download_url").trim()
                    if (url.isNotEmpty()) {
                        apkUrl = url
                        break
                    }
                }
            }
        }
        return UpdateInfo(
            version = version,
            tag = tag,
            downloadUrl = apkUrl,
            releaseUrl = root.optString("html_url").trim(),
            notes = root.optString("body").trim().take(600),
        )
    }
}
