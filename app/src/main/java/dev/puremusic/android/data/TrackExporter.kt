package dev.puremusic.android.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Shares local/downloaded tracks through the Android share sheet and copies
 * them to a user-chosen SAF destination without re-encoding.
 */
class TrackExporter(private val context: Context) {
    fun share(track: TrackEntity) {
        val uri = shareableUri(track) ?: error("Поделиться можно только локальным или скачанным файлом")
        val mime = context.contentResolver.getType(uri) ?: track.mime ?: "audio/*"
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, track.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "Поделиться треком").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    suspend fun export(track: TrackEntity, destination: Uri): Long = withContext(Dispatchers.IO) {
        val sourceUri = Uri.parse(track.uri)
        val input = when (sourceUri.scheme) {
            "content" -> context.contentResolver.openInputStream(sourceUri)
            "file" -> sourceUri.path?.let { path -> runCatching { File(path).inputStream() }.getOrNull() }
            else -> null
        } ?: error("Экспортировать можно только локальный или скачанный файл")
        input.use { source ->
            val output = context.contentResolver.openOutputStream(destination, "w")
                ?: error("Не удалось открыть файл для записи")
            output.use { target -> source.copyTo(target) }
        }
    }

    fun shareImage(file: java.io.File, title: String) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "Поделиться карточкой").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun shareableUri(track: TrackEntity): Uri? {
        val uri = Uri.parse(track.uri)
        return when (uri.scheme) {
            "content" -> uri
            "file" -> uri.path?.let { path ->
                runCatching {
                    FileProvider.getUriForFile(context, context.packageName + ".files", File(path))
                }.getOrNull()
            }
            else -> null
        }
    }

    companion object {
        private val SUPPORTED_EXTENSIONS = setOf("mp3", "flac", "ogg", "opus", "wav", "m4a", "aac")

        fun suggestedFileName(track: TrackEntity): String {
            val original = track.filename.ifBlank { track.title }
            val extension = original.substringAfterLast('.', "").lowercase()
                .takeIf { it in SUPPORTED_EXTENSIONS } ?: "mp3"
            val base = AudioFileDownloader.safeFileName(original.substringBeforeLast('.', original))
            return "$base.$extension"
        }
    }
}
