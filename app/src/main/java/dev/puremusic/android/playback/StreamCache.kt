package dev.puremusic.android.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * Shared LRU cache for streamed HTTP audio (range requests, HLS segments).
 * One SimpleCache instance per process because the cache folder is locked.
 */
@OptIn(UnstableApi::class)
object StreamCache {
    private const val MAX_BYTES = 512L * 1024L * 1024L
    private const val DIR_NAME = "stream_cache"

    @Volatile private var instance: SimpleCache? = null

    fun get(context: Context): SimpleCache {
        instance?.let { return it }
        return synchronized(this) {
            instance ?: run {
                val app = context.applicationContext
                val dir = File(app.filesDir, DIR_NAME).apply { mkdirs() }
                SimpleCache(
                    dir,
                    LeastRecentlyUsedCacheEvictor(MAX_BYTES),
                    StandaloneDatabaseProvider(app),
                ).also { instance = it }
            }
        }
    }

    fun sizeBytes(context: Context): Long = runCatching { get(context).cacheSpace }.getOrDefault(0L)

    /** Removes cached resources; locked (currently playing) spans are left in place. */
    fun clear(context: Context): Long {
        val cache = get(context)
        val keys = runCatching { cache.keys.toList() }.getOrDefault(emptyList())
        keys.forEach { key -> runCatching { cache.removeResource(key) } }
        return runCatching { cache.cacheSpace }.getOrDefault(0L)
    }
}
