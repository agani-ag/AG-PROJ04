package com.agani.syncup.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading lyrics from a song's tags: LRC (timed), plain text, and ID3's lyrics frames. */
class LyricsTest {

    @Test fun lrc_isTimed_sorted_andTagsAreSkipped() {
        val l = Lyrics.parse(
            """
            [ar:Someone]
            [ti:A song]
            [00:12.50]Second line
            [00:05.00]First line
            [01:02.345]Third line
            """.trimIndent(),
        )!!
        assertTrue(l.timed)
        assertEquals(listOf(5_000L, 12_500L, 62_345L), l.lines.map { it.timeMs })
        assertEquals(listOf("First line", "Second line", "Third line"), l.lines.map { it.text })
    }

    @Test fun lrc_repeatedStamps_offset_wordStamps_andCrLf() {
        val l = Lyrics.parse("[offset:+500]\r\n[00:10.00][00:40.00]Chorus <00:10.20>goes <00:10.60>here\r\n[00:20.00]Verse")!!
        // +500: half a second sooner.
        assertEquals(listOf(9_500L, 19_500L, 39_500L), l.lines.map { it.timeMs })
        assertEquals(listOf("Chorus goes here", "Verse", "Chorus goes here"), l.lines.map { it.text })
    }

    @Test fun lrc_sameTimeLinesShowTogether_gapsCollapse_leadingGapDropped() {
        val l = Lyrics.parse("[00:01.00]\n[00:02.00]Hello\n[00:02.00]வணக்கம்\n[00:05.00]\n[00:06.00]\n[00:09.00]Bye")!!
        assertEquals(listOf("Hello\nவணக்கம்", "", "Bye"), l.lines.map { it.text })
        assertEquals(listOf(2_000L, 5_000L, 9_000L), l.lines.map { it.timeMs })
    }

    @Test fun lineAt_findsTheLastLineStarted() {
        val l = Lyrics.parse("[00:05.00]a\n[00:10.00]b\n[00:15.00]c")!!
        assertEquals(-1, l.lineAt(4_999))
        assertEquals(0, l.lineAt(5_000))
        assertEquals(0, l.lineAt(9_999))
        assertEquals(1, l.lineAt(10_000))
        assertEquals(2, l.lineAt(600_000))
    }

    @Test fun plain_keepsOneBlankBetweenVerses_andTrims() {
        val l = Lyrics.parse("\n\nLine one\nLine two\n\n\n\nLine three  \n\n")!!
        assertFalse(l.timed)
        assertEquals(listOf("Line one", "Line two", "", "Line three"), l.lines.map { it.text })
        assertEquals(-1, l.lineAt(10_000))
    }

    @Test fun oneStampedLineIsPlain_andKeepsItsWords() {
        val l = Lyrics.parse("Intro words\n[00:10.00]Only stamp")!!
        assertFalse(l.timed)
        assertEquals(listOf("Intro words", "Only stamp"), l.lines.map { it.text })
    }

    @Test fun blankText_isNoLyrics() {
        assertNull(Lyrics.parse(null))
        assertNull(Lyrics.parse("  \n \r\n"))
        assertNull(Lyrics.parse("[ar:Only tags]\n[ti:Nothing else]"))
    }

    @Test fun toText_readsBackTheSame_andStopsAtWholeLines() {
        val timed = Lyrics.parse("[00:01.00]Hello\n[00:01.00]Hi\n[00:03.25]World")!!
        val back = Lyrics.parse(timed.toText())!!
        assertTrue(back.timed)
        assertEquals(timed.lines, back.lines)

        val plain = Lyrics.parse("One\n\nTwo")!!
        assertEquals(plain.lines, Lyrics.parse(plain.toText())!!.lines)

        // Only whole lines fit: "[00:01.00]Hello" (15 bytes + newline) yes, the next one no.
        assertEquals("[00:01.00]Hello", timed.toText(maxBytes = 20))
    }

    @Test fun id3Uslt_latin1_utf8_andUtf16WithBom() {
        // encoding, "eng", description "d" + null, the words.
        val latin = byteArrayOf(0) + "eng".toByteArray() + "d".toByteArray() + byteArrayOf(0) + "Café line".toByteArray(Charsets.ISO_8859_1)
        assertEquals("Café line", Id3Text.uslt(latin))

        val utf8 = byteArrayOf(3) + "tam".toByteArray() + byteArrayOf(0) + "பாடல்\n[00:01.00]x".toByteArray()
        assertEquals("பாடல்\n[00:01.00]x", Id3Text.uslt(utf8))

        val utf16 = byteArrayOf(1) + "eng".toByteArray() + "d".toByteArray(Charsets.UTF_16) + byteArrayOf(0, 0) + "Words".toByteArray(Charsets.UTF_16)
        assertEquals("Words", Id3Text.uslt(utf16))
    }

    @Test fun fromMetadata_readsEveryKindOfTag_andPrefersTimed() {
        val plainUslt = androidx.media3.extractor.metadata.id3.BinaryFrame(
            "USLT", byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(0) + "Just words".toByteArray(),
        )
        // M4A's ©lyr (Media3 makes it a "USLT" text frame), Ogg / FLAC comments, a tagger's TXXX frame.
        val m4a = androidx.media3.extractor.metadata.id3.TextInformationFrame("USLT", null, com.google.common.collect.ImmutableList.of("M4A words"))
        val vorbis = androidx.media3.extractor.metadata.vorbis.VorbisComment("lyrics", "[00:01.00]Ogg one\n[00:02.00]Ogg two")
        val txxx = androidx.media3.extractor.metadata.id3.TextInformationFrame("TXXX", "LYRICS", com.google.common.collect.ImmutableList.of("TXXX words"))
        val other = androidx.media3.extractor.metadata.vorbis.VorbisComment("ARTIST", "[00:01.00]Not\n[00:02.00]Lyrics")

        assertEquals("Just words", Lyrics.fromMetadata(listOf(androidx.media3.common.Metadata(plainUslt)))!!.lines.single().text)
        assertEquals("M4A words", Lyrics.fromMetadata(listOf(androidx.media3.common.Metadata(m4a)))!!.lines.single().text)
        assertEquals("TXXX words", Lyrics.fromMetadata(listOf(androidx.media3.common.Metadata(txxx)))!!.lines.single().text)
        assertNull(Lyrics.fromMetadata(listOf(androidx.media3.common.Metadata(other))))
        // Timed lyrics win over plain ones, wherever they are.
        val both = Lyrics.fromMetadata(listOf(androidx.media3.common.Metadata(plainUslt), androidx.media3.common.Metadata(other, vorbis)))!!
        assertTrue(both.timed)
        assertEquals(listOf("Ogg one", "Ogg two"), both.lines.map { it.text })
    }

    @Test fun id3Sylt_inMilliseconds_isTimed() {
        fun ms(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
        // encoding 3 (UTF-8), "eng", time format 2 (ms), content type 1 (lyrics), empty description.
        val data = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(2, 1, 0) +
            "\nFirst".toByteArray() + byteArrayOf(0) + ms(1_500) +
            "\nSecond".toByteArray() + byteArrayOf(0) + ms(4_000)
        val l = Id3Text.sylt(data)
        assertNotNull(l)
        assertTrue(l!!.timed)
        assertEquals(listOf(1_500L, 4_000L), l.lines.map { it.timeMs })
        assertEquals(listOf("First", "Second"), l.lines.map { it.text })

        // Time in MPEG frames (format 1) isn't read.
        val frames = data.copyOf().also { it[4] = 1 }
        assertNull(Id3Text.sylt(frames))
    }
}
