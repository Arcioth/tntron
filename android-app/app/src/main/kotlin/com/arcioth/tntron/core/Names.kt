package com.arcioth.tntron.core

object Names {
    /** 2 comes before 10. */
    val natural = Comparator<String> { a, b ->
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isDigit() && b[j].isDigit()) {
                var x = i; while (x < a.length && a[x].isDigit()) x++; var y = j; while (y < b.length && b[y].isDigit()) y++
                val m = a.substring(i, x).trimStart('0'); val n = b.substring(j, y).trimStart('0')
                val d = if (m.length != n.length) m.length - n.length else m.compareTo(n)
                if (d != 0) return@Comparator d
                i = x; j = y
            } else { val d = a[i].compareTo(b[j]); if (d != 0) return@Comparator d; i++; j++ }
        }
        (a.length - i) - (b.length - j)
    }
    /** The same song, whatever small things its title says in brackets. Used to find a song on the other device. */
    fun same(a: Song, b: Song): Boolean {
        if (a.durationMs > 0 && b.durationMs > 0 && kotlin.math.abs(a.durationMs - b.durationMs) > 4000) return false
        val x = Words.clean(a.title, a.artist); val y = Words.clean(b.title, b.artist)
        return plain(x.first) == plain(y.first) && (x.second.isEmpty() || y.second.isEmpty() || plain(x.second).let { p -> plain(y.second).let { q -> p == q || p in q || q in p } })
    }

    /** The title of a video without its artist in front, who has a place of their own. */
    fun alone(title: String, artist: String): String {
        if (artist.isBlank() || !title.startsWith(artist, ignoreCase = true)) return title
        val rest = title.drop(artist.length).trimStart()
        return if (rest.isNotEmpty() && rest[0] in "-\u2013\u2014:|") rest.drop(1).trim().ifEmpty { title } else title
    }

    private fun plain(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).filter { it.isLetterOrDigit() }
}
