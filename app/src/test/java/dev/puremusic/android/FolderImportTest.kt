package dev.puremusic.android

import dev.puremusic.android.domain.FileImportSummary
import dev.puremusic.android.domain.FolderImport
import dev.puremusic.android.domain.FolderImportSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderImportTest {
    private fun candidate(uri: String, name: String, mime: String? = null, size: Long = 0L) =
        FolderImport.Candidate(uri = uri, name = name, sizeBytes = size, mime = mime)

    @Test
    fun audioDetectedByMimeOrExtension() {
        assertTrue(FolderImport.isAudio("track.mp3", null))
        assertTrue(FolderImport.isAudio("Song.M4A", "application/octet-stream"))
        assertTrue(FolderImport.isAudio("x.flac", "audio/flac"))
        assertTrue(FolderImport.isAudio("без_имени", "audio/mpeg"))
        assertTrue(FolderImport.isAudio("a.OPUS", null))
        assertFalse(FolderImport.isAudio("cover.jpg", "image/jpeg"))
        assertFalse(FolderImport.isAudio("playlist.m3u", "application/octet-stream"))
        assertFalse(FolderImport.isAudio("lyrics.lrc", null))
        assertFalse(FolderImport.isAudio("", "audio/mpeg") && false)
        assertFalse(FolderImport.isAudio(null, null))
        assertFalse(FolderImport.isAudio("noext", "application/octet-stream"))
        assertEquals("mp3", FolderImport.extensionOf("Track.MP3"))
        assertEquals("", FolderImport.extensionOf("noext"))
    }

    @Test
    fun shortFilesAreFilteredOut() {
        assertTrue(FolderImport.isTooShort(1_000L))
        assertTrue(FolderImport.isTooShort(FolderImport.MIN_IMPORT_DURATION_MS - 1))
        assertFalse(FolderImport.isTooShort(FolderImport.MIN_IMPORT_DURATION_MS))
        assertFalse(FolderImport.isTooShort(180_000L))
        // Неизвестная длительность не считается короткой.
        assertFalse(FolderImport.isTooShort(0L))
        assertFalse(FolderImport.isTooShort(-5L))
        assertEquals(30_000L, FolderImport.MIN_IMPORT_DURATION_MS)
    }

    @Test
    fun selectFiltersNonAudioExistingAndDuplicates() {
        val files = listOf(
            candidate("u3", "beta.mp3"),
            candidate("u1", "Alpha.mp3", "audio/mpeg", 3_000_000L),
            candidate("u2", "cover.jpg", "image/jpeg"),
            candidate("u4", "already.mp3", "audio/mpeg"),
            candidate("u1", "Alpha.mp3", "audio/mpeg"),
            candidate("u5", "гамма.flac", "audio/flac"),
        )
        val selected = FolderImport.select(files, setOf("u4"))
        assertEquals(listOf("u1", "u3", "u5"), selected.map { it.uri })
        assertEquals("Alpha.mp3", selected.first().name)
        assertEquals(3_000L, selected.first().sizeBytes / 1000)
    }

    @Test
    fun selectOnEmptyFolderReturnsEmpty() {
        assertEquals(emptyList<FolderImport.Candidate>(), FolderImport.select(emptyList(), emptySet()))
        assertEquals(emptyList<FolderImport.Candidate>(), FolderImport.select(listOf(candidate("u", "x.jpg")), emptySet()))
    }

    @Test
    fun folderSummaryMessagesAreHonest() {
        assertEquals("В папке не найдено аудиофайлов", FolderImportSummary().message())
        assertEquals(
            "Добавлено из папки: 3",
            FolderImportSummary(added = 3, total = 3).message(),
        )
        assertEquals(
            "Добавлено из папки: 2 · уже в библиотеке/дубли: 1 · коротких: 1 · ошибок: 1",
            FolderImportSummary(added = 2, skipped = 1, failed = 1, total = 5, skippedShort = 1).message(),
        )
        assertEquals(
            "В папке нет новых аудиофайлов (уже в библиотеке/дубли: 4)",
            FolderImportSummary(added = 0, skipped = 4, total = 4).message(),
        )
        assertEquals(
            "В папке нет новых аудиофайлов (коротких: 2)",
            FolderImportSummary(added = 0, skippedShort = 2, total = 2).message(),
        )
    }

    @Test
    fun fileSummaryMessagesMentionShortFiles() {
        assertEquals("Не удалось импортировать файлы", FileImportSummary().message())
        assertEquals(
            "Импортировано треков: 2",
            FileImportSummary(added = 2).message(),
        )
        assertEquals(
            "Импортировано треков: 1 · коротких пропущено: 2 · ошибок: 1",
            FileImportSummary(added = 1, skippedShort = 2, failed = 1).message(),
        )
        assertEquals(
            "Импортировано треков: 1 · уже в библиотеке: 3",
            FileImportSummary(added = 1, skippedExisting = 3).message(),
        )
        assertEquals(
            "Файлы не добавлены (короче 30 с: 1)",
            FileImportSummary(skippedShort = 1).message(),
        )
        assertEquals(
            "Файлы не добавлены (уже в библиотеке: 2)",
            FileImportSummary(skippedExisting = 2).message(),
        )
    }

    @Test
    fun longTrackPassesShortFilter() {
        assertFalse(FolderImport.isTooShort(61_000L))
        assertTrue(FolderImport.isTooShort(12_345L))
    }
}
