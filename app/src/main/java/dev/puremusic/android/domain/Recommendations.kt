package dev.puremusic.android.domain

import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.TrackEntity
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil

private fun stableNoise(seed: String): Long =
    (seed.hashCode().toLong() and 0x7fffffffL).let { it * 1_000_003L }

/** Параметры разнообразия «Моей волны». */
object WaveDiversity {
    /** Не больше двух треков одного исполнителя подряд. */
    const val MAX_CONSECUTIVE_ARTIST = 2
    /** Доля волны на одного исполнителя, когда в библиотеке достаточно артистов. */
    const val ARTIST_CAP_PART = 0.2
    /** Доля волны на один альбом, когда в библиотеке достаточно альбомов. */
    const val ALBUM_CAP_PART = 0.34
    /** Штраф за каждого уже выбранного исполнителя (мягкое чередование). */
    const val ARTIST_REPEAT_PENALTY = 0.25
    /** Штраф за каждый уже выбранный альбом. */
    const val ALBUM_REPEAT_PENALTY = 0.15
    /** Разброс порядка к концу волны: начало — лучшие совпадения, хвост разнообразнее. */
    const val TAIL_JITTER = 0.12
    /** Исполнитель, которого недавно пропустили в волне. */
    const val SKIPPED_ARTIST_PENALTY = 1.2
    /** Трек, который недавно пропустили в волне (почти исключение). */
    const val SKIPPED_TRACK_PENALTY = 3.0
    /** Трек, звучавший где-то в приложении последние часы. */
    const val RECENT_PLAY_PENALTY = 0.5
    /** Надбавка за каждое прослушивание исполнителя за окно вкуса. */
    const val TASTE_WEIGHT_PER_PLAY = 0.06
    const val TASTE_MAX_PLAYS = 10
}

private const val UNKNOWN_ALBUM = "локальная библиотека"

private fun artistKey(track: TrackEntity): String = track.artist.trim().lowercase().ifEmpty { "?" }

/** Неизвестный альбом не участвует в чередовании по альбомам. */
private fun albumKey(track: TrackEntity): String {
    val album = track.album.trim().lowercase()
    return if (album.isEmpty() || album == UNKNOWN_ALBUM) "" else album
}

/**
 * Local "My Wave": prefers the current/liked artists and fills the rest with a
 * deterministic per-session shuffle. [mood] gently re-ranks tracks by their analysis
 * (tempo, loudness, major/minor) and novelty when the user moves mood sliders;
 * neutral mood keeps the original ordering.
 *
 * [signals] добавляет историю прослушиваний в любом месте приложения, вкус по
 * исполнителям и штрафы за пропуски; [pickDiverse] чередует исполнителей и альбомы,
 * чтобы волна не скатывалась в одного артиста.
 */
fun myWave(
    tracks: List<TrackEntity>,
    seedArtist: String?,
    seed: Long,
    limit: Int = 25,
    analyses: Map<String, AnalysisEntity> = emptyMap(),
    seedTrackUri: String? = null,
    mood: WaveMood = WaveMood(),
    signals: WaveSignals = WaveSignals(),
    nowMs: Long = 0L,
): List<TrackEntity> {
    if (tracks.isEmpty() || limit <= 0) return emptyList()
    val cleanMood = mood.sanitized()
    val likedArtists = tracks.asSequence().filter { it.liked }.map { it.artist.lowercase() }.toSet()
    val seedAnalysis = seedTrackUri?.let { analyses[it] }
    val skippedArtists = signals.skippedArtists(nowMs)
    val skippedTracks = signals.skippedTracks(nowMs)
    val recentPlays = signals.playedSince(nowMs)
    val scored = tracks.map { track ->
        val noise = (stableNoise("$seed:${track.uri}") % 1_000_000L).toDouble() / 1_000_000.0
        var score = noise * 0.05
        val artist = artistKey(track)
        val artistSkipped = artist in skippedArtists
        // Пропущенный исполнитель не получает бонусов за лайк и текущий трек.
        if (!artistSkipped && likedArtists.contains(track.artist.lowercase())) score += 0.7
        if (!artistSkipped && !seedArtist.isNullOrBlank() && track.artist.equals(seedArtist, ignoreCase = true)) {
            score += 1.5
        }
        if (track.uri != seedTrackUri) {
            val analysis = analyses[track.uri]
            if (analysis != null) {
                if (tempoCompatible(seedAnalysis?.bpm, analysis.bpm)) score += 0.25
                if (camelotCompatible(seedAnalysis?.camelot, analysis.camelot)) score += 0.25
            }
        }
        score += moodBonus(track, analyses[track.uri], cleanMood)
        val plays = signals.artistPlays[artist] ?: 0
        if (plays > 0) {
            score += minOf(plays, WaveDiversity.TASTE_MAX_PLAYS) * WaveDiversity.TASTE_WEIGHT_PER_PLAY
        }
        if (track.uri in recentPlays) score -= WaveDiversity.RECENT_PLAY_PENALTY
        if (track.uri in skippedTracks) score -= WaveDiversity.SKIPPED_TRACK_PENALTY
        if (artistSkipped) score -= WaveDiversity.SKIPPED_ARTIST_PENALTY
        track to score
    }
    return pickDiverse(scored, limit, seed)
}

