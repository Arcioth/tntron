package com.arcioth.tntron.core

/** Reads .lrc files and the lyrics that songs carry inside. */
object Lrc {
    private val STAMP = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val WORD = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")
    private val OFFSET = Regex("""(?i)\[offset:\s*([+-]?\d+)\s*]""")
    private val TAG = Regex("""^\[[A-Za-z#][^]]*]\s*$""")

    fun parse(text: String, from: String = ""): Lyrics? {
        val clean = text.removePrefix("\uFEFF")
        val offset = OFFSET.find(clean)?.groupValues?.get(1)?.toLongOrNull() ?: 0
        val timed = ArrayList<LyricLine>()
        val plain = ArrayList<String>()
        for (raw in clean.lineSequence()) {
            val line = raw.trim()
            val stamps = STAMP.findAll(line).toList()
            if (stamps.isEmpty()) {
                if (!TAG.matches(line)) plain.add(line)
                continue
            }
            val words = line.substring(stamps.last().range.last + 1).replace(WORD, "").replace(Regex(" {2,}"), " ").trim()
            for (m in stamps) {
                val (min, sec, frac) = m.destructured
                val ms = when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.toLong() }
                timed.add(LyricLine((min.toLong() * 60_000 + sec.toLong() * 1000 + ms - offset).coerceAtLeast(0), words))
            }
        }
        if (timed.isNotEmpty()) return Lyrics(timed.sortedBy { it.ms }, true, from)
        val lines = plain.dropWhile { it.isEmpty() }.dropLastWhile { it.isEmpty() }
        return if (lines.any { it.isNotEmpty() }) Lyrics(lines.map { LyricLine(0, it) }, false, from) else null
    }

    fun write(l: Lyrics): String = l.lines.joinToString("\n") {
        if (l.synced) "[%02d:%02d.%02d]%s".format(it.ms / 60_000, it.ms / 1000 % 60, it.ms / 10 % 100, it.text) else it.text
    }
}
