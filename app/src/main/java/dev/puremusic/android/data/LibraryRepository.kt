package dev.puremusic.android.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import dev.puremusic.android.domain.shouldAutoMarkPodcast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class LibraryRepository(private val context: Context, private val db: MusicDatabase) {
    private val resolver = context.contentResolver
    val tracks: Flow<List<TrackEntity>> = db.trackDao().observeAll()
    val playlists: Flow<List<PlaylistEntity>> = db.playlistDao().observePlaylists()
    val analyses: Flow<List<AnalysisEntity>> = db.analysisDao().observeAll()
    val playHistory: Flow<List<PlayEventEntity>> = db.playEventDao().observeRecent(300)
    val playbackProgress: Flow<List<PlaybackProgressEntity>> = db.playbackProgressDao().observeAll()

    suspend fun importUris(uris: List<Uri>, podcastThresholdMinutes: Int = 0): Int = withContext(Dispatchers.IO) {
        val items = uris.mapNotNull { original ->
            runCatching {
                val uri = keepReadableCopy(original)
                readTrack(uri)
            }.getOrNull()
        }
            .map { track ->
                if (shouldAutoMarkPodcast(track.durationMs, podcastThresholdMinutes)) {
                    track.copy(isPodcast = true)
                } else {
                    track
                }
            }
        if (items.isNotEmpty()) db.trackDao().upsertAll(items)
        items.size
    }

    suspend fun markLongTracksAsPodcasts(thresholdMinutes: Int): Int = withContext(Dispatchers.IO) {
        if (thresholdMinutes <= 0) return@withContext 0
        val toMark = db.trackDao().getAll().filter { track ->
            !track.isPodcast && shouldAutoMarkPodcast(track.durationMs, thresholdMinutes)
        }
        toMark.forEach { track -> db.trackDao().setPodcast(track.uri, true) }
        toMark.size
    }

    suspend fun saveTrack(track: TrackEntity) = withContext(Dispatchers.IO) {
        db.trackDao().upsertAll(listOf(track))
    }

    private fun readTrack(uri: Uri): TrackEntity {
        val basic = resolver.trackFromUri(uri)
        val guessed = parseArtistAndTitle(basic.title)
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()?.takeIf { it.isNotBlank() }
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.trim()?.takeIf { it.isNotBlank() }
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    ?.trim()?.takeIf { it.isNotBlank() }
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.trim()?.takeIf { it.isNotBlank() }
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            basic.copy(
                title = cleanTrackTitle(title ?: guessed.second),
                artist = artist ?: guessed.first ?: basic.artist,
                album = album ?: basic.album,
                durationMs = duration,
                artworkPath = saveArtwork(uri, retriever.embeddedPicture),
            )
        } catch (_: Exception) {
            basic.copy(title = guessed.second, artist = guessed.first ?: basic.artist)
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * A document picked through the system picker grants a persistable permission, so its
     * URI can be read after restarts. Files shared into the app (ACTION_VIEW / send intents)
     * only get a temporary grant that dies with the process; a track imported that way used
     * to fail later with a playback source error. Such files are copied into app storage.
     */
    private fun keepReadableCopy(uri: Uri): Uri {
        if (uri.scheme == "file") return uri
        val persisted = runCatching {
            resolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        }.getOrDefault(false)
        if (persisted) return uri
        val displayName = runCatching {
            resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
        val safeName = (displayName ?: "track").replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
        val dir = java.io.File(context.filesDir, "imports").apply { mkdirs() }
        val target = java.io.File(dir, "${Integer.toHexString(uri.toString().hashCode())}_$safeName")
        if (!target.exists() || target.length() == 0L) {
            val input = resolver.openInputStream(uri) ?: throw IllegalStateException("Нет доступа к файлу")
            input.use { source -> target.outputStream().use { out -> source.copyTo(out) } }
        }
        return Uri.fromFile(target)
    }

    private fun removeImportedFile(uri: String) {
        val parsed = runCatching { Uri.parse(uri) }.getOrNull() ?: return
        if (parsed.scheme != "file") return
        val path = parsed.path ?: return
        val importsDir = java.io.File(context.filesDir, "imports").absolutePath
        if (path.startsWith(importsDir)) runCatching { java.io.File(path).delete() }
    }

    private fun saveArtwork(uri: Uri, bytes: ByteArray?): String? {
        if (bytes == null || bytes.isEmpty()) return null
        return runCatching {
            val dir = java.io.File(context.filesDir, "covers").apply { mkdirs() }
            val file = java.io.File(dir, "${Integer.toHexString(uri.toString().hashCode())}.img")
            file.writeBytes(bytes)
            file.absolutePath
        }.getOrNull()
    }

    suspend fun toggleLike(uri: String) = withContext(Dispatchers.IO) { db.trackDao().toggleLike(uri) }

    suspend fun deleteTrack(uri: String) = withContext(Dispatchers.IO) {
        removeImportedFile(uri)
        db.trackDao().delete(uri)
        db.analysisDao().delete(uri)
        db.playbackProgressDao().delete(uri)
    }

    suspend fun saveAnalysis(item: AnalysisEntity) = withContext(Dispatchers.IO) {
        db.analysisDao().upsert(item)
    }

    suspend fun recordPlay(uri: String, title: String, artist: String) = withContext(Dispatchers.IO) {
        db.playEventDao().insert(
            PlayEventEntity(
                uri = uri,
                title = title.ifBlank { "Без названия" },
                artist = artist.ifBlank { "Неизвестный исполнитель" },
            ),
        )
        db.trackDao().incrementPlayCount(uri)
        db.playEventDao().deleteOlderThan(System.currentTimeMillis() - 90L * 24 * 3600 * 1000)
    }

    suspend fun getProgress(uri: String): PlaybackProgressEntity? = withContext(Dispatchers.IO) {
        db.playbackProgressDao().get(uri)
    }

    suspend fun saveProgress(uri: String, positionMs: Long, durationMs: Long) = withContext(Dispatchers.IO) {
        if (durationMs <= 0L) return@withContext
        if (positionMs < 3_000L || positionMs >= durationMs - 5_000L) {
            db.playbackProgressDao().delete(uri)
        } else {
            db.playbackProgressDao().upsert(
                PlaybackProgressEntity(uri = uri, positionMs = positionMs, durationMs = durationMs),
            )
        }
    }

    suspend fun incrementPlayCount(uri: String) = withContext(Dispatchers.IO) { db.trackDao().incrementPlayCount(uri) }

    suspend fun updateMetadata(uri: String, title: String, artist: String, album: String) =
        withContext(Dispatchers.IO) { db.trackDao().updateMetadata(uri, title.trim(), artist.trim(), album.trim()) }

    suspend fun setPodcast(uri: String, isPodcast: Boolean) = withContext(Dispatchers.IO) {
        db.trackDao().setPodcast(uri, isPodcast)
    }

    suspend fun updateArtwork(uri: String, artworkPath: String) = withContext(Dispatchers.IO) {
        db.trackDao().updateArtwork(uri, artworkPath)
    }

    suspend fun createPlaylist(name: String): Long = withContext(Dispatchers.IO) {
        db.playlistDao().insertPlaylist(PlaylistEntity(name = name.trim()))
    }

    suspend fun deletePlaylist(id: Long) = withContext(Dispatchers.IO) {
        db.playlistDao().deletePlaylistTracks(id)
        db.playlistDao().deletePlaylist(id)
    }

    suspend fun addToPlaylist(playlistId: Long, uri: String) = withContext(Dispatchers.IO) {
        db.playlistDao().addTrack(
            PlaylistTrackEntity(playlistId = playlistId, uri = uri, position = db.playlistDao().nextPosition(playlistId)),
        )
    }

    suspend fun removeFromPlaylist(playlistId: Long, uri: String) =
        withContext(Dispatchers.IO) { db.playlistDao().removeTrack(playlistId, uri) }

    fun playlistUris(playlistId: Long): Flow<List<String>> = db.playlistDao().observeTrackUris(playlistId)

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        LibraryBackup.encode(
            tracks = db.trackDao().getAll(),
            playlists = db.playlistDao().getAllPlaylists(),
            playlistTracks = db.playlistDao().getAllPlaylistTracks(),
        )
    }

    suspend fun restoreBackupJson(json: String): Int = withContext(Dispatchers.IO) {
        val decoded = LibraryBackup.decode(json)
        if (decoded.tracks.isNotEmpty()) db.trackDao().upsertAll(decoded.tracks)
        decoded.playlists.forEach { (playlist, uris) ->
            val id = db.playlistDao().insertPlaylist(PlaylistEntity(name = playlist.name, createdAt = playlist.createdAt))
            uris.forEachIndexed { index, uri ->
                db.playlistDao().addTrack(PlaylistTrackEntity(playlistId = id, uri = uri, position = index))
            }
        }
        decoded.tracks.size
    }
}
