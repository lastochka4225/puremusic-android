package dev.puremusic.android

import dev.puremusic.android.domain.NormalizationMode
import dev.puremusic.android.domain.normalizationGainDb
import dev.puremusic.android.domain.normalizationVolume
import org.junit.Assert.assertEquals
import org.junit.Test

class LoudnessTest {
    @Test
    fun `loud track is attenuated to target and quiet track is not boosted`() {
        assertEquals(-6f, normalizationGainDb(-8f, -14f), 0.001f)
        assertEquals(0f, normalizationGainDb(-24f, -14f), 0.001f)
        assertEquals(0f, normalizationGainDb(null, -14f), 0.001f)
        assertEquals(0f, normalizationGainDb(-8f, null), 0.001f)
        assertEquals(-18f, normalizationGainDb(10f, -14f), 0.001f)
    }

    @Test
    fun `volume converts db gain to linear and respects mode targets`() {
        assertEquals(0.501f, normalizationVolume(-8f, NormalizationMode.STANDARD.targetDb), 0.01f)
        assertEquals(1f, normalizationVolume(-24f, NormalizationMode.STANDARD.targetDb), 0.001f)
        assertEquals(1f, normalizationVolume(-8f, NormalizationMode.OFF.targetDb), 0.001f)
        val loudTarget = normalizationVolume(-8f, NormalizationMode.LOUD.targetDb)
        val standardTarget = normalizationVolume(-8f, NormalizationMode.STANDARD.targetDb)
        assertEquals(true, loudTarget > standardTarget)
    }
}
