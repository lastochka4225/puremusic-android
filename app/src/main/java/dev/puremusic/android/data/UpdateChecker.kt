package dev.puremusic.android.data

import dev.puremusic.android.domain.UpdateCheck
import dev.puremusic.android.domain.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Запрос последнего релиза с публичного GitHub API (анонимно, только по запросу при запуске). */
class UpdateChecker(private val context: android.content.Context) {
    suspend fun fetchLatest(currentVersion: String): UpdateInfo? = withContext(Dispatchers.IO) {
        val connection = (URL(UpdateCheck.RELEASES_LATEST_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "PureMusicAndroid/$currentVersion")
        }
        try {
            if (connection.responseCode !in 200..299) return@withContext null
            val body = connection.inputStream.use { input ->
                val bytes = input.readBytes()
                bytes.toString(Charsets.UTF_8)
            }
            UpdateCheck.parseLatestRelease(body, currentVersion)
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    /**
     * Скачивает APK обновления внутри приложения в files/updates и возвращает файл.
     * Прогресс — в процентах; отмена проверяется между блоками (частичный файл удаляется).
     */
    suspend fun downloadApk(
        url: String,
        fileName: String,
        onProgress: (Int) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): java.io.File = withContext(Dispatchers.IO) {
        val dir = java.io.File(context.filesDir, "updates").apply { mkdirs() }
        val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = java.io.File(dir, safeName)
        dir.listFiles()?.forEach { old -> if (old.name != safeName) runCatching { old.delete() } }
        target.delete()
        val part = java.io.File(dir, "$safeName.part")
        part.delete()
        var success = false
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "PureMusicAndroid/$safeName")
            setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code")
            val total = connection.contentLengthLong.takeIf { it > 0L } ?: 0L
            var downloaded = 0L
            var lastPercent = -1
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        if (isCancelled()) throw kotlinx.coroutines.CancellationException("Загрузка обновления отменена")
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (total > 0L) {
                            val percent = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                    output.fd.sync()
                }
            }
            if (downloaded < MIN_APK_BYTES) error("Файл обновления слишком маленький")
            if (!part.renameTo(target)) error("Не удалось сохранить установочный файл")
            onProgress(100)
            success = true
            target
        } finally {
            runCatching { connection.disconnect() }
            if (!success) part.delete()
        }
    }

    private companion object {
        const val MIN_APK_BYTES = 1_000_000L
    }
}
