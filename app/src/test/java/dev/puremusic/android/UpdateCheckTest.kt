package dev.puremusic.android

import dev.puremusic.android.domain.UpdateCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {
    private val hour = 60L * 60L * 1000L

    @Test
    fun checkRunsAtMostOncePerDay() {
        val day = 24L * hour
        val now = 1_000_000_000_000L
        assertTrue(UpdateCheck.shouldCheck(now, 0L))
        assertFalse(UpdateCheck.shouldCheck(now, now - hour))
        assertFalse(UpdateCheck.shouldCheck(now, now - day + 1))
        assertTrue(UpdateCheck.shouldCheck(now, now - day))
        assertTrue(UpdateCheck.shouldCheck(now, now - day - hour))
        assertEquals(day, UpdateCheck.CHECK_INTERVAL_MS)
    }

    @Test
    fun versionParsingAndComparison() {
        assertEquals(listOf(0, 1, 27), UpdateCheck.parseVersion("v0.1.27"))
        assertEquals(listOf(1, 2), UpdateCheck.parseVersion("Release 1.2-beta"))
        assertNull(UpdateCheck.parseVersion("nightly"))
        assertTrue(UpdateCheck.isNewer("0.1.27", "0.1.26"))
        assertTrue(UpdateCheck.isNewer("v0.2.0", "0.1.99"))
        assertTrue(UpdateCheck.isNewer("1.0", "0.9.9"))
        assertTrue(UpdateCheck.isNewer("0.1.27.1", "0.1.27"))
        assertFalse(UpdateCheck.isNewer("0.1.26", "0.1.26"))
        assertFalse(UpdateCheck.isNewer("0.1.25", "0.1.26"))
        assertFalse(UpdateCheck.isNewer("0.1.26", "0.1.26.1"))
        assertFalse(UpdateCheck.isNewer("garbage", "0.1.26"))
    }

    @Test
    fun parsesLatestReleaseWithApkAsset() {
        val json = """
            {
              "tag_name": "v0.1.30",
              "name": "PureMusic Android 0.1.30",
              "html_url": "https://github.com/lastochka4225/puremusic-android/releases/tag/v0.1.30",
              "body": "Что нового: импорт папки, отсев коротких файлов и проверка дубликатов.",
              "assets": [
                {"name": "notes.txt", "browser_download_url": "https://example.com/notes.txt"},
                {"name": "PureMusic-Android-0.1.30.apk", "browser_download_url": "https://example.com/dl/PureMusic-Android-0.1.30.apk"}
              ]
            }
        """.trimIndent()
        val info = UpdateCheck.parseLatestRelease(json, "0.1.27")
        assertNotNull(info)
        assertEquals("0.1.30", info!!.version)
        assertEquals("v0.1.30", info.tag)
        assertEquals("https://example.com/dl/PureMusic-Android-0.1.30.apk", info.downloadUrl)
        assertTrue(info.releaseUrl.endsWith("/v0.1.30"))
        assertTrue(info.notes.startsWith("Что нового"))
    }

    @Test
    fun releaseWithoutApkFallsBackToReleasePage() {
        val json = """{"tag_name":"v0.2.0","html_url":"https://github.com/x/y/releases/tag/v0.2.0","body":"","assets":[]}"""
        val info = UpdateCheck.parseLatestRelease(json, "0.1.27")
        assertNotNull(info)
        assertNull(info!!.downloadUrl)
        assertEquals("https://github.com/x/y/releases/tag/v0.2.0", info.releaseUrl)
    }

    @Test
    fun sameOrOlderReleaseIsNotShown() {
        val json = """{"tag_name":"v0.1.27","html_url":"https://example.com","assets":[]}"""
        assertNull(UpdateCheck.parseLatestRelease(json, "0.1.27"))
        val older = """{"tag_name":"v0.1.20","html_url":"https://example.com","assets":[]}"""
        assertNull(UpdateCheck.parseLatestRelease(older, "0.1.27"))
    }

    @Test
    fun malformedAnswerIsIgnored() {
        assertNull(UpdateCheck.parseLatestRelease("", "0.1.27"))
        assertNull(UpdateCheck.parseLatestRelease("not json", "0.1.27"))
        assertNull(UpdateCheck.parseLatestRelease("{}", "0.1.27"))
        assertNull(UpdateCheck.parseLatestRelease("""{"tag_name":"nightly"}""", "0.1.27"))
    }

    @Test
    fun updateApkFileNameIsSanitized() {
        assertEquals("PureMusic-0.1.36.apk", dev.puremusic.android.domain.UpdateCheck.updateApkFileName("0.1.36"))
        assertEquals("PureMusic-v0.2_beta.apk", dev.puremusic.android.domain.UpdateCheck.updateApkFileName("v0.2/beta"))
        assertEquals("PureMusic-update.apk", dev.puremusic.android.domain.UpdateCheck.updateApkFileName("   "))
    }

    @Test
    fun notesAreTruncated() {
        val longNotes = "x".repeat(2000)
        val json = """{"tag_name":"v9.9.9","html_url":"https://e","body":"$longNotes","assets":[]}"""
        val info = UpdateCheck.parseLatestRelease(json, "0.1.27")
        assertNotNull(info)
        assertEquals(600, info!!.notes.length)
    }
}
