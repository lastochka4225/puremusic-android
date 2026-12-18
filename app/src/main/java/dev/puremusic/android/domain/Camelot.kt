package dev.puremusic.android.domain

import kotlin.math.abs
import kotlin.math.max

private val CAMELOT = Regex("""^(\d{1,2})([AB])$""")

fun parseCamelot(code: String?): Pair<Int, Char>? {
    val match = CAMELOT.matchEntire(code?.trim()?.uppercase() ?: return null) ?: return null
    val number = match.groupValues[1].toIntOrNull() ?: return null
    if (number !in 1..12) return null
    return number to match.groupValues[2][0]
}

/**
 * Camelot wheel compatibility: same key, adjacent number with the same letter
 * (with 12↔1 wrap), or relative major/minor (same number, opposite letter).
 */
fun camelotCompatible(a: String?, b: String?): Boolean {
    val first = parseCamelot(a) ?: return false
    val second = parseCamelot(b) ?: return false
    if (first == second) return true
    if (first.second != second.second) return first.first == second.first
    val diff = abs(first.first - second.first)
    return diff == 1 || diff == 11
}

/** True when tempos differ by no more than [tolerancePercent]. */
fun tempoCompatible(a: Int?, b: Int?, tolerancePercent: Double = 6.0): Boolean {
    if (a == null || b == null || a <= 0 || b <= 0) return false
    val difference = abs(a - b).toDouble() / max(a, b)
    return difference <= tolerancePercent / 100.0
}
