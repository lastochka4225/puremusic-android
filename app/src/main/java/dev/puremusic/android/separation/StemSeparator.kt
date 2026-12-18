package dev.puremusic.android.separation

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import dev.puremusic.android.domain.Stem
import dev.puremusic.android.domain.StemKeys
import dev.puremusic.android.domain.StemManifest
import dev.puremusic.android.domain.StemMix
import dev.puremusic.android.domain.StemSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToLong

/**
 * Разделение трека на 4 стема HTDemucs v4 на устройстве с кэшем:
 * `<files>/stems/<key>/{drums,bass,other,vocals}.wav` + `manifest.json`.
 * Разделения идут по одному; отмена — между кусками, недоделанное удаляется.
 * Кэш — LRU по времени последнего использования.
 */
class StemSeparator(private val context: Context, private val modelStore: StemModelStore) {
    private val cacheDir: File get() = File(context.filesDir, "stems")
    private val decoder = StereoPcmDecoder(context)
    private val mutex = Mutex()

    class Entry(val key: String, val sizeBytes: Long, val lastUsed: Long, val manifest: StemManifest?)

    fun cached(key: String): StemSet? {
        if (!StemKeys.isValid(key)) return null
        val dir = File(cacheDir, key)
        if (!dir.isDirectory) return null
        val manifestFile = File(dir, "manifest.json")
        if (!manifestFile.isFile) return null
        val manifest = StemManifest.decode(runCatching { manifestFile.readText() }.getOrNull()) ?: return null
        if (Stem.entries.any { !File(dir, it.fileName).isFile }) return null
        return StemSet(key, dir.absolutePath, manifest.sampleRate, manifest.frames, manifest.codec)
    }

    fun touch(key: String) {
        File(File(cacheDir, key), "manifest.json").setLastModified(System.currentTimeMillis())
    }

    fun entries(): List<Entry> {
        val dirs = cacheDir.listFiles() ?: return emptyList()
        return dirs.filter { it.isDirectory && StemKeys.isValid(it.name) }.map { dir ->
            val manifestFile = File(dir, "manifest.json")
            val manifest = if (manifestFile.isFile) {
                StemManifest.decode(runCatching { manifestFile.readText() }.getOrNull())
            } else {
                null
            }
            Entry(
                key = dir.name,
                sizeBytes = directorySize(dir),
                lastUsed = manifestFile.takeIf { it.isFile }?.lastModified() ?: 0L,
                manifest = manifest,
            )
        }
    }

    fun totalBytes(): Long = entries().sumOf { it.sizeBytes }

    fun removeWorkDirs() {
        cacheDir.listFiles()?.filter { it.name.startsWith(".work-") }?.forEach { it.deleteRecursively() }
    }

    fun clearCache(): Int {
        val dirs = cacheDir.listFiles() ?: return 0
        var removed = 0
        for (dir in dirs) {
            if (dir.deleteRecursively()) removed++
        }
        return removed
    }

    /** Удаляет самые давние стемы, пока кэш не уложится в [capBytes]; закреплённые не трогает. */
    fun trim(capBytes: Long, pinned: Set<String> = emptySet()): List<String> {
        val entries = entries().sortedBy { it.lastUsed }
        var total = entries.sumOf { it.sizeBytes }
        val removed = mutableListOf<String>()
        for (entry in entries) {
            if (total <= capBytes) break
            if (entry.key in pinned) continue
            if (File(cacheDir, entry.key).deleteRecursively()) {
                total -= entry.sizeBytes
                removed += entry.key
            }
        }
        return removed
    }

    suspend fun separate(
        uri: Uri,
        key: String,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): StemSet = withContext(Dispatchers.IO) {
        require(StemKeys.isValid(key)) { "Неверный ключ кэша стемов" }
        cached(key)?.let {
            touch(key)
            onProgress(1f)
            return@withContext it
        }
        val model = modelStore.installedFileOrNull()
            ?: error("Модель HTDemucs не скачана: Настройки → Стемы")
        ensureResources()
        mutex.withLock {
            cached(key)?.let {
                touch(key)
                onProgress(1f)
                return@withContext it
            }
            cacheDir.mkdirs()
            removeWorkDirs()
            val workDir = File(cacheDir, ".work-$key")
            workDir.deleteRecursively()
            workDir.mkdirs()
            val tempPcm = File(context.cacheDir, "stem_$key.pcm")
            tempPcm.delete()
            try {
                val decoded = decoder.decode(
                    uri = uri,
                    outFile = tempPcm,
                    onProgress = { p -> onProgress(p * DECODE_SHARE) },
                    isCancelled = isCancelled,
                )
                onProgress(DECODE_SHARE)
                val source = RawFloatPcm.Reader(tempPcm)
                try {
                    val runner = OnnxSegmentSeparator(model)
                    try {
                        StemSeparationCore.separate(
                            source = source,
                            runner = runner,
                            outDir = workDir,
                            onProgress = { p ->
                                onProgress(DECODE_SHARE + p * (CORE_SHARE))
                            },
                            isCancelled = isCancelled,
                        )
                    } finally {
                        runCatching { runner.close() }
                    }
                } finally {
                    runCatching { source.close() }
                }
                val manifest = StemManifest(
                    key = key,
                    sampleRate = StemMix.SAMPLE_RATE,
                    frames = decoded.frames,
                    createdAt = System.currentTimeMillis(),
                )
                File(workDir, "manifest.json").writeText(manifest.toJson())
                val finalDir = File(cacheDir, key)
                finalDir.deleteRecursively()
                if (!workDir.renameTo(finalDir)) error("Не удалось сохранить стемы")
                trim(DEFAULT_CACHE_CAP_BYTES)
                onProgress(1f)
                cached(key) ?: error("Стемы не сохранились")
            } catch (error: Throwable) {
                workDir.deleteRecursively()
                throw error
            } finally {
                tempPcm.delete()
            }
        }
    }

    private fun ensureResources() {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(info)
        if (info.availMem < REQUIRED_MEMORY_BYTES) {
            error(
                "Недостаточно свободной памяти для разделения: нужно ${gigabytes(REQUIRED_MEMORY_BYTES)}, " +
                    "свободно ${gigabytes(info.availMem)}. Закройте другие приложения и повторите.",
            )
        }
        val free = context.filesDir.usableSpace
        if (free < REQUIRED_DISK_BYTES) {
            error("Недостаточно места для стемов: нужно ${megabytes(REQUIRED_DISK_BYTES)}, свободно ${megabytes(free)}")
        }
    }

    private fun directorySize(dir: File): Long =
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun gigabytes(bytes: Long): String =
        String.format(java.util.Locale.US, "%.1f ГБ", bytes / 1_000_000_000.0)

    private fun megabytes(bytes: Long): String =
        "${(bytes / 1_000_000.0).roundToLong()} МБ"

    companion object {
        /** Декодирование занимает первые 12 % прогресса, остальное — инференс. */
        const val DECODE_SHARE = 0.12f
        const val CORE_SHARE = 1f - DECODE_SHARE
        const val DEFAULT_CACHE_CAP_BYTES = 1_500_000_000L
        const val REQUIRED_MEMORY_BYTES = 1_200_000_000L
        const val REQUIRED_DISK_BYTES = 320_000_000L
    }
}
