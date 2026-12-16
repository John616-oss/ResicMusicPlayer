package com.resic.music

import com.resic.music.utils.LrcParser
import com.resic.music.utils.TimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicLogicTest {
    @Test
    fun formatMsFormatsMinutesAndHours() {
        assertEquals("0:00", TimeFormatter.formatMs(0L))
        assertEquals("3:34", TimeFormatter.formatMs(214_000L))
        assertEquals("1:01:01", TimeFormatter.formatMs(3_661_000L))
    }

    @Test
    fun lrcParserCleansYouTubeMetadataAndParsesSyncedLines() {
        val cleaned = LrcParser.cleanTrackMetadata(
            "Arthur Nery - TAKE ALL THE LOVE (Official Lyric Video)",
            "Arthur Nery - Topic"
        )
        assertEquals("Arthur Nery", cleaned.artist)
        assertEquals("TAKE ALL THE LOVE", cleaned.title)

        val lines = LrcParser.parse("[00:05.50]First line\n[00:12.25]Second line")
        assertEquals(2, lines.size)
        assertEquals(5500L, lines[0].timeMs)
        assertEquals("First line", lines[0].text)
        assertEquals(0, LrcParser.findActiveIndex(lines, 6000L))
        assertEquals(1, LrcParser.findActiveIndex(lines, 13000L))
    }
}
