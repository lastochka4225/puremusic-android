package dev.puremusic.android.domain

import dev.puremusic.android.analysis.AudioAnalysis
import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.TrackEntity
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Трейты трека для порядка переходов (порт HarmonicOrder/EnergyArc из iOS-проекта):
 * темп, тональность (Camelot), уровень вступления и концовки в дБ.
 */
data class TransitionTraits(
    val bpm: Double,
    val key: Pair<Int, Char>?,
    val introDb: Double?,
    val outroDb: Double?,
)

/**
 * Порядок переходов: перемешанные треки переставляются в окне так, чтобы соседи
 * сводились по Камелоту, темпу и энергии. Счёт пары = 0.5·K + 0.3·T + 0.2·E;
 * жадно, на каждое место — лучший из window ближайших по прежнему порядку.
 * Треки без анализа остаются на своих местах и начинают счёт с чистого листа.
 */
object HarmonicOrder {
    const val DEFAULT_WINDOW = 6
    private const val KEY_WEIGHT = 0.5
    private const val TEMPO_WEIGHT = 0.3
    private const val ENERGY_WEIGHT = 0.2
    private const val TEMPO_SPAN = 0.06
    private const val ENERGY_SPAN_DB = 12.0
    private const val UNKNOWN = 0.5

    fun keyScore(from: Pair<Int, Char>?, to: Pair<Int, Char>?): Double {
        if (from == null || to == null) return UNKNOWN
        val d = ((to.first - from.first) % 12 + 12) % 12
        val step = min(d, 12 - d)
        return if (from.second == to.second) {
            when (step) {
                0 -> 1.0
                1 -> 0.9
                2 -> 0.4
                else -> 0.0
            }
        } else {
            when (step) {
                0 -> 0.8
                1 -> 0.5
                else -> 0.0
            }
        }
    }

    /** Октавная поправка темпа: m = 2 — входящий вдвое быстрее, m = 0.5 — вдвое медленнее. */
    fun octave(outgoingBpm: Double, incomingBpm: Double): Double {
        var best = 1.0
        var bestError = abs(ln(incomingBpm / outgoingBpm))
        for (m in doubleArrayOf(2.0, 0.5)) {
            val error = abs(ln(incomingBpm / (m * outgoingBpm)))
            if (error < bestError) {
                best = m
                bestError = error
            }
        }
        return best
    }

    fun tempoScore(from: TransitionTraits, to: TransitionTraits): Double {
        if (from.bpm <= 0.0 || to.bpm <= 0.0) return 0.0
        val m = octave(from.bpm, to.bpm)
        val rho = to.bpm / (m * from.bpm)
        return max(0.0, 1.0 - abs(rho - 1.0) / TEMPO_SPAN)
    }

    fun energyScore(outroDb: Double?, introDb: Double?): Double =
        if (outroDb == null || introDb == null) UNKNOWN else max(0.0, 1.0 - abs(introDb - outroDb) / ENERGY_SPAN_DB)

    fun score(from: TransitionTraits?, to: TransitionTraits): Double {
        if (from == null) return UNKNOWN
        return KEY_WEIGHT * keyScore(from.key, to.key) +
            TEMPO_WEIGHT * tempoScore(from, to) +
            ENERGY_WEIGHT * energyScore(from.outroDb, to.introDb)
    }

    fun <T> arrange(
        items: List<T>,
        after: TransitionTraits? = null,
        window: Int = DEFAULT_WINDOW,
        traits: (T) -> TransitionTraits?,
    ): List<T> {
        if (items.size < 2) return items
        val known = items.map(traits)
        val pool = items.indices.filter { known[it] != null }.toMutableList()
        val result = items.toMutableList()
        var last = after
        for (position in items.indices) {
            if (known[position] == null) {
                last = null
                continue
            }
            if (pool.isEmpty()) break
            var best = pool.first()
            var bestScore = Double.NEGATIVE_INFINITY
            for (candidate in pool.take(max(1, window))) {
                val s = score(last, known[candidate]!!)
                if (s > bestScore) {
                    best = candidate
                    bestScore = s
                }
            }
            result[position] = items[best]
            pool.remove(best)
            last = known[best]
        }
        return result
    }
}

