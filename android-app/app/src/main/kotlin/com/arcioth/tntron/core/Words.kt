package com.arcioth.tntron.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import kotlin.math.abs

/** Finds lyrics on the web, at the same places as the PC, and translates them. */
object Words {
    /**
     * Asks one place after the other until one has lyrics in time with the music. Plain text is only the
     * answer when nobody has more. [only] names one place to ask, with the name the PC has for it.
     */
    fun find(title: String, artist: String, lengthMs: Long, only: String = "auto"): Lyrics? {
        if (title.isBlank()) return null
        val who = if (artist == "Unknown Artist") "" else artist.trim(); val sec = lengthMs / 1000.0
        val (t, a) = clean(title, who)
        var plain: Lyrics? = null
        val all = listOf("lrclib" to { lrclib(title.trim(), who, sec) }, "lrclib_search" to { lrclibSearch(t, a, sec) }, "netease" to { netease(t, a, sec) }, "kugou" to { kugou(t, a, lengthMs) }, "lyrics_ovh" to { ovh(t, a) })
        for ((_, ask) in all.filter { it.first == only }.ifEmpty { all }) {
            val l = try { ask() } catch (e: InterruptedException) { throw e } catch (e: java.io.InterruptedIOException) { null } catch (e: Exception) { null } ?: continue
            if (l.synced) return l
            if (plain == null) plain = l
        }
        return plain
    }

    /** Plain words with the times the PC gives them: spread over the song. */
    fun timed(l: Lyrics, sec: Double): Lyrics {
        if (l.synced) return l
        val rows = l.lines.filter { it.text.isNotBlank() }; val step = if (sec > 8) (sec * .88 / rows.size.coerceAtLeast(1)).coerceIn(2.2, 6.0) else 3.0
        return Lyrics(rows.mapIndexed { i, x -> x.copy(ms = (i * step * 1000).toLong()) }, true, l.from)
    }

    private fun lrclib(title: String, artist: String, sec: Double): Lyrics? {
        val q = buildList { add("track_name" to title); if (artist.isNotEmpty()) add("artist_name" to artist); if (sec > 1) add("duration" to Math.round(sec).toString()) }
        return lrclibEntry(JSONObject(Net.text("https://lrclib.net/api/get?" + Net.query(*q.toTypedArray()))))
    }

    private fun lrclibEntry(o: JSONObject): Lyrics? {
        fun s(k: String) = o.str(k)
        return Lrc.parse(s("syncedLyrics"), "LRCLIB")?.takeIf { it.synced } ?: Lrc.parse(s("plainLyrics"), "LRCLIB")
    }

    private fun lrclibSearch(title: String, artist: String, sec: Double): Lyrics? = lrclibBest(Net.text("https://lrclib.net/api/search?" + Net.query("q" to "$artist $title".trim())), sec)

    /** Of all that match, the one whose length fits, timed ones first. */
    fun lrclibBest(json: String, sec: Double): Lyrics? {
        val all = JSONArray(json).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        return all.mapNotNull { o ->
            val l = lrclibEntry(o) ?: return@mapNotNull null
            val off = if (sec > 1 && !o.isNull("duration")) abs(o.getDouble("duration") - sec) else 15.0
            // Timed lyrics of another version of the song would run beside the music.
            if (l.synced && off > 20) null else Triple(l, if (l.synced) 0 else 1, off)
        }.minWithOrNull(compareBy({ it.second }, { it.third }))?.first
    }

    private val NETEASE = mapOf("Referer" to "https://music.163.com", "User-Agent" to "Mozilla/5.0 (X11; Linux x86_64)")

    private fun netease(title: String, artist: String, sec: Double): Lyrics? {
        val id = neteaseId(Net.text("https://music.163.com/api/search/get?" + Net.query("s" to "$title $artist".trim(), "type" to "1", "limit" to "5"), NETEASE), sec) ?: return null
        return neteaseLyrics(Net.text("https://music.163.com/api/song/lyric?id=$id&lv=1&tv=-1", NETEASE))
    }

    fun neteaseId(json: String, sec: Double): Long? {
        val songs = JSONObject(json).optJSONObject("result")?.optJSONArray("songs") ?: return null
        return (0 until songs.length()).map { songs.getJSONObject(it) }.minByOrNull { val d = it.optDouble("duration", 0.0); if (sec > 1 && d > 0) abs(d / 1000 - sec) else 10.0 }?.getLong("id")
    }

    fun neteaseLyrics(json: String): Lyrics? = Lrc.parse(JSONObject(json).optJSONObject("lrc")?.str("lyric") ?: "", "NetEase")

