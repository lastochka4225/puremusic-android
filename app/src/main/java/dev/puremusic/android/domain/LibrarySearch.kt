package dev.puremusic.android.domain

import dev.puremusic.android.data.AnalysisEntity
import dev.puremusic.android.data.TrackEntity
import kotlin.math.max
import kotlin.math.min

enum class TrackSort(val label: String) {
    RECENT("Новые"),
    TITLE("Название"),
    ARTIST("Исполнитель"),
    DURATION("Длительность"),
    TEMPO("Темп"),
}

private val CYRILLIC_TO_LATIN = mapOf(
    'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "e",
    'ж' to "zh", 'з' to "z", 'и' to "i", 'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m",
    'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u",
    'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "shch",
    'ъ' to "", 'ы' to "y", 'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya",
)
private const val LATIN_KEYS = "qwertyuiop[]asdfghjkl;'zxcvbnm,."
private const val CYRILLIC_KEYS = "йцукенгшщзхъфывапролджэячсмитьбю"

fun normalizeText(value: String): String =
    value.lowercase().replace('ё', 'е').replace(Regex("[^a-zа-я0-9]+"), " ").trim()

fun transliterateRu(value: String): String = buildString(value.length) {
    value.lowercase().forEach { ch -> append(CYRILLIC_TO_LATIN[ch] ?: ch) }
}

/** Converts Latin keystrokes typed with the Russian keyboard layout selected. */
fun switchKeyboardLayout(value: String): String = buildString(value.length) {
    value.lowercase().forEach { ch ->
        val index = LATIN_KEYS.indexOf(ch)
        append(if (index >= 0) CYRILLIC_KEYS[index] else ch)
    }
}

fun damerauLevenshtein(a: String, b: String): Int {
    if (a == b) return 0
    if (a.isEmpty()) return b.length
    if (b.isEmpty()) return a.length
    val d = Array(a.length + 1) { IntArray(b.length + 1) }
    for (i in 0..a.length) d[i][0] = i
    for (j in 0..b.length) d[0][j] = j
    for (i in 1..a.length) {
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = min(
                min(d[i - 1][j] + 1, d[i][j - 1] + 1),
                d[i - 1][j - 1] + cost,
            )
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                d[i][j] = min(d[i][j], d[i - 2][j - 2] + 1)
            }
        }
    }
    return d[a.length][b.length]
}

private fun tokenSimilarity(query: String, candidate: String): Double {
    if (candidate.contains(query)) return 1.0
    val distance = damerauLevenshtein(query, candidate)
    val denominator = max(query.length, candidate.length)
    val similarity = 1.0 - distance.toDouble() / denominator
    return if (similarity >= 0.65) similarity else 0.0
}

private fun scoreVariant(queryTokens: List<String>, candidate: String): Double {
    val candidateTokens = normalizeText(candidate).split(' ').filter { it.isNotEmpty() }
    if (candidateTokens.isEmpty()) return 0.0
    var total = 0.0
    for (queryToken in queryTokens) {
        val best = candidateTokens.maxOfOrNull { tokenSimilarity(queryToken, it) } ?: 0.0
        if (best <= 0.0) return 0.0
        total += best
    }
    return total / queryTokens.size
}

/** Fuzzy relevance score: direct, RU->EN transliteration and layout switch variants. */
fun matchScore(query: String, candidate: String): Double {
    val normalized = normalizeText(query)
    if (normalized.isEmpty()) return 1.0
    val queryTokens = normalized.split(' ')
    val variants = linkedSetOf(
        normalizeText(candidate),
        normalizeText(transliterateRu(candidate)),
        normalizeText(switchKeyboardLayout(candidate)),
    )
    return variants.maxOfOrNull { scoreVariant(queryTokens, it) } ?: 0.0
}

fun searchTracks(tracks: List<TrackEntity>, query: String): List<TrackEntity> {
    if (query.isBlank()) return tracks
    val normalizedQuery = normalizeText(query)
    val variants = linkedSetOf(
        normalizedQuery,
        normalizeText(transliterateRu(query)),
        normalizeText(switchKeyboardLayout(query)),
    )
    return tracks.mapNotNull { track ->
        val haystack = "${track.title} ${track.artist} ${track.album}"
        val score = variants.maxOfOrNull { variant -> matchScore(variant, haystack) } ?: 0.0
        if (score > 0.0) track to score else null
    }.sortedWith(compareByDescending<Pair<TrackEntity, Double>> { it.second }.thenBy { it.first.title.lowercase() })
        .map { it.first }
}

fun sortTracks(
    tracks: List<TrackEntity>,
    sort: TrackSort,
    analyses: Map<String, AnalysisEntity> = emptyMap(),
): List<TrackEntity> = when (sort) {
    TrackSort.RECENT -> tracks.sortedByDescending { it.addedAt }
    TrackSort.TITLE -> tracks.sortedBy { it.title.lowercase() }
    TrackSort.ARTIST -> tracks.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
    TrackSort.DURATION -> tracks.sortedByDescending { it.durationMs }
    TrackSort.TEMPO -> tracks.sortedWith(
        compareByDescending<TrackEntity> { analyses[it.uri]?.bpm ?: -1 }
            .thenBy { it.title.lowercase() },
    )
}

fun filterPlaylistTracks(tracks: List<TrackEntity>, uris: List<String>): List<TrackEntity> {
    val byUri = tracks.associateBy { it.uri }
    return uris.mapNotNull { byUri[it] }
}
