package dev.puremusic.android.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class DownloadedFile(val file: File, val sizeBytes: Long)

/**
 * Downloads a direct audio URL or an unencrypted HLS media playlist into app-private
 * storage. HLS segments (with EXT-X-MAP init segment when present) are concatenated
 * in order; fMP4 init+segments produce a playable fragmented .m4a, TS segments .ts.
 */
class AudioFileDownloader(private val context: Context) {
    suspend fun download(
        url: String,
        displayName: String,
        onProgress: (Int) -> Unit = {},
    ): DownloadedFile = withContext(Dispatchers.IO) {
        if (url.contains(".m3u8", ignoreCase = true)) {
            return@withContext downloadHls(url, displayName, onProgress)
        }
        val dir = File(context.filesDir, "downloads").apply { mkdirs() }
        val extension = extensionFrom(url)
        val base = safeFileName(displayName)
        val file = File(dir, "${base}_${Integer.toHexString(url.hashCode())}.$extension")
        val temp = File(dir, file.name + ".part")
        if (temp.exists()) temp.delete()

        val connection = openConnection(url)
        var success = false
        try {
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code")
            if (connection.contentType.orEmpty().lowercase().contains("mpegurl")) {
                return@withContext downloadHls(url, displayName, onProgress)
            }
            val total = connection.contentLengthLong
            var downloaded = 0L
            var lastPercent = -1
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (total > 0) {
                            val percent = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
            }
            if (temp.length() <= 0L) error("Сервер вернул пустой файл")
            if (file.exists()) file.delete()
            if (!temp.renameTo(file)) error("Не удалось сохранить файл")
            success = true
            onProgress(100)
            DownloadedFile(file, file.length())
        } finally {
            connection.disconnect()
            if (!success && temp.exists()) temp.delete()
        }
    }

    private suspend fun downloadHls(url: String, displayName: String, onProgress: (Int) -> Unit): DownloadedFile =
        withContext(Dispatchers.IO) {
            var playlistUrl = url
            var parsed = HlsParser.parse(httpGetText(playlistUrl), playlistUrl)
            if (parsed.isMaster) {
                val best = parsed.variants.maxByOrNull { it.bandwidth } ?: error("В HLS-плейлисте нет вариантов качества")
                playlistUrl = best.url
                parsed = HlsParser.parse(httpGetText(playlistUrl), playlistUrl)
            }
            val media = parsed.media ?: error("HLS-плейлист не содержит медиасегментов")
            if (media.encrypted) error("Зашифрованный HLS-поток не поддерживается")
            val links = buildList {
                media.initSegment?.let { add(it) }
                addAll(media.segments)
            }
            if (links.isEmpty()) error("В HLS-плейлисте нет сегментов")

            val dir = File(context.filesDir, "downloads").apply { mkdirs() }
            val extension = HlsParser.extensionFor(media)
            val file = File(dir, "${safeFileName(displayName)}_${Integer.toHexString(url.hashCode())}.$extension")
            val temp = File(dir, file.name + ".part")
            if (temp.exists()) temp.delete()
            var success = false
            try {
                temp.outputStream().use { output ->
                    links.forEachIndexed { index, link ->
                        val connection = openConnection(link)
                        try {
                            val code = connection.responseCode
                            if (code !in 200..299) error("HTTP $code на сегменте ${index + 1}")
                            connection.inputStream.use { input -> input.copyTo(output, 64 * 1024) }
                        } finally {
                            connection.disconnect()
                        }
                        val percent = (((index + 1) * 100) / links.size).coerceIn(0, 100)
                        onProgress(percent)
                    }
                }
                if (temp.length() <= 0L) error("Сервер вернул пустой HLS-поток")
                if (file.exists()) file.delete()
                if (!temp.renameTo(file)) error("Не удалось сохранить файл")
                success = true
                onProgress(100)
                DownloadedFile(file, file.length())
            } finally {
                if (!success && temp.exists()) temp.delete()
            }
        }

    private fun openConnection(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "PureMusicAndroid/0.1 (open-source music player)")
        }

    private fun httpGetText(url: String): String {
        val connection = openConnection(url)
        try {
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private val SUPPORTED = setOf("mp3", "flac", "ogg", "opus", "wav", "m4a", "aac")

        fun extensionFrom(url: String): String {
            val path = runCatching { URL(url).path }.getOrNull().orEmpty()
            val ext = path.substringAfterLast('.', "").lowercase()
            return if (ext in SUPPORTED) ext else "mp3"
        }

        fun safeFileName(name: String): String {
            val cleaned = name.trim().replace(Regex("[^\\p{L}\\p{N}._-]+"), "_").trim('_', '.')
            return cleaned.take(60).ifBlank { "track" }
        }
    }
}
