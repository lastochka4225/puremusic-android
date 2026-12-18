package dev.puremusic.android.domain

import kotlin.math.log2
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Стили-«эдиты» трека (порт StylePreset/StyleParams из iOS-проекта): одна кнопка —
 * узнаваемое звучание. Поддерживаются стили без стемов и без рубки по сетке.
 * `intensity` 0…1 линейно интерполирует параметры между «слабо / средне / сильно».
 */
enum class TrackStyle(
    val id: String,
    val title: String,
    val subtitle: String,
    val tag: String,
    val supported: Boolean = true,
    val hint: String? = null,
    val needsGrid: Boolean = false,
    val needsStems: Boolean = false,
) {
    NIGHTCORE("nightcore", "Nightcore", "быстрее и выше", "nightcore"),
    SPED_UP("sped_up", "Sped up", "чуть быстрее", "sped up"),
    SLOWED_REVERB("slowed_reverb", "Slowed + reverb", "медленно, в зале", "slowed reverb"),
    DAYCORE("daycore", "Daycore", "медленнее и ниже", "daycore"),
    SUPER_SLOWED("super_slowed", "Super slowed", "очень медленно, долгий хвост", "super slowed"),
    LOFI("lofi", "Lo-fi", "тёплый шум кассеты", "lo-fi"),
    VAPORWAVE("vaporwave", "Vaporwave", "замедленный ретро-сон", "vaporwave"),
    EIGHT_D("8d", "8D", "звук кружит вокруг головы", "8D"),
    BASS_BOOSTED("bass_boosted", "Bass boosted", "бас в пол", "bass boosted"),
    ANOTHER_ROOM("another_room", "Из другой комнаты", "вечеринка за стеной", "из другой комнаты"),
    CHOPPED_SCREWED("chopped_screwed", "Chopped & Screwed", "медленно, с повторами", "chopped & screwed", needsGrid = true),
    MINUS("minus", "Минус", "без вокала", "минус", hint = "нужны стемы", needsStems = true),
    ACAPELLA("acapella", "Акапелла", "только вокал", "акапелла", hint = "нужны стемы", needsStems = true);

    companion object {
        const val DEFAULT_INTENSITY = 0.5f

        /** «Название (nightcore)». */
        fun titleOf(title: String, style: TrackStyle): String {
            val base = title.trim().ifEmpty { "Без названия" }
            return "$base (${style.tag})"
        }
    }
}

/** Состояние рендера стиля трека для UI. */
data class StyleRenderUiState(
    val running: Boolean = false,
    val trackUri: String? = null,
    val styleId: String? = null,
    val progress: Float = 0f,
    val error: String? = null,
    val doneTitle: String? = null,
)

data class ReverbSpec(
    val room: Room,
    val wetPercent: Double,
    val tailSeconds: Double,
) {
    enum class Room { SMALL_ROOM, LARGE_HALL, CATHEDRAL, PLATE }
}

data class Pan8DSpec(
    val width: Double,
    val maxItdMs: Double = 0.66,
    val shadowHz: Double,
    val periodSeconds: Double = 10.0,
)

data class WowSpec(
    val depthMs: Double,
    val rateHz: Double,
    val flutterMs: Double,
    val flutterHz: Double,
)

data class ChorusSpec(
    val mix: Double,
    val baseMs: Double,
    val depthMs: Double,
    val rateHz: Double,
)

data class CrushSpec(val bits: Int, val hold: Int)

data class CrackleSpec(val levelDb: Double, val clicksPerSecond: Double)

data class ChopSpec(val everyBars: Int, val stutter: Boolean)

/** Сильные доли трека (время исходного трека, мс) и размер такта для стилей с сеткой. */
data class StyleGrid(val downbeatsMs: List<Long>, val meter: Int = 4)

/** Параметры стиля; частоты и времена — «как слышно» после varispeed. */
data class StyleParams(
    val speed: Double = 1.0,
    val highShelfHz: Double = 6_000.0,
    val highShelfDb: Double = 0.0,
    val lowShelfHz: Double = 80.0,
    val lowShelfDb: Double = 0.0,
    val lowPassHz: Double? = null,
    val lowPassStages: Int = 1,
    val reverb: ReverbSpec? = null,
    val wow: WowSpec? = null,
    val chorus: ChorusSpec? = null,
    val pan8D: Pan8DSpec? = null,
    val crush: CrushSpec? = null,
    val saturationDrive: Double? = null,
    val crackle: CrackleSpec? = null,
    val chop: ChopSpec? = null,
) {
    /** Varispeed: темп и тон вместе (×1.25 — на 3.86 полутона выше). */
    val pitchCents: Double get() = 1_200.0 * log2(max(speed, 0.01))
    val tailSeconds: Double get() = reverb?.tailSeconds ?: 0.0
}

