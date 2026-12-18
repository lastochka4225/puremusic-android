package dev.puremusic.android.domain

import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.TrackEntity
import java.time.LocalDate
import kotlin.math.abs

private fun stableNoise(seed: String): Long =
    (seed.hashCode().toLong() and 0x7fffffffL).let { it * 1_000_003L }

/**
 * Local "My Wave": prefers the current/liked artists and fills the rest with a
 * deterministic per-session shuffle. [mood] gently re-ranks tracks by their analysis
 * (tempo, loudness, major/minor) and novelty when the user moves mood sliders;
 * neutral mood keeps the original ordering.
 */
fun myWave(
    tracks: List<TrackEntity>,
    seedArtist: String?,
    seed: Long,
    limit: Int = 25,
    analyses: Map<String, AnalysisEntity> = emptyMap(),
    seedTrackUri: String? = null,
    mood: WaveMood = WaveMood(),
): List<TrackEntity> {
    if (tracks.isEmpty()) return emptyList()
    val cleanMood = mood.sanitized()
    val likedArtists = tracks.asSequence().filter { it.liked }.map { it.artist.lowercase() }.toSet()
    val seedAnalysis = seedTrackUri?.let { analyses[it] }
    val seedBpm = seedAnalysis?.bpm
    val seedCamelot = seedAnalysis?.camelot
    return tracks
        .map { track ->
            val noise = (stableNoise("$seed:${track.uri}") % 1_000_000L).toDouble() / 1_000_000.0
            var score = noise * 0.05
            if (likedArtists.contains(track.artist.lowercase())) score += 0.7
            if (!seedArtist.isNullOrBlank() && track.artist.equals(seedArtist, ignoreCase = true)) score += 1.5
            if (track.uri != seedTrackUri) {
                val analysis = analyses[track.uri]
                if (analysis != null) {
                    if (tempoCompatible(seedBpm, analysis.bpm)) score += 0.25
                    if (camelotCompatible(seedCamelot, analysis.camelot)) score += 0.25
                }
            }
            score += moodBonus(track, analyses[track.uri], cleanMood)
            track to score
        }
        .sortedWith(
            compareByDescending<Pair<TrackEntity, Double>> { it.second }
                .thenBy { it.first.title.lowercase() },
        )
        .take(limit)
        .map { it.first }
}

/**
 * Следующая порция «Моей волны» для бесконечного воспроизведения.
 * 1) Сначала — треки, которые ещё не звучали в этой сессии и не проигрывались
 *    за последние сутки (по истории [history]).
 * 2) Если свежие закончились — повторять можно, но только то, что звучало
 *    давнее всего (то есть не чаще, чем раз в сутки для каждого трека),
 *    и никогда — текущий трек.
 */
fun nextWaveBatch(
    tracks: List<TrackEntity>,
    sessionPlayed: Set<String>,
    history: Map<String, Long>,
    nowMs: Long,
    nowPlayingUri: String?,
    seedArtist: String?,
    seed: Long,
    analyses: Map<String, AnalysisEntity> = emptyMap(),
    mood: WaveMood = WaveMood(),
    limit: Int = 15,
    cooldownMs: Long = WAVE_COOLDOWN_MS,
): List<TrackEntity> {
    if (tracks.isEmpty()) return emptyList()
    val recent = waveCooldownSet(history, nowMs, cooldownMs)
    val fresh = tracks.filter { it.uri !in sessionPlayed && it.uri !in recent && it.uri != nowPlayingUri }
    if (fresh.isNotEmpty()) {
        return myWave(
            tracks = fresh,
            seedArtist = seedArtist,
            seed = seed,
            limit = limit,
            analyses = analyses,
            seedTrackUri = nowPlayingUri,
            mood = mood,
        )
    }
    // Свежих не осталось: повторяем самые давние треки (по одному «кругу» от старых
    // к новым), текущий трек не трогаем — так повторы максимально разнесены по времени.
    val candidates = tracks.filter { it.uri != nowPlayingUri }
    if (candidates.isEmpty()) return emptyList()
    val oldestTime = candidates.minOf { history[it.uri] ?: Long.MIN_VALUE }
    val tier = candidates.filter { (history[it.uri] ?: Long.MIN_VALUE) == oldestTime }
    val pool = tier.ifEmpty { candidates }
    return myWave(
        tracks = pool,
        seedArtist = seedArtist,
        seed = seed,
        limit = minOf(limit, pool.size),
        analyses = analyses,
        seedTrackUri = nowPlayingUri,
        mood = mood,
    )
}

private fun moodBonus(track: TrackEntity, analysis: AnalysisEntity?, mood: WaveMood): Double {
    var bonus = 0.0
    bonus += axisBonus(mood.tempo, moodTempo(analysis), 0.6)
    bonus += axisBonus(mood.energy, moodEnergy(analysis), 0.6)
    bonus += axisBonus(mood.valence, moodValence(analysis), 0.6)
    bonus += axisBonus(mood.novelty, moodNovelty(track), 0.8)
    return bonus
}

private fun axisBonus(target: Float, feature: Float?, weight: Double): Double {
    val deviation = abs(target - 0.5f) * 2f
    if (deviation < 0.03f || feature == null) return 0.0
    val match = 1.0 - abs(feature - target)
    return weight * deviation * match
}

private fun moodTempo(analysis: AnalysisEntity?): Float? {
    val bpm = analysis?.bpm ?: return null
    if (bpm !in 30..260) return null
    return ((bpm - 60f) / 120f).coerceIn(0f, 1f)
}

private fun moodEnergy(analysis: AnalysisEntity?): Float? {
    if (analysis == null) return null
    val db = if (analysis.lufs > -100f) analysis.lufs else analysis.loudnessDb
    if (!db.isFinite() || db <= -90f) return null
    return ((db + 30f) / 25f).coerceIn(0f, 1f)
}

private fun moodValence(analysis: AnalysisEntity?): Float? {
    val key = analysis?.keyName
    if (!key.isNullOrBlank()) {
        if (key.contains(" maj", ignoreCase = true)) return 1f
        if (key.contains(" min", ignoreCase = true)) return 0f
    }
    val camelot = analysis?.camelot
    if (!camelot.isNullOrBlank()) {
        return when (camelot.last().uppercaseChar()) {
            'B' -> 1f
            'A' -> 0f
            else -> null
        }
    }
    return null
}

private fun moodNovelty(track: TrackEntity): Float {
    val familiarity = (if (track.liked) 0.5f else 0f) + (track.playCount.coerceIn(0, 10) / 20f)
    return (1f - familiarity).coerceIn(0f, 1f)
}

/**
 * Deterministic playlist for a calendar day: liked tracks first, then a stable
 * day-seeded selection from the rest. Reopening the app on the same day gives the same mix.
 */
fun dailyPlaylist(
    tracks: List<TrackEntity>,
    day: LocalDate,
    limit: Int = 20,
): List<TrackEntity> {
    if (tracks.isEmpty()) return emptyList()
    val seed = day.toEpochDay()
    val liked = tracks.filter { it.liked }
        .sortedBy { stableNoise("$seed:liked:${it.uri}") }
    val rest = tracks.filterNot { it.liked }
        .sortedBy { stableNoise("$seed:rest:${it.uri}") }
    return (liked + rest).take(limit)
}