/**
 * Дуга энергии «На каждый день»: тихо → пик на 60 % → тихо. Места треков с
 * признаками переназначаются по уровню 0.7·громкость + 0.3·темп; места без
 * признаков не меняются. Внутри полос по [BAND] мест порядок решает HarmonicOrder.
 */
object EnergyArc {
    const val PEAK = 0.6
    const val BAND = 3
    private const val LOUDNESS_WEIGHT = 0.7
    private const val QUIET_DB = -30.0
    private const val LOUD_DB = -6.0
    private const val SLOW_BPM = 70.0
    private const val FAST_BPM = 170.0

    private fun clamp(value: Double): Double = value.coerceIn(0.0, 1.0)

    fun level(traits: TransitionTraits): Double {
        val tempo = clamp((traits.bpm - SLOW_BPM) / (FAST_BPM - SLOW_BPM))
        val known = listOfNotNull(traits.introDb, traits.outroDb)
        if (known.isEmpty()) return tempo
        val db = known.average()
        return LOUDNESS_WEIGHT * clamp((db - QUIET_DB) / (LOUD_DB - QUIET_DB)) + (1 - LOUDNESS_WEIGHT) * tempo
    }

    fun target(slot: Int, count: Int): Double {
        if (count <= 1) return 0.0
        val x = slot.toDouble() / (count - 1)
        return if (x <= PEAK) x / PEAK else (1.0 - x) / (1.0 - PEAK)
    }

    fun <T> arrange(items: List<T>, traits: (T) -> TransitionTraits?): List<T> {
        val known = items.indices.filter { traits(items[it]) != null }
        val k = known.size
        if (k < 3) return items
        val quietFirst = known.indices.sortedWith(
            compareBy({ level(traits(items[known[it]])!!) }, { it }),
        )
        val slotsByTarget = (0 until k).sortedWith(compareBy({ target(it, k) }, { it }))
        val arc = IntArray(k)
        slotsByTarget.forEachIndexed { rank, slot -> arc[slot] = quietFirst[rank] }
        val rising = (0 until k).count { it.toDouble() / (k - 1) <= PEAK }
        val ordered = mutableListOf<Int>()
        var previous: TransitionTraits? = null
        for (range in listOf(0 until rising, rising until k)) {
            if (range.isEmpty()) continue
            var start = range.first
            while (start <= range.last) {
                val end = min(start + BAND, range.last + 1)
                val chunk = (start until end).map { arc[it] }
                val chained = HarmonicOrder.arrange(chunk, previous) { traits(items[known[it]]) }
                ordered += chained
                previous = chained.lastOrNull()?.let { traits(items[known[it]]) }
                start = end
            }
        }
        val result = items.toMutableList()
        ordered.forEachIndexed { slot, entry -> result[known[slot]] = items[known[entry]] }
        return result
    }
}

enum class DailyKind(val key: String, val badge: String?) {
    FAMILIAR("familiar", null),
    GEM("gem", "давно не слушал"),
    LIBRARY("library", null),
}

data class DailyWaveEntry(
    val uri: String,
    val kind: DailyKind,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
)

data class DailyWavePlan(
    val day: String,
    val createdAt: Long,
    val entries: List<DailyWaveEntry>,
) {
    val totalDurationMs: Long get() = entries.sumOf { it.durationMs }
    val isShort: Boolean get() = entries.size < DailyWave.MIN_COUNT
}

/** Состояние вкладки/экрана «На каждый день» для UI. */
data class DailyWaveUiState(
    val day: String = "",
    val loading: Boolean = false,
    val entries: List<DailyWaveEntry> = emptyList(),
    val error: String? = null,
)

