package dev.puremusic.android.data

import dev.puremusic.android.source.LyricsResult
import dev.puremusic.android.source.LyricsSource
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Durable lyrics, separate from the disposable streaming cache. No negative cache. */
class LyricsCache(private val directory: File) {
    fun key(title: String, artist: String, album: String, durationSec: Int): String {
        val text = listOf(title.trim(), artist.trim(), album.trim(), durationSec.toString()).joinToString("\u0000")
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
    fun read(key: String): LyricsResult? = runCatching {
        LyricsSource.parseGetResponse(File(directory, "$key.json").readText())
    }.getOrNull()

    fun write(key: String, lyrics: LyricsResult) {
        directory.mkdirs()
        val json = JSONObject().put("plainLyrics", lyrics.plain ?: JSONObject.NULL)
            .put("syncedLyrics", lyrics.synced ?: JSONObject.NULL).put("instrumental", lyrics.instrumental)
        val target = File(directory, "$key.json")
        val temporary = File(directory, "$key.tmp")
        temporary.writeText(json.toString())
        check(temporary.renameTo(target)) { "Не удалось сохранить текст" }
    }
}
