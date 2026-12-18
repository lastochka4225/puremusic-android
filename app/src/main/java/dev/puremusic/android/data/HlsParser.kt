package dev.puremusic.android.data

import java.net.URL

data class HlsVariant(val url: String, val bandwidth: Int)

data class HlsMediaPlaylist(
    val segments: List<String>,
    val initSegment: String?,
    val encrypted: Boolean,
)

data class HlsPlaylist(
    val isMaster: Boolean,
    val variants: List<HlsVariant>,
    val media: HlsMediaPlaylist?,
)

/** Minimal HLS (m3u8) parser: master variants, media segments, EXT-X-MAP and encryption flag. */
object HlsParser {
    private val BANDWIDTH = Regex("""BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE)
    private val URI_ATTR = Regex("""URI="([^"]+)"""")

    fun parse(text: String, baseUrl: String): HlsPlaylist {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val isMaster = lines.any { it.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) }
        if (isMaster) {
            val variants = ArrayList<HlsVariant>()
            var pendingBandwidth = 0
            for (line in lines) {
                if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                    pendingBandwidth = BANDWIDTH.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                } else if (!line.startsWith("#")) {
                    variants.add(HlsVariant(resolve(baseUrl, line), pendingBandwidth))
                    pendingBandwidth = 0
                }
            }
            return HlsPlaylist(true, variants.sortedByDescending { it.bandwidth }, null)
        }
        var initSegment: String? = null
        var encrypted = false
        val segments = ArrayList<String>()
        for (line in lines) {
            if (line.startsWith("#EXT-X-MAP", ignoreCase = true)) {
                initSegment = URI_ATTR.find(line)?.groupValues?.getOrNull(1)?.let { resolve(baseUrl, it) }
            } else if (line.startsWith("#EXT-X-KEY", ignoreCase = true)) {
                if (!line.contains("METHOD=NONE", ignoreCase = true)) encrypted = true
            } else if (!line.startsWith("#")) {
                segments.add(resolve(baseUrl, line))
            }
        }
        return HlsPlaylist(false, emptyList(), HlsMediaPlaylist(segments, initSegment, encrypted))
    }

    fun resolve(baseUrl: String, uri: String): String {
        val trimmed = uri.trim()
        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) return trimmed
        return URL(URL(baseUrl), trimmed).toString()
    }

    fun extensionFor(media: HlsMediaPlaylist): String {
        val takes = listOfNotNull(media.initSegment) + media.segments
        return when {
            takes.any { it.substringBefore('?').endsWith(".m4s", true) || it.substringBefore('?').endsWith(".mp4", true) } -> "m4a"
            takes.any { it.substringBefore('?').endsWith(".mp3", true) } -> "mp3"
            takes.any { it.substringBefore('?').endsWith(".aac", true) } -> "aac"
            else -> "ts"
        }
    }
}
