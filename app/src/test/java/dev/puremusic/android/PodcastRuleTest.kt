package dev.puremusic.android

import dev.puremusic.android.domain.nextPodcastThreshold
import dev.puremusic.android.domain.podcastThresholdLabel
import dev.puremusic.android.domain.shouldAutoMarkPodcast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastRuleTest {
    @Test
    fun `auto podcast rule respects threshold and off mode`() {
        assertFalse(shouldAutoMarkPodcast(60 * 60_000L, 0))
        assertFalse(shouldAutoMarkPodcast(19 * 60_000L, 20))
        assertTrue(shouldAutoMarkPodcast(20 * 60_000L, 20))
        assertTrue(shouldAutoMarkPodcast(90 * 60_000L, 60))
    }

    @Test
    fun `threshold options cycle and have labels`() {
        assertEquals("Выкл", podcastThresholdLabel(0))
        assertEquals("20 мин", podcastThresholdLabel(20))
        assertEquals(15, nextPodcastThreshold(0))
        assertEquals(20, nextPodcastThreshold(15))
        assertEquals(0, nextPodcastThreshold(60))
    }
}