/**
 * Отбирает [limit] треков из [scored] (трек → вес): на каждом шаге берёт лучший
 * по весу с учётом чередования исполнителей и альбомов, небольшого штрафа за
 * повторы и случайного разброса в хвосте (детерминирован для одного [seed]).
 * Ограничения ослабляются, если иначе волну не заполнить.
 */
internal fun pickDiverse(
    scored: List<Pair<TrackEntity, Double>>,
    limit: Int,
    seed: Long,
): List<TrackEntity> {
    if (scored.isEmpty() || limit <= 0) return emptyList()
    val remaining = scored.toMutableList()
    val result = ArrayList<TrackEntity>(minOf(limit, remaining.size))
    val artistCounts = HashMap<String, Int>()
    val albumCounts = HashMap<String, Int>()
    val albumVariety = remaining.asSequence()
        .map { albumKey(it.first) }
        .filter { it.isNotEmpty() }
        .distinct()
        .count() >= 2
    fun albumOf(track: TrackEntity): String = if (albumVariety) albumKey(track) else ""
    val artistCap = maxOf(2, ceil(limit * WaveDiversity.ARTIST_CAP_PART).toInt())
    val albumCap = maxOf(2, ceil(limit * WaveDiversity.ALBUM_CAP_PART).toInt())
    var runArtist = ""
    var runArtistLen = 0
    var runAlbum = ""
    var runAlbumLen = 0

    while (result.size < limit && remaining.isNotEmpty()) {
        val position = result.size
        val jitterScale = WaveDiversity.TAIL_JITTER * position.toDouble() / limit
        fun effectiveScore(entry: Pair<TrackEntity, Double>): Double {
            val track = entry.first
            var value = entry.second
            value -= WaveDiversity.ARTIST_REPEAT_PENALTY * (artistCounts[artistKey(track)] ?: 0)
            val album = albumOf(track)
            if (album.isNotEmpty()) value -= WaveDiversity.ALBUM_REPEAT_PENALTY * (albumCounts[album] ?: 0)
            if (jitterScale > 0.0) {
                val jitter = (stableNoise("$seed:pos:$position:${track.uri}") % 1_000_000L).toDouble() / 1_000_000.0
                value += jitter * jitterScale
            }
            return value
        }

        fun fits(track: TrackEntity, enforceCaps: Boolean, enforceRuns: Boolean): Boolean {
            val artist = artistKey(track)
            val album = albumOf(track)
            if (enforceRuns) {
                if (runArtistLen >= WaveDiversity.MAX_CONSECUTIVE_ARTIST && artist == runArtist) return false
                if (album.isNotEmpty() && runAlbumLen >= 1 && album == runAlbum) return false
            }
            if (enforceCaps) {
                if ((artistCounts[artist] ?: 0) >= artistCap) return false
                if (album.isNotEmpty() && (albumCounts[album] ?: 0) >= albumCap) return false
            }
            return true
        }

        // Сначала — все ограничения; если так волну не заполнить, сохраняем
        // чередование и отпускаем доли, и только в крайнем случае — всё сразу.
        var pool = remaining.filter { fits(it.first, enforceCaps = true, enforceRuns = true) }
        if (pool.isEmpty()) pool = remaining.filter { fits(it.first, enforceCaps = false, enforceRuns = true) }
        if (pool.isEmpty()) pool = remaining.filter { fits(it.first, enforceCaps = true, enforceRuns = false) }
        if (pool.isEmpty()) pool = remaining
        val best = pool.maxWithOrNull(
            compareBy<Pair<TrackEntity, Double>> { effectiveScore(it) }
                .thenByDescending { it.first.title.lowercase() },
        ) ?: break

        val chosen = best.first
        result += chosen
        remaining.remove(best)
        val artist = artistKey(chosen)
        val album = albumOf(chosen)
        artistCounts[artist] = (artistCounts[artist] ?: 0) + 1
        if (album.isNotEmpty()) albumCounts[album] = (albumCounts[album] ?: 0) + 1
        if (artist == runArtist) {
            runArtistLen++
        } else {
            runArtist = artist
            runArtistLen = 1
        }
        if (album.isNotEmpty() && album == runAlbum) {
            runAlbumLen++
        } else {
            runAlbum = album
            runAlbumLen = if (album.isEmpty()) 0 else 1
        }
    }
    return result
}