    private fun kugou(title: String, artist: String, ms: Long): Lyrics? {
        val (id, key) = kugouPick(Net.text("https://lyrics.kugou.com/search?" + Net.query("ver" to "1", "man" to "yes", "client" to "pc", "keyword" to if (artist.isEmpty()) title else "$artist - $title", "duration" to ms.toString()))) ?: return null
        return kugouLyrics(Net.text("https://lyrics.kugou.com/download?" + Net.query("ver" to "1", "client" to "pc", "fmt" to "lrc", "charset" to "utf8", "id" to id, "accesskey" to key)))
    }

    fun kugouPick(json: String): Pair<String, String>? {
        val c = JSONObject(json).optJSONArray("candidates")?.optJSONObject(0) ?: return null
        return c.opt("id").toString() to c.getString("accesskey")
    }

    fun kugouLyrics(json: String): Lyrics? = Lrc.parse(String(Base64.getMimeDecoder().decode(JSONObject(json).getString("content")), Charsets.UTF_8), "Kugou")

    private fun ovh(title: String, artist: String): Lyrics? = if (title.isEmpty() || artist.isEmpty()) null else ovhLyrics(Net.text("https://api.lyrics.ovh/v1/${Net.enc(artist)}/${Net.enc(title)}"))

    fun ovhLyrics(json: String): Lyrics? {
        val raw = JSONObject(json).str("lyrics")
        return Lrc.parse(if (raw.startsWith("Paroles de la chanson ")) raw.substringAfter('\n', "") else raw, "Lyrics.ovh")
    }

    /** Leaves out what stands in brackets, like (Official Video), and splits "Artist - Title". */
    fun clean(title: String, artist: String): Pair<String, String> {
        fun strip(s: String): String {
            val o = StringBuilder(); var round = 0; var square = 0
            for (c in s) when (c) { '(' -> round++; ')' -> if (round > 0) round--; '[' -> square++; ']' -> if (square > 0) square--; else -> if (round == 0 && square == 0) o.append(c) }
            return o.trim().split(Regex("\\s+")).joinToString(" ")
        }
        var t = strip(title).ifEmpty { title.trim() }; var a = strip(artist)
        val cut = Regex("\\s[-–—]\\s").find(t)
        if (cut != null) {
            val left = t.substring(0, cut.range.first).trim(); val right = t.substring(cut.range.last + 1).trim()
            // Uploads: the channel is not always the artist, the part before the dash is.
            if (left.isNotEmpty() && right.isNotEmpty() && (a.isEmpty() || left.equals(a, true) || a.endsWith("VEVO") || a.endsWith("- Topic"))) { a = left; t = right }
        }
        a = a.removeSuffix(" - Topic").removeSuffix("VEVO").trim()
        return t to a
    }

    /** Translates line by line: Google first, Lingva when Google does not answer. */
    fun translate(l: Lyrics, lang: String): Lyrics {
        val to = lang.trim().filter { it.isLetterOrDigit() || it == '-' }.take(10).ifEmpty { "en" }
        val out = Array(l.lines.size) { "" }
        val rows = l.lines.indices.filter { l.lines[it].text.isNotBlank() }
        for (part in rows.chunked(28)) {
            val text = part.joinToString("\n") { l.lines[it].text.trim() }
            val got = try { google(text, to) } catch (e: Exception) { lingva(text, to) }
            val lines = got.trimEnd('\n').split('\n')
            // Lines that got merged on the way are asked for one by one.
            if (lines.size == part.size) part.forEachIndexed { i, r -> out[r] = lines[i].trim() }
            else for (r in part) out[r] = google(l.lines[r].text.trim(), to).trim()
        }
        return l.copy(lines = l.lines.mapIndexed { i, x -> x.copy(translated = out[i].takeIf { !it.equals(x.text.trim(), true) } ?: "") })
    }

    /** Google turns away one kind of caller now and then ("at" is its phone app, "gtx" what the PC uses). */
    private fun google(text: String, to: String): String {
        var last: Exception? = null
        for (who in listOf("at", "gtx")) try {
            return googleText(String(Net.post("https://translate.googleapis.com/translate_a/single?client=$who&sl=auto&tl=$to&dt=t", ("q=" + Net.enc(text)).toByteArray(), "application/x-www-form-urlencoded"), Charsets.UTF_8))
        } catch (e: Exception) { last = e }
        throw last!!
    }

    fun googleText(json: String): String { val a = JSONArray(json).getJSONArray(0); return (0 until a.length()).joinToString("") { a.getJSONArray(it).let { s -> if (s.isNull(0)) "" else s.getString(0) } } }

    private fun lingva(text: String, to: String): String = JSONObject(Net.text("https://lingva.ml/api/v1/auto/$to/${Net.enc(text)}")).getString("translation")
}
