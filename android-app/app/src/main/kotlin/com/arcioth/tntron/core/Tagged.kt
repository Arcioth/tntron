package com.arcioth.tntron.core

import java.nio.charset.Charset

/** Lyrics that a song file carries inside: ID3's USLT (text) and SYLT (text with times). */
object Tagged {
    fun words(id: String, data: ByteArray): Lyrics? = try { when (id) { "USLT", "ULT" -> plain(data); "SYLT", "SLT" -> timed(data); else -> null } } catch (e: IndexOutOfBoundsException) { null }

    private fun charset(b: Byte): Charset = when (b.toInt()) { 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; 3 -> Charsets.UTF_8; else -> Charsets.ISO_8859_1 }
    private fun wide(b: Byte) = b.toInt() == 1 || b.toInt() == 2

    /** Where the text that starts at [from] ends. */
    private fun end(d: ByteArray, from: Int, wide: Boolean): Int {
        var i = from
        if (!wide) { while (i < d.size && d[i] != 0.toByte()) i++; return i }
        while (i + 1 < d.size) { if (d[i] == 0.toByte() && d[i + 1] == 0.toByte()) return i; i += 2 }
        return d.size
    }

    private fun plain(d: ByteArray): Lyrics? {
        val w = wide(d[0]); val start = end(d, 4, w) + if (w) 2 else 1
        // Many programs put whole .lrc files in here, so times are looked for as well.
        return if (start >= d.size) null else Lrc.parse(String(d, start, d.size - start, charset(d[0])).trimEnd('\u0000'), "the file")
    }

    private fun timed(d: ByteArray): Lyrics? {
        val w = wide(d[0]); val step = if (w) 2 else 1
        if (d[4].toInt() != 2) return null   // only times in milliseconds
        var i = end(d, 6, w) + step
        val out = ArrayList<LyricLine>(); var order = Charsets.UTF_16LE
        while (i < d.size) {
            val e = end(d, i, w); if (e + step + 4 > d.size) break
            var from = i
            if (d[0].toInt() == 1 && e - i >= 2) { if (d[i] == 0xFE.toByte() && d[i + 1] == 0xFF.toByte()) { order = Charsets.UTF_16BE; from += 2 } else if (d[i] == 0xFF.toByte() && d[i + 1] == 0xFE.toByte()) { order = Charsets.UTF_16LE; from += 2 } }
            val text = String(d, from, e - from, if (d[0].toInt() == 1) order else charset(d[0]))
            val t = e + step; var ms = 0L; for (k in 0..3) ms = (ms shl 8) or (d[t + k].toLong() and 255)
            // Some files split a line into syllables; a new line starts with a line break.
            if (out.isNotEmpty() && !text.startsWith("\n") && !text.startsWith("\r") && SYLLABLES(d, w)) out[out.lastIndex] = out.last().let { it.copy(text = it.text + text) }
            else out.add(LyricLine(ms, text.trim('\n', '\r')))
            i = t + 4
        }
        return if (out.size < 2) null else Lyrics(out.map { it.copy(text = it.text.trim()) }, true, "the file")
    }

    /** True when the lines in [d] are marked by line breaks, so everything between two of them belongs together. */
    private fun SYLLABLES(d: ByteArray, wide: Boolean): Boolean { var n = 0; for (b in d) if (b == 10.toByte()) n++; return n > 2 }
}