/**
 * План «На каждый день» (порт DailyPlan из iOS-проекта, локальная версия без сети):
 * цель 25 треков и до 100 минут, корзины «знакомые» (лайки/недавно играли),
 * «забытые» (не трогали 60+ дней), остальное — библиотека. Вчерашнее не повторяется,
 * при «Обновить» заменённые треки уходят в конец очереди. Порядок — дуга энергии.
 */
object DailyWave {
    const val TARGET = 25
    const val FAMILIAR_COUNT = 12
    const val GEM_COUNT = 5
    const val MAX_DURATION_MS = 100 * 60_000L
    const val MIN_COUNT = 5
    private const val RECENT_WINDOW_MS = 14L * 86_400_000L
    private const val GEM_AGE_MS = 60L * 86_400_000L

    fun dayKey(day: LocalDate): String = day.toString()

    fun dayTitle(dayKey: String): String {
        val date = runCatching { LocalDate.parse(dayKey) }.getOrNull() ?: LocalDate.now()
        val months = listOf(
            "января", "февраля", "марта", "апреля", "мая", "июня",
            "июля", "августа", "сентября", "октября", "ноября", "декабря",
        )
        return "${date.dayOfMonth} ${months[date.monthValue - 1]}"
    }

    /** FNV-1a 64: стабильное число на пару «день|id». */
    fun noise(day: String, id: String): Long {
        var hash = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
        for (byte in "$day|$id".toByteArray(Charsets.UTF_8)) {
            hash = hash xor (byte.toLong() and 0xff)
            hash *= 0x100000001b3L
        }
        return hash
    }

    /** Трейты трека из строки анализа; null — сетки/темпа нет, порядок трек не двигает. */
    fun traitsOf(analysis: AnalysisEntity?): TransitionTraits? {
        analysis ?: return null
        val bpm = analysis.bpm?.takeIf { it in 40..220 }?.toDouble() ?: return null
        val key = parseCamelot(analysis.camelot)
        val sections = runCatching { AudioAnalysis.decodeEnergySections(analysis.energySections) }.getOrDefault(emptyList())
        val intro = sections.filter { it.startMs < 20_000L }
            .takeIf { it.isNotEmpty() }?.map { it.levelDb.toDouble() }?.average()
        val end = sections.maxOfOrNull { it.endMs } ?: 0L
        val outro = if (sections.isEmpty() || end <= 0L) null else sections
            .filter { it.endMs > end - 10_000L }
            .takeIf { it.isNotEmpty() }?.map { it.levelDb.toDouble() }?.average()
        return TransitionTraits(bpm, key, intro, outro)
    }

