package com.arcioth.tntron.core

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale

/** Podcasts: finding them and reading their feeds. */
object Feeds {
    class Show(val feed: String, val title: String, val by: String, val art: String, val episodes: List<Item>)
    class Item(val id: String, val title: String, val url: String, val dateMs: Long, val durationMs: Long, val about: String)

    /** Apple's directory, which needs no account. */
    fun search(query: String): List<Show> = found(Net.text("https://itunes.apple.com/search?" + Net.query("media" to "podcast", "entity" to "podcast", "limit" to "25", "term" to query)))

    fun found(json: String): List<Show> {
        val a = JSONObject(json).optJSONArray("results") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("feedUrl").isNotEmpty() }.map {
            Show(it.getString("feedUrl"), it.optString("collectionName", it.optString("trackName")), it.optString("artistName"), it.optString("artworkUrl600", it.optString("artworkUrl100")), emptyList())
        }
    }

    fun load(url: String): Show = parse(url, String(Net.get(url, timeout = 20_000), Charsets.UTF_8))

    /** Reads what matters by hand: many feeds are not clean enough for a strict reader. */
    fun parse(url: String, xml: String): Show {
        val head = xml.substringBefore("<item")
        val items = ArrayList<Item>()
        var at = xml.indexOf("<item")
        while (at >= 0 && items.size < 300) {
            val next = xml.indexOf("<item", at + 5); val end = xml.indexOf("</item>", at).let { if (it < 0) xml.length else it }
            val e = xml.substring(at, if (next in 0 until end) next else end)
            val sound = attr(e, "enclosure", "url")
            if (sound.isNotEmpty() && !attr(e, "enclosure", "type").startsWith("video")) items.add(Item(
                tag(e, "guid").ifEmpty { sound }, tag(e, "title").ifEmpty { "Untitled episode" }, sound,
                date(tag(e, "pubDate")), duration(tag(e, "itunes:duration")),
                plain(listOf("itunes:summary", "description", "content:encoded").map { tag(e, it) }.firstOrNull { it.isNotEmpty() } ?: "")))
            at = next
        }
        return Show(url, tag(head, "title").ifEmpty { url }, tag(head, "itunes:author"), attr(head, "itunes:image", "href").ifEmpty { tag(tag(head, "image", raw = true), "url") }, items.sortedByDescending { it.dateMs })
    }

    private fun tag(s: String, name: String, raw: Boolean = false): String {
        val m = Regex("<$name(?:\\s[^>]*)?>").find(s) ?: return ""
        val end = s.indexOf("</$name>", m.range.last); if (end < 0) return ""
        val inner = s.substring(m.range.last + 1, end).trim()
        if (raw) return inner
        return if (inner.startsWith("<![CDATA[")) entities(inner.removePrefix("<![CDATA[").substringBeforeLast("]]>").trim()) else entities(inner)
    }

    private fun attr(s: String, name: String, key: String): String {
        val m = Regex("<$name\\s[^>]*>").find(s)?.value ?: return ""
        return entities(Regex("\\b$key\\s*=\\s*(\"([^\"]*)\"|'([^']*)')").find(m)?.let { it.groupValues[2] + it.groupValues[3] } ?: "").trim()
    }

    private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "ndash" to "–", "mdash" to "—", "hellip" to "…", "rsquo" to "’", "lsquo" to "‘", "rdquo" to "”", "ldquo" to "“")

    fun entities(s: String): String = if ('&' !in s) s else Regex("&(#x?[0-9a-fA-F]+|[a-z]+);").replace(s) { m ->
        val e = m.groupValues[1]
        (if (e.startsWith("#")) (if (e.startsWith("#x")) e.drop(2).toIntOrNull(16) else e.drop(1).toIntOrNull())?.takeIf { it in 9..0x10FFFF }?.let { String(Character.toChars(it)) } else NAMED[e]) ?: m.value
    }

    /** Show notes without their web code. */
    fun plain(s: String): String = entities(s.replace(Regex("(?i)<br\\s*/?>|</p>|</li>|</h\\d>"), "\n").replace(Regex("<[^>]+>"), "")).replace(Regex("[ \\t]+"), " ").replace(Regex("\\s*\\n\\s*"), "\n").trim()

    fun duration(s: String): Long = s.trim().split(':').map { it.trim().substringBefore('.').toLongOrNull() ?: return 0 }.fold(0L) { a, n -> a * 60 + n } * 1000

    private fun date(s: String): Long {
        val t = s.trim().replace(Regex("^[A-Za-z]+,\\s*"), "")
        for (f in listOf("d MMM yyyy HH:mm:ss Z", "d MMM yyyy HH:mm:ss z", "d MMM yyyy HH:mm Z", "yyyy-MM-dd'T'HH:mm:ssX")) try { return SimpleDateFormat(f, Locale.US).parse(t)?.time ?: 0 } catch (_: Exception) {}
        return 0
    }
}
