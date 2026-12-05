package com.agani.syncup.music

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.MetadataRetriever
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit

/** One line of lyrics: when it starts (ms — timed lyrics only, else -1) and its words ("" = a gap in the singing). */
data class LyricLine(val timeMs: Long, val text: String)

/**
 * A song's lyrics, as the song file carries them (user, 5 Dec 2026: lyrics from inside the song file only — nothing
 * leaves the phone, no internet). **Timed** lyrics (LRC lines "[01:23.45] …", or an MP3's timed-lyrics frame) follow
 * the song: the line playing lights up. **Plain** lyrics are just the words, scrolled by hand.
 */
class Lyrics(val lines: List<LyricLine>, val timed: Boolean) {

    /** The line playing at [positionMs]: the last one that has started; -1 before the first (and for plain lyrics). */
    fun lineAt(positionMs: Long): Int {
        if (!timed || lines.isEmpty() || positionMs < lines[0].timeMs) return -1
        var lo = 0
        var hi = lines.lastIndex
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (lines[mid].timeMs <= positionMs) lo = mid else hi = mid - 1
        }
        return lo
    }

    /**
     * As text again — LRC for timed lyrics, the words for plain ones — at most [maxBytes] of UTF-8 (whole lines; a
     * Party sends it to its guests in one Nearby message, 32 KB at most). [parse] reads it back the same.
     */
    fun toText(maxBytes: Int = Int.MAX_VALUE): String {
        val out = StringBuilder()
        var bytes = 0
        for (l in lines) {
            val parts = if (timed) l.text.split('\n').map { "[${stamp(l.timeMs)}]$it" } else listOf(l.text)
            for (p in parts) {
                val n = p.toByteArray().size + 1
                if (bytes + n > maxBytes) return out.toString().trimEnd('\n')
                out.append(p).append('\n')
                bytes += n
            }
        }
        return out.toString().trimEnd('\n')
    }

    companion object {
        private const val MAX_LINES = 3_000
        private const val MAX_CHARS = 100_000
        private val STAMP = Regex("""^\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        private val TAG = Regex("""^\[([A-Za-z#]+):(.*)]$""")
        private val WORD_STAMP = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")
        private val LYRICS_KEYS = setOf("LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS", "SYNCEDLYRICS", "SYNCED LYRICS", "LYRIC")

        /**
         * Lyrics from text: LRC (two or more "[mm:ss.xx]" lines) is timed — "[offset:±ms]" moves it, several stamps on
         * one line repeat it, word stamps ("<00:12.30>") are dropped, lines with the same time show together. Anything
         * else is plain lyrics. Null when there are no words.
         */
        fun parse(raw: String?): Lyrics? {
            val text = raw?.take(MAX_CHARS)?.replace("\r\n", "\n")?.replace('\r', '\n') ?: return null
            if (text.isBlank()) return null
            var offset = 0L
            val stamped = ArrayList<LyricLine>()
            val plain = ArrayList<String>()
            for (rawLine in text.split('\n')) {
                val line = rawLine.trim().trimStart('﻿')
                var rest = line
                val times = ArrayList<Long>()
                while (true) {
                    val m = STAMP.find(rest) ?: break
                    val (mm, ss, frac) = m.destructured
                    val ms = when (frac.length) {
                        0 -> 0
                        1 -> frac.toInt() * 100
                        2 -> frac.toInt() * 10
                        else -> frac.toInt()
                    }
                    times += mm.toLong() * 60_000 + ss.toLong() * 1_000 + ms
                    rest = rest.substring(m.value.length)
                }
                if (times.isNotEmpty()) {
                    val words = rest.replace(WORD_STAMP, "").trim()
                    times.forEach { stamped += LyricLine(it, words) }
                    plain += words // read as plain lyrics if this turns out not to be LRC (one stamped line)
                    continue
                }
                val tag = TAG.matchEntire(line)
                if (tag != null) {
                    if (tag.groupValues[1].equals("offset", ignoreCase = true)) offset = tag.groupValues[2].trim().removePrefix("+").toLongOrNull() ?: 0L
                    continue // [ar:…], [ti:…], [length:…]: about the song, not its words
                }
                plain += rawLine.trimEnd()
            }
            if (stamped.size >= 2 && stamped.any { it.text.isNotEmpty() }) {
                // "[offset:+500]": the lyrics come half a second sooner.
                val sorted = stamped.map { it.copy(timeMs = (it.timeMs - offset).coerceAtLeast(0)) }.sortedBy { it.timeMs }
                val merged = ArrayList<LyricLine>()
                for (l in sorted) {
                    val last = merged.lastOrNull()
                    when {
                        // The same moment: one line (a song with its translation underneath).
                        last != null && last.timeMs == l.timeMs ->
                            merged[merged.lastIndex] = last.copy(text = listOf(last.text, l.text).filter { it.isNotEmpty() }.joinToString("\n"))
                        // Gaps one after another: one gap.
                        last != null && last.text.isEmpty() && l.text.isEmpty() -> Unit
                        else -> merged += l
                    }
                }
                // Before the first words there's nothing to show; a gap at the very start is dropped.
                while (merged.isNotEmpty() && merged[0].text.isEmpty()) merged.removeAt(0)
                return if (merged.isEmpty()) null else Lyrics(merged.take(MAX_LINES), timed = true)
            }
            return plainOf(plain)
        }

        /** Plain lines: one blank line between verses at most, none at the start or the end. */
        private fun plainOf(raw: List<String>): Lyrics? {
            val lines = ArrayList<LyricLine>()
            for (l in raw) {
                if (l.isBlank() && (lines.isEmpty() || lines.last().text.isEmpty())) continue
                lines += LyricLine(-1, if (l.isBlank()) "" else l)
            }
            while (lines.isNotEmpty() && lines.last().text.isEmpty()) lines.removeAt(lines.lastIndex)
            return if (lines.isEmpty()) null else Lyrics(lines.take(MAX_LINES), timed = false)
        }

        /**
         * The lyrics among a song's tags (a file can carry several): timed ones first, else the first plain ones.
         * MP3 (ID3): the lyrics frame (USLT — plain, or LRC text) and the timed-lyrics frame (SYLT), or a "LYRICS"
         * TXXX frame. FLAC / Ogg / Opus: the LYRICS / UNSYNCEDLYRICS / SYNCEDLYRICS comments. M4A: "©lyr".
         */
        fun fromMetadata(all: List<Metadata>): Lyrics? {
            val found = ArrayList<Lyrics>()
            for (md in all) {
                for (i in 0 until md.length()) {
                    val e = md.get(i)
                    val l = when {
                        e is BinaryFrame && (e.id == "USLT" || e.id == "ULT") -> parse(Id3Text.uslt(e.data))
                        e is BinaryFrame && (e.id == "SYLT" || e.id == "SLT") -> Id3Text.sylt(e.data)
                        // M4A's ©lyr arrives as a "USLT" text frame; a tagger's own "LYRICS" TXXX frame too.
                        e is TextInformationFrame && e.id == "USLT" -> parse(e.values.joinToString("\n"))
                        e is TextInformationFrame && e.id == "TXXX" && e.description.orEmpty().uppercase() in LYRICS_KEYS -> parse(e.values.joinToString("\n"))
                        // FLAC, Ogg Vorbis and Opus comments alike (Media3 1.4 makes them all this class).
                        e is VorbisComment -> if (e.key.uppercase() in LYRICS_KEYS) parse(e.value) else null
                        else -> null
                    }
                    if (l != null) found += l
                }
            }
            return found.firstOrNull { it.timed } ?: found.firstOrNull()
        }

        /** The lyrics in the tags of the songs the player has loaded ([Tracks] from ExoPlayer itself). */
        fun fromTracks(tracks: Tracks): Lyrics? =
            fromMetadata(tracks.groups.flatMap { g -> (0 until g.length).mapNotNull { g.getTrackFormat(it).metadata } })

        /**
         * Reads the lyrics in a song file's tags (Party: the phone with the file). Blocking — call it off the main
         * thread. Null when it has none, or can't be read.
         */
        @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
        fun read(context: Context, uri: Uri): Lyrics? = runCatching {
            val groups = MetadataRetriever.retrieveMetadata(context.applicationContext, MediaItem.fromUri(uri)).get(15, TimeUnit.SECONDS)
            val all = ArrayList<Metadata>()
            for (g in 0 until groups.length) {
                val group = groups.get(g)
                for (f in 0 until group.length) group.getFormat(f).metadata?.let { all += it }
            }
            fromMetadata(all)
        }.getOrNull()

        /** 83450 → "01:23.45" */
        private fun stamp(ms: Long): String = "%02d:%02d.%02d".format(ms / 60_000, ms / 1_000 % 60, ms / 10 % 100)
    }
}

/** ID3's lyrics frames, read from their bytes (Media3 hands them over undecoded). */
internal object Id3Text {
    /** USLT: encoding, language (3), description (ends with a null), then the words. */
    fun uslt(data: ByteArray): String? {
        if (data.size < 5) return null
        val enc = data[0].toInt()
        val descEnd = end(data, 4, enc)
        val start = descEnd + nullSize(enc)
        if (start > data.size) return null
        return decode(data, start, data.size, enc).trimEnd('\u0000')
    }

    /**
     * SYLT: encoding, language (3), time format (2 = milliseconds; 1 = MPEG frames, which needs the frame length —
     * not read), content type, description, then text + 4-byte time again and again.
     */
    fun sylt(data: ByteArray): Lyrics? {
        if (data.size < 7) return null
        val enc = data[0].toInt()
        if (data[4].toInt() != 2) return null
        var at = end(data, 6, enc) + nullSize(enc)
        val lines = ArrayList<LyricLine>()
        while (at < data.size) {
            val e = end(data, at, enc)
            val text = decode(data, at, e, enc)
            at = e + nullSize(enc)
            if (at + 4 > data.size) break
            val time = ((data[at].toLong() and 0xFF) shl 24) or ((data[at + 1].toLong() and 0xFF) shl 16) or
                ((data[at + 2].toLong() and 0xFF) shl 8) or (data[at + 3].toLong() and 0xFF)
            at += 4
            // Many taggers start each line's text with its line break.
            lines += LyricLine(time, text.trim('\n', '\r', ' ', '\u0000'))
        }
        if (lines.size < 2) return null
        return Lyrics.parse(lines.joinToString("\n") { "[%02d:%02d.%02d]%s".format(it.timeMs / 60_000, it.timeMs / 1_000 % 60, it.timeMs / 10 % 100, it.text.replace('\n', ' ')) })
    }

    private fun nullSize(enc: Int) = if (enc == 1 || enc == 2) 2 else 1

    /** Where the null ending a string from [from] is (or the end of the data). */
    private fun end(data: ByteArray, from: Int, enc: Int): Int {
        if (nullSize(enc) == 1) {
            for (i in from until data.size) if (data[i].toInt() == 0) return i
            return data.size
        }
        var i = from
        while (i + 1 < data.size) {
            if (data[i].toInt() == 0 && data[i + 1].toInt() == 0) return i
            i += 2
        }
        return data.size
    }

    private fun decode(data: ByteArray, from: Int, to: Int, enc: Int): String {
        if (to <= from) return ""
        val cs: Charset = when (enc) {
            1 -> Charsets.UTF_16 // with its byte-order mark
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        return String(data, from, to - from, cs)
    }
}

/**
 * The lyrics of what the Music player plays now — set by [MusicPlaybackService] as the player reads each song's
 * tags (same app process), read by Now playing and its Lyrics page.
 */
object NowLyrics {
    /** The song these are for (its media id). */
    var mediaId by mutableStateOf<String?>(null)
        private set
    var lyrics by mutableStateOf<Lyrics?>(null)
        private set
    /** The song's tags have been read ([lyrics] null then means it has none). */
    var known by mutableStateOf(false)
        private set

    internal fun set(id: String?, lyrics: Lyrics?, known: Boolean) {
        mediaId = id
        this.lyrics = lyrics
        this.known = known
    }

    /** The lyrics for [mediaId], or null (none, not read yet, or another song's). */
    fun of(mediaId: String?): Lyrics? = lyrics.takeIf { mediaId != null && mediaId == this.mediaId }

    fun knownFor(mediaId: String?): Boolean = known && mediaId != null && mediaId == this.mediaId
}
