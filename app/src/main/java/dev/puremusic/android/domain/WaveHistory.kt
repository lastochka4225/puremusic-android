package dev.puremusic.android.domain

import dev.puremusic.android.data.PlayEventEntity

/** Повторы в «Моей волне»: трек не повторяется сутки после проигрывания и хранится в истории неделю. */
const val WAVE_COOLDOWN_MS: Long = 24L * 60L * 60L * 1000L
const val WAVE_HISTORY_KEEP_MS: Long = 7L * 24L * 60L * 60L * 1000L

/** Трек, недавно звучавший где угодно в приложении, не попадает в «свежий» пул волны. */
const val WAVE_RECENT_PLAY_MS: Long = 12L * 60L * 60L * 1000L

/** Пропущенный в волне трек не возвращается неделю, его исполнитель — три дня. */
const val WAVE_SKIP_TRACK_MS: Long = 7L * 24L * 60L * 60L * 1000L
const val WAVE_SKIP_ARTIST_MS: Long = 3L * 24L * 60L * 60L * 1000L

/** Окно «вкуса»: сколько дней прослушиваний учитывать в предпочтениях исполнителей. */
const val WAVE_TASTE_WINDOW_MS: Long = 30L * 24L * 60L * 60L * 1000L

/** Пропуск: трек переключили, не дослушав 30 секунд и четверти длительности. */
const val WAVE_SKIP_MAX_MS: Long = 30_000L
const val WAVE_SKIP_MAX_FRACTION: Double = 0.25

const val WAVE_ARTIST_SKIP_PREFIX = "artist:"

/** Ключ исполнителя в карте пропусков: «artist:кино». */
fun artistSkipKey(artist: String): String = WAVE_ARTIST_SKIP_PREFIX + artist.trim().lowercase()

/** История проигрывания «Моей волны»: uri → время последнего проигрывания (epoch ms). */
fun encodeWaveHistory(history: Map<String, Long>): String =
    history.entries.joinToString("\n") { "${it.key}\t${it.value}" }

fun decodeWaveHistory(text: String?): Map<String, Long> {
    if (text.isNullOrBlank()) return emptyMap()
    val result = LinkedHashMap<String, Long>()
    for (line in text.split('\n')) {
        val tab = line.lastIndexOf('\t')
        if (tab <= 0 || tab >= line.lastIndex) continue
        val uri = line.substring(0, tab)
        val time = line.substring(tab + 1).toLongOrNull() ?: continue
        if (uri.isNotBlank() && time > 0L) {
            val previous = result[uri]
            if (previous == null || time > previous) result[uri] = time
        }
    }
    return result
}

fun pruneWaveHistory(
    history: Map<String, Long>,
    nowMs: Long,
    keepMs: Long = WAVE_HISTORY_KEEP_MS,
): Map<String, Long> =
    history.filterValues { time -> nowMs - time <= keepMs && time <= nowMs + 60_000L }

/** Треки, которые проигрывались в «Моей волне» меньше суток назад. */
fun waveCooldownSet(
    history: Map<String, Long>,
    nowMs: Long,
    cooldownMs: Long = WAVE_COOLDOWN_MS,
): Set<String> =
    keysWithin(history, nowMs, cooldownMs)

private fun keysWithin(map: Map<String, Long>, nowMs: Long, windowMs: Long): Set<String> =
    map.filterValues { time -> nowMs - time < windowMs && time <= nowMs + 60_000L }.keys

/** Признак пропуска в волне: трек переключили, не дослушав. */
fun isWaveSkip(positionMs: Long, durationMs: Long): Boolean {
    if (positionMs < 0L) return false
    val threshold = if (durationMs > 0L) {
        minOf(WAVE_SKIP_MAX_MS, (durationMs * WAVE_SKIP_MAX_FRACTION).toLong()).coerceAtLeast(1L)
    } else {
        WAVE_SKIP_MAX_MS
    }
    return positionMs < threshold
}

/**
 * Внешние сигналы для подбора волны: прослушивания в любом месте приложения,
 * вкус по исполнителям и пропуски в волне.
 */
data class WaveSignals(
    /** uri → время последнего прослушивания (не только в волне). */
    val recentPlays: Map<String, Long> = emptyMap(),
    /** исполнитель (lowercase) → число прослушиваний за окно вкуса. */
    val artistPlays: Map<String, Int> = emptyMap(),
    /** Пропуски: uri трека и «artist:<исполнитель>» → время пропуска. */
    val skipped: Map<String, Long> = emptyMap(),
) {
    /** Треки, звучавшие где угодно за последние [windowMs]. */
    fun playedSince(nowMs: Long, windowMs: Long = WAVE_RECENT_PLAY_MS): Set<String> =
        keysWithin(recentPlays, nowMs, windowMs)

    /** Треки, пропущенные в волне и ещё не вернувшиеся. */
    fun skippedTracks(nowMs: Long, windowMs: Long = WAVE_SKIP_TRACK_MS): Set<String> =
        keysWithin(skipped.filterKeys { !it.startsWith(WAVE_ARTIST_SKIP_PREFIX) }, nowMs, windowMs)

    /** Исполнители (lowercase), недавно пропущенные в волне. */
    fun skippedArtists(nowMs: Long, windowMs: Long = WAVE_SKIP_ARTIST_MS): Set<String> =
        keysWithin(skipped.filterKeys { it.startsWith(WAVE_ARTIST_SKIP_PREFIX) }, nowMs, windowMs)
            .mapTo(HashSet()) { it.removePrefix(WAVE_ARTIST_SKIP_PREFIX) }
}

/** Собирает сигналы волны из журнала прослушиваний и карты пропусков. */
fun buildWaveSignals(
    events: List<PlayEventEntity>,
    skipped: Map<String, Long>,
    nowMs: Long,
    tasteWindowMs: Long = WAVE_TASTE_WINDOW_MS,
): WaveSignals {
    val recent = LinkedHashMap<String, Long>()
    val artistPlays = HashMap<String, Int>()
    val cutoff = nowMs - tasteWindowMs
    for (event in events) {
        if (event.uri.isBlank()) continue
        val previous = recent[event.uri]
        if (previous == null || event.playedAt > previous) recent[event.uri] = event.playedAt
        if (event.playedAt in cutoff..(nowMs + 60_000L)) {
            val artist = event.artist.trim().lowercase()
            if (artist.isNotEmpty() && artist != "неизвестный исполнитель") {
                artistPlays[artist] = (artistPlays[artist] ?: 0) + 1
            }
        }
    }
    return WaveSignals(recentPlays = recent, artistPlays = artistPlays, skipped = skipped)
}