    fun build(
        day: LocalDate,
        tracks: List<TrackEntity>,
        analyses: Map<String, AnalysisEntity> = emptyMap(),
        lastPlayedAt: Map<String, Long> = emptyMap(),
        yesterday: Set<String> = emptySet(),
        replaced: Set<String> = emptySet(),
        now: Long = System.currentTimeMillis(),
        target: Int = TARGET,
        maxDurationMs: Long = MAX_DURATION_MS,
    ): DailyWavePlan {
        val key = dayKey(day)
        val music = tracks.filter { !it.isPodcast }
        val recentCutoff = now - RECENT_WINDOW_MS
        val gemCutoff = now - GEM_AGE_MS

        // Меньший ярус — выше приоритет: 0 обычные, 1 играли недавно, 2 заменённые, 3 вчерашние.
        fun tier(track: TrackEntity): Int {
            val played = lastPlayedAt[track.uri] ?: 0L
            return when {
                track.uri in yesterday -> 3
                track.uri in replaced -> 2
                played >= recentCutoff -> 1
                else -> 0
            }
        }

        fun ranked(list: List<TrackEntity>): List<TrackEntity> = list
            .map { it to (tier(it) to noise(key, it.uri)) }
            .sortedWith(compareBy<Pair<TrackEntity, Pair<Int, Long>>> { it.second.first }.thenBy { it.second.second })
            .map { it.first }

        fun lastTouched(track: TrackEntity): Long = max(lastPlayedAt[track.uri] ?: 0L, track.addedAt)

        val gemPool = ranked(music.filter { !it.liked && lastTouched(it) <= gemCutoff })
        val gems = gemPool.take(GEM_COUNT)
        val gemUris = gems.map { it.uri }.toSet()
        val familiarPool = ranked(
            music.filter { it.uri !in gemUris && (it.liked || (lastPlayedAt[it.uri] ?: 0L) > 0L) },
        )
        val familiar = familiarPool.take(FAMILIAR_COUNT)
        val familiarUris = familiar.map { it.uri }.toSet()
        val ownUris = gemUris + familiarUris
        val kinds = HashMap<String, DailyKind>()
        gems.forEach { kinds[it.uri] = DailyKind.GEM }
        familiar.forEach { kinds[it.uri] = DailyKind.FAMILIAR }
        val libraryPool = ranked(music.filter { it.uri !in ownUris })
        libraryPool.forEach { kinds.putIfAbsent(it.uri, DailyKind.LIBRARY) }

        val picked = mutableListOf<TrackEntity>()
        var totalMs = 0L
        // Знакомые и забытые чередуются между собой по (взято + 0.5) / всего.
        val ownBuckets = listOf(gems, familiar)
        val takenOwn = IntArray(ownBuckets.size)
        while (picked.size < target && totalMs < maxDurationMs) {
            var best = -1
            var bestScore = Double.POSITIVE_INFINITY
            for (b in ownBuckets.indices) {
                if (takenOwn[b] >= ownBuckets[b].size) continue
                val score = (takenOwn[b] + 0.5) / ownBuckets[b].size
                if (score < bestScore) {
                    best = b
                    bestScore = score
                }
            }
            if (best < 0) break
            val track = ownBuckets[best][takenOwn[best]++]
            picked += track
            totalMs += track.durationMs
        }
        // Затем добираем из остальной библиотеки (вчерашние и заменённые — в конце).
        for (track in libraryPool) {
            if (picked.size >= target || totalMs >= maxDurationMs) break
            picked += track
            totalMs += track.durationMs
        }

        val traits: (TrackEntity) -> TransitionTraits? = { traitsOf(analyses[it.uri]) }
        val arc = EnergyArc.arrange(picked) { traits(it) }
        return DailyWavePlan(
            day = key,
            createdAt = now,
            entries = arc.map { track ->
                DailyWaveEntry(
                    uri = track.uri,
                    kind = kinds[track.uri] ?: DailyKind.LIBRARY,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    durationMs = track.durationMs,
                )
            },
        )
    }

    fun encode(plan: DailyWavePlan): String = JSONObject().apply {
        put("day", plan.day)
        put("createdAt", plan.createdAt)
        put("entries", JSONArray().apply {
            plan.entries.forEach { entry ->
                put(JSONObject().apply {
                    put("uri", entry.uri)
                    put("kind", entry.kind.key)
                    put("title", entry.title)
                    put("artist", entry.artist)
                    put("album", entry.album)
                    put("durationMs", entry.durationMs)
                })
            }
        })
    }.toString()

    fun decode(raw: String?): DailyWavePlan? = runCatching {
        if (raw.isNullOrBlank()) return null
        val root = JSONObject(raw)
        val day = root.optString("day")
        if (day.isBlank()) return null
        val array = root.optJSONArray("entries") ?: return null
        val entries = buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val uri = item.optString("uri")
                if (uri.isBlank()) continue
                val kind = DailyKind.values().firstOrNull { it.key == item.optString("kind") } ?: DailyKind.LIBRARY
                add(
                    DailyWaveEntry(
                        uri = uri,
                        kind = kind,
                        title = item.optString("title"),
                        artist = item.optString("artist"),
                        album = item.optString("album"),
                        durationMs = item.optLong("durationMs", 0L),
                    ),
                )
            }
        }
        DailyWavePlan(day = day, createdAt = root.optLong("createdAt", 0L), entries = entries)
    }.getOrNull()
}
