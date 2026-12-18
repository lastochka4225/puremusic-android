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
}
