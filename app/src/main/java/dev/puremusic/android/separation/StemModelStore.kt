package dev.puremusic.android.separation

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Модель разделения HTDemucs v4 в ONNX не входит в APK (158 МБ): скачивается по запросу
 * с Hugging Face (StemSplitio/htdemucs-onnx, MIT) и проверяется по SHA-256.
 */
class StemModelStore(private val context: Context) {
    private val directory: File get() = File(context.filesDir, "models")
    val modelFile: File get() = File(directory, MODEL_NAME)

    fun sizeBytes(): Long = modelFile.takeIf { it.isFile }?.length() ?: 0L

    fun isInstalled(): Boolean = modelFile.isFile && modelFile.length() == MODEL_BYTES

    fun installedFileOrNull(): File? = modelFile.takeIf { isInstalled() }

    fun delete() {
        modelFile.delete()
        File(directory, "$MODEL_NAME.part").delete()
    }

    suspend fun download(
        onProgress: (Int) -> Unit,
        isCancelled: () -> Boolean = { false },
    ): File = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val temp = File(directory, "$MODEL_NAME.part")
        temp.delete()
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "PureMusicAndroid/1.0")
            }
            var success = false
            try {
                val code = connection.responseCode
                if (code !in 200..299) error("HTTP $code")
                val total = connection.contentLengthLong.takeIf { it > 0L } ?: MODEL_BYTES
                var downloaded = 0L
                var lastPercent = -1
                connection.inputStream.use { input ->
                    FileOutputStream(temp).use { output ->
                        val buffer = ByteArray(1 shl 16)
                        while (true) {
                            if (isCancelled()) throw CancellationException("Загрузка модели отменена")
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            val percent = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                        output.fd.sync()
                    }
                }
                if (downloaded != MODEL_BYTES) error("Размер модели не совпал: $downloaded из $MODEL_BYTES байт")
                val sha = digest.digest().joinToString("") { "%02x".format(it) }
                if (!sha.equals(MODEL_SHA256, ignoreCase = true)) error("SHA-256 модели не совпал")
                if (modelFile.exists()) modelFile.delete()
                if (!temp.renameTo(modelFile)) error("Не удалось сохранить модель")
                success = true
            } finally {
                connection.disconnect()
                if (!success) temp.delete()
            }
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
        modelFile
    }

    companion object {
        const val MODEL_NAME = "htdemucs.onnx"
        const val MODEL_URL =
            "https://huggingface.co/StemSplitio/htdemucs-onnx/resolve/main/htdemucs_fp16weights.onnx"
        const val MODEL_SHA256 = "d05c269d0178d2a72ad484b10b11dd370193fc923201c3b27a99f848745db70a"
        const val MODEL_BYTES = 165_612_636L
        const val MODEL_TITLE = "HTDemucs v4 ONNX (fp16 weights)"
    }
}
