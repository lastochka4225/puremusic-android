package dev.puremusic.android.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val uri: String,
    val title: String,
    val artist: String = "Неизвестный исполнитель",
    val album: String = "Локальная библиотека",
    val addedAt: Long = System.currentTimeMillis(),
    val liked: Boolean = false,
    val playCount: Int = 0,
    val durationMs: Long = 0,
    val sizeBytes: Long = 0,
    val mime: String? = null,
    val filename: String = "",
    val artworkPath: String? = null,
    val isPodcast: Boolean = false,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "playlist_tracks", primaryKeys = ["playlistId", "uri"])
data class PlaylistTrackEntity(
    val playlistId: Long,
    val uri: String,
    val position: Int,
)

@Entity(tableName = "analysis")
data class AnalysisEntity(
    @PrimaryKey val uri: String,
    val bpm: Int? = null,
    val keyName: String? = null,
    val camelot: String? = null,
    val loudnessDb: Float = 0f,
    val peakDb: Float = 0f,
    val analyzedAt: Long = System.currentTimeMillis(),
    val beatPeriodMs: Long? = null,
    val beatOffsetMs: Long? = null,
    val energySections: String = "",
    val lufs: Float = -120f,
    val truePeakDb: Float = -120f,
    val beatTimesMs: String = "",
    val downbeatPhase: Int = 0,
    val meter: Int = 4,
    val downbeatConfidence: Float = 0f,
    val analyzedDurationMs: Long = 0,
)

@Entity(tableName = "play_events", indices = [Index("playedAt")])
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uri: String,
    val title: String,
    val artist: String,
    val playedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "playback_progress")
data class PlaybackProgressEntity(
    @PrimaryKey val uri: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Dao
interface PlaybackProgressDao {
    @Query("SELECT * FROM playback_progress")
    fun observeAll(): Flow<List<PlaybackProgressEntity>>

    @Query("SELECT * FROM playback_progress WHERE uri = :uri LIMIT 1")
    suspend fun get(uri: String): PlaybackProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: PlaybackProgressEntity)

    @Query("DELETE FROM playback_progress WHERE uri = :uri")
    suspend fun delete(uri: String)
}

@Dao
interface PlayEventDao {
    @Insert
    suspend fun insert(event: PlayEventEntity)

    @Query("SELECT * FROM play_events ORDER BY playedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<PlayEventEntity>>

    @Query("DELETE FROM play_events WHERE playedAt < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)
}

@Dao
interface AnalysisDao {
    @Query("SELECT * FROM analysis")
    fun observeAll(): Flow<List<AnalysisEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: AnalysisEntity)

    @Query("DELETE FROM analysis WHERE uri = :uri")
    suspend fun delete(uri: String)
}

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks ORDER BY addedAt DESC")
    suspend fun getAll(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE uri = :uri LIMIT 1")
    suspend fun get(uri: String): TrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<TrackEntity>)

    @Query("UPDATE tracks SET liked = NOT liked WHERE uri = :uri")
    suspend fun toggleLike(uri: String)

    @Query("UPDATE tracks SET liked = :liked WHERE uri = :uri")
    suspend fun setLiked(uri: String, liked: Boolean)

    @Query("DELETE FROM tracks WHERE uri = :uri")
    suspend fun delete(uri: String)

    @Query("UPDATE tracks SET playCount = playCount + 1 WHERE uri = :uri")
    suspend fun incrementPlayCount(uri: String)

    @Query("UPDATE tracks SET title = :title, artist = :artist, album = :album WHERE uri = :uri")
    suspend fun updateMetadata(uri: String, title: String, artist: String, album: String)

    @Query("UPDATE tracks SET isPodcast = :isPodcast WHERE uri = :uri")
    suspend fun setPodcast(uri: String, isPodcast: Boolean)

    @Query("UPDATE tracks SET artworkPath = :artworkPath WHERE uri = :uri")
    suspend fun updateArtwork(uri: String, artworkPath: String)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    suspend fun getAllPlaylists(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_tracks ORDER BY playlistId, position")
    suspend fun getAllPlaylistTracks(): List<PlaylistTrackEntity>

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :id")
    suspend fun deletePlaylistTracks(id: Long)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun nextPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTrack(item: PlaylistTrackEntity)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND uri = :uri")
    suspend fun removeTrack(playlistId: Long, uri: String)

    @Query("SELECT uri FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position, uri")
    fun observeTrackUris(playlistId: Long): Flow<List<String>>
}

@Database(
    entities = [
        TrackEntity::class, PlaylistEntity::class, PlaylistTrackEntity::class,
        AnalysisEntity::class, PlayEventEntity::class, PlaybackProgressEntity::class,
    ],
    version = 10,
    exportSchema = true,
)
abstract class MusicDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun analysisDao(): AnalysisDao
    abstract fun playEventDao(): PlayEventDao
    abstract fun playbackProgressDao(): PlaybackProgressDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN durationMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tracks ADD COLUMN sizeBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tracks ADD COLUMN mime TEXT")
                db.execSQL("ALTER TABLE tracks ADD COLUMN filename TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `playlist_tracks` (`playlistId` INTEGER NOT NULL, `uri` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `uri`))")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN artworkPath TEXT")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `analysis` (" +
                        "`uri` TEXT NOT NULL, `bpm` INTEGER, `keyName` TEXT, `camelot` TEXT, " +
                        "`loudnessDb` REAL NOT NULL, `peakDb` REAL NOT NULL, `analyzedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`uri`))",
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `play_events` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uri` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, `artist` TEXT NOT NULL, `playedAt` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_play_events_playedAt` ON `play_events` (`playedAt`)")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `playback_progress` (" +
                        "`uri` TEXT NOT NULL, `positionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`uri`))",
                )
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN isPodcast INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE analysis ADD COLUMN beatPeriodMs INTEGER")
                db.execSQL("ALTER TABLE analysis ADD COLUMN beatOffsetMs INTEGER")
                db.execSQL("ALTER TABLE analysis ADD COLUMN energySections TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE analysis ADD COLUMN lufs REAL NOT NULL DEFAULT -120")
                db.execSQL("ALTER TABLE analysis ADD COLUMN truePeakDb REAL NOT NULL DEFAULT -120")
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE analysis ADD COLUMN beatTimesMs TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE analysis ADD COLUMN downbeatPhase INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE analysis ADD COLUMN meter INTEGER NOT NULL DEFAULT 4")
                db.execSQL("ALTER TABLE analysis ADD COLUMN downbeatConfidence REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE analysis ADD COLUMN analyzedDurationMs INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun create(context: android.content.Context): MusicDatabase = Room.databaseBuilder(
            context.applicationContext,
            MusicDatabase::class.java,
            "puremusic.db",
        ).addMigrations(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10,
        ).build()
    }
}

fun ContentResolver.trackFromUri(uri: Uri): TrackEntity {
    var displayName: String? = null
    var size: Long? = null
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            displayName = cursor.getString(0)
            if (!cursor.isNull(1)) size = cursor.getLong(1)
        }
    }
    val name = displayName ?: uri.lastPathSegment.orEmpty()
    return TrackEntity(
        uri = uri.toString(),
        title = displayTitle(name),
        sizeBytes = size ?: 0,
        mime = getType(uri),
        filename = name,
    )
}