/**
 * Следующая порция «Моей волны» для бесконечного воспроизведения.
 * 1) Сначала — треки, которые ещё не звучали в этой сессии, не проигрывались
 *    за последние сутки (по истории [history]), не звучали где-либо ещё за
 *    [WAVE_RECENT_PLAY_MS] и не были пропущены (по [signals]).
 * 2) Если свежие закончились — повторять можно, но только то, что звучало
 *    давнее всего (по объединённой истории), и никогда — текущий трек.
 * [sessionPlayed] — всё, что уже стоит в очереди этой волны (включая ещё не
 * прослушанное), чтобы продление не дублировало треки.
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
    signals: WaveSignals = WaveSignals(),
): List<TrackEntity> {
    if (tracks.isEmpty() || limit <= 0) return emptyList()
    val recent = waveCooldownSet(history, nowMs, cooldownMs)
    val heardRecently = signals.playedSince(nowMs)
    val skipped = signals.skippedTracks(nowMs)
    val fresh = tracks.filter {
        it.uri !in sessionPlayed && it.uri !in recent && it.uri !in heardRecently &&
            it.uri !in skipped && it.uri != nowPlayingUri
    }
    if (fresh.isNotEmpty()) {
        return myWave(
            tracks = fresh,
            seedArtist = seedArtist,
            seed = seed,
            limit = limit,
            analyses = analyses,
            seedTrackUri = nowPlayingUri,
            mood = mood,
            signals = signals,
            nowMs = nowMs,
        )
    }
    // Свежих не осталось: повторяем самые давние треки (по объединённой истории
    // волны и обычных прослушиваний), текущий трек не трогаем, пропущенные — в
    // последнюю очередь.
    val candidates = tracks.filter { it.uri != nowPlayingUri }
    if (candidates.isEmpty()) return emptyList()
    val notSkipped = candidates.filter { it.uri !in skipped }
    val pool0 = notSkipped.ifEmpty { candidates }
    val lastSeen: (TrackEntity) -> Long = { track ->
        maxOf(history[track.uri] ?: Long.MIN_VALUE, signals.recentPlays[track.uri] ?: Long.MIN_VALUE)
    }
    val oldestTime = pool0.minOf(lastSeen)
    val tier = pool0.filter { lastSeen(it) == oldestTime }
    val pool = tier.ifEmpty { pool0 }
    return myWave(
        tracks = pool,
        seedArtist = seedArtist,
        seed = seed,
        limit = minOf(limit, pool.size),
        analyses = analyses,
        seedTrackUri = nowPlayingUri,
        mood = mood,
        signals = signals,
        nowMs = nowMs,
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