object StylePresets {
    /** Кусочно-линейно: 0 → low, 0.5 → mid, 1 → high. */
    fun scale(low: Double, mid: Double, high: Double, t: Double): Double {
        val x = t.coerceIn(0.0, 1.0)
        return if (x <= 0.5) {
            val u = x * 2
            low * (1 - u) + mid * u
        } else {
            val u = (x - 0.5) * 2
            mid * (1 - u) + high * u
        }
    }

    fun params(style: TrackStyle, intensity: Float): StyleParams {
        val t = intensity.toDouble().coerceIn(0.0, 1.0)
        fun s(low: Double, mid: Double, high: Double) = scale(low, mid, high, t)
        return when (style) {
            TrackStyle.NIGHTCORE -> StyleParams(
                speed = s(1.15, 1.25, 1.35),
                highShelfDb = s(1.0, 2.5, 4.0),
            )
            TrackStyle.SPED_UP -> StyleParams(speed = s(1.08, 1.15, 1.25))
            TrackStyle.SLOWED_REVERB -> StyleParams(
                speed = s(0.92, 0.85, 0.78),
                lowPassHz = s(12_000.0, 9_000.0, 6_500.0),
                reverb = ReverbSpec(ReverbSpec.Room.LARGE_HALL, s(20.0, 35.0, 50.0), 3.0),
            )
            TrackStyle.DAYCORE -> StyleParams(speed = s(0.88, 0.80, 0.72))
            TrackStyle.SUPER_SLOWED -> StyleParams(
                speed = s(0.78, 0.70, 0.62),
                reverb = ReverbSpec(ReverbSpec.Room.CATHEDRAL, s(30.0, 45.0, 60.0), 5.0),
            )
            TrackStyle.LOFI -> StyleParams(
                lowPassHz = s(6_000.0, 4_500.0, 3_000.0),
                crush = CrushSpec(bits = s(14.0, 12.0, 9.0).toInt(), hold = s(1.0, 2.0, 3.0).toInt()),
                wow = WowSpec(depthMs = s(0.5, 1.2, 2.2), rateHz = 0.6, flutterMs = s(0.03, 0.06, 0.1), flutterHz = 5.5),
                crackle = CrackleSpec(levelDb = s(-46.0, -38.0, -31.0), clicksPerSecond = s(3.0, 6.0, 10.0)),
            )
            TrackStyle.VAPORWAVE -> StyleParams(
                speed = s(0.86, 0.80, 0.74),
                lowPassHz = s(8_000.0, 6_000.0, 4_500.0),
                chorus = ChorusSpec(mix = s(0.12, 0.22, 0.35), baseMs = 15.0, depthMs = 4.0, rateHz = 0.8),
                wow = WowSpec(depthMs = s(0.4, 0.9, 1.6), rateHz = 0.5, flutterMs = 0.0, flutterHz = 0.0),
                reverb = ReverbSpec(ReverbSpec.Room.PLATE, s(20.0, 30.0, 45.0), 3.0),
            )
            TrackStyle.EIGHT_D -> StyleParams(
                pan8D = Pan8DSpec(width = s(0.55, 0.8, 0.95), shadowHz = s(6_000.0, 4_000.0, 2_500.0)),
                reverb = ReverbSpec(ReverbSpec.Room.SMALL_ROOM, s(8.0, 12.0, 18.0), 1.0),
            )
            TrackStyle.BASS_BOOSTED -> StyleParams(
                lowShelfDb = s(5.0, 9.0, 12.0),
                saturationDrive = s(1.5, 2.5, 4.0),
            )
            TrackStyle.ANOTHER_ROOM -> StyleParams(
                lowPassHz = s(1_200.0, 800.0, 500.0),
                lowPassStages = 2,
                reverb = ReverbSpec(ReverbSpec.Room.SMALL_ROOM, s(15.0, 25.0, 35.0), 1.5),
            )
            TrackStyle.CHOPPED_SCREWED -> StyleParams(
                speed = s(0.82, 0.75, 0.68),
                chop = ChopSpec(
                    everyBars = s(8.0, 4.0, 2.0).roundToInt().coerceAtLeast(1),
                    stutter = t >= 0.75,
                ),
            )
            else -> StyleParams()
        }
    }
}
