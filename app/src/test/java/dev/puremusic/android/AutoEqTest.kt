package dev.puremusic.android

import dev.puremusic.android.analysis.AutoEqParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AutoEqTest {
    @Test
    fun `parses autoeq param eq text and approximates curve at 10 bands`() {
        val text = """
            Preamp: -6.5 dB
            Filter 1: ON PK Fc 1000 Hz Gain 6.0 dB Q 1.40
            Filter 2: OFF PK Fc 200 Hz Gain 3.0 dB Q 1.00
            Filter 3: ON LSC Fc 105 Hz Gain 4.0 dB Q 0.70
            Filter 4: ON HSC Fc 10000 Hz Gain -3.0 dB Q 0.70
        """.trimIndent()
        val profile = AutoEqParser.parse(text)
        assertEquals(-6.5f, profile.preampDb, 0.001f)
        assertEquals(3, profile.filters.size)
        val gains = profile.bandGainsDb()
        assertEquals(10, gains.size)
        // 1 kHz band index 5 should be dominated by the +6 dB PK filter.
        assertTrue("1k gain=${gains[5]}", abs(gains[5] - 6f) < 1.2f)
        // Low shelf boosts 31 Hz; high shelf cuts 16 kHz.
        assertTrue("31 gain=${gains[0]}", gains[0] > 2f)
        assertTrue("16k gain=${gains[9]}", gains[9] < -1f)
    }

    @Test
    fun `preamp is derived when absent and invalid text is rejected`() {
        val derived = AutoEqParser.parse("Filter 1: ON PK Fc 1000 Hz Gain 8.0 dB Q 1.0")
        assertTrue(derived.preampDb < 0f)
        assertTrue(derived.preampDb >= -12f)
        val flat = AutoEqParser.parse("Preamp: 0 dB")
        assertTrue(flat.filters.isEmpty())
        assertEquals(List(10) { 0f }, flat.bandGainsDb())
        var failed = false
        try {
            AutoEqParser.parse("not an autoeq file")
        } catch (_: IllegalStateException) {
            failed = true
        }
        assertTrue(failed)
    }
}
