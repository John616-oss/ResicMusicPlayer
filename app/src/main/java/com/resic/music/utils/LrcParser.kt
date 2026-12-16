package com.resic.music.utils

import com.resic.music.domain.model.LyricLine

data class CleanedTrackQuery(
    val title: String,
    val artist: String,
    val fallbackQuery: String
)

object LrcParser {
    private val noisePatterns = listOf(
        Regex("""\((?:official\s*)?(?:music\s*)?(?:lyric\s*)?(?:audio|video|visualizer|mv|hd|4k|live|remix|version)\)""", RegexOption.IGNORE_CASE),
        Regex("""\[(?:official\s*)?(?:music\s*)?(?:lyric\s*)?(?:audio|video|visualizer|mv|hd|4k|live|remix|version)\]""", RegexOption.IGNORE_CASE),
        Regex("""\((?:lyrics?|audio\s*only|official)\)""", RegexOption.IGNORE_CASE),
        Regex("""\[(?:lyrics?|audio\s*only|official)\]""", RegexOption.IGNORE_CASE),
        Regex("""\s*[-–|]\s*(?:official\s*(?:music\s*)?(?:video|audio|lyric\s*video)|lyrics?)$""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:ft\.?|feat\.?|featuring)\s+[^()\[\]-]+""", RegexOption.IGNORE_CASE)
    )

    private val separatorRegex = Regex("""^(.+?)\s+[-–—]\s+(.+)$""")
    private val timestampRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]""")
    private val offsetRegex = Regex("""^\[offset:([+-]?\d+)\]$""", RegexOption.IGNORE_CASE)

    private fun stripNoise(value: String): String {
        var out = value
        for (pattern in noisePatterns) {
            out = pattern.replace(out, " ")
        }
        return out
            .replace(Regex("""\s{2,}"""), " ")
            .trim { it == '-' || it == '–' || it == '|' || it.isWhitespace() }
    }

    fun cleanTrackMetadata(rawTitle: String, rawArtist: String): CleanedTrackQuery {
        var artist = rawArtist
            .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*VEVO$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*Official$""", RegexOption.IGNORE_CASE), "")
            .trim()

        var title = stripNoise(rawTitle)

        val match = separatorRegex.find(title)
        if (match != null) {
            val left = match.groupValues[1].trim()
            val right = match.groupValues[2].trim()
            val artistLower = artist.lowercase()
            if (artist.isBlank() ||
                artistLower == "youtube music" ||
                artistLower == "unknown artist" ||
                left.lowercase().contains(artistLower) ||
                artistLower.contains(left.lowercase()) ||
                artistLower.contains("records") ||
                artistLower.contains("music")
            ) {
                artist = stripNoise(left).ifBlank { artist }
                title = stripNoise(right).ifBlank { title }
            }
        }

        artist = stripNoise(artist)
        if (title.isBlank()) title = rawTitle.trim()
        if (artist.equals("unknown artist", ignoreCase = true) || artist.equals("youtube music", ignoreCase = true)) {
            artist = ""
        }

        val fallbackQuery = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ").trim()
        return CleanedTrackQuery(title = title, artist = artist, fallbackQuery = fallbackQuery)
    }

    fun parse(rawLrc: String?): List<LyricLine> {
        if (rawLrc.isNullOrBlank()) return emptyList()

        var offsetMs = 0L
        val result = mutableListOf<LyricLine>()

        for (rawLine in rawLrc.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            val offsetMatch = offsetRegex.find(trimmed)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }

            val matches = timestampRegex.findAll(trimmed).toList()
            if (matches.isEmpty()) continue

            val text = timestampRegex.replace(trimmed, "").trim()
            if (text.isEmpty()) continue

            for (m in matches) {
                val mins = m.groupValues[1].toLongOrNull() ?: 0L
                val secs = m.groupValues[2].toLongOrNull() ?: 0L
                val fracRaw = m.groupValues.getOrElse(3) { "0" }.ifBlank { "0" }
                val millis = when (fracRaw.length) {
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                val timeMs = (mins * 60_000L + secs * 1000L + millis - offsetMs).coerceAtLeast(0L)
                result.add(LyricLine(timeMs = timeMs, text = text))
            }
        }

        return result.sortedBy { it.timeMs }
    }

    fun findActiveIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        val targetMs = (positionMs + 180L).coerceAtLeast(0L)

        var low = 0
        var high = lines.lastIndex
        var active = -1

        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= targetMs) {
                active = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return active
    }
}
