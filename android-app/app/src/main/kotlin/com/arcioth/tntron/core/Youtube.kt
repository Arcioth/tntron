package com.arcioth.tntron.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.OutputStream

/** Searches YouTube and finds the sound of a video, the way YouTube's own apps ask for it. */
object Youtube {
    class Stream(val url: String, val mime: String, val kbps: Int, val bytes: Long, val agent: String, val live: Boolean, val untilMs: Long)

    /** How much of a sound is fetched at a time. Asked for all of it at once, YouTube sends it at a crawl. */
    const val PART = 10L shl 20

    private const val API = "https://youtubei.googleapis.com/youtubei/v1/"
    private const val WEB = "Mozilla/5.0 (X11; Linux x86_64)"

    private class App(val name: String, val agent: String, vararg val about: Pair<String, Any>)

    /** YouTube treats its apps differently and changes its mind, so the next one is asked when one gives nothing. */
    private val APPS = listOf(
        // The one that needs no extra proof since the summer of 2026.
        App("VISIONOS", "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
            "clientVersion" to "1.02", "deviceMake" to "Apple", "deviceModel" to "RealityDevice17,1", "osName" to "visionOS", "osVersion" to "26.5.23O471"),
        App("ANDROID_VR", "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            "clientVersion" to "1.65.10", "deviceMake" to "Oculus", "deviceModel" to "Quest 3", "androidSdkVersion" to 32, "osName" to "Android", "osVersion" to "12L"),
        App("IOS", "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            "clientVersion" to "21.26.4", "deviceMake" to "Apple", "deviceModel" to "iPhone16,2", "osName" to "iPhone", "osVersion" to "18.3.2.22D82"),
        App("ANDROID", "com.google.android.youtube/21.26.364 (Linux; U; Android 14) gzip",
            "clientVersion" to "21.26.364", "androidSdkVersion" to 34, "osName" to "Android", "osVersion" to "14"),
        // Videos made for children are kept from most of the others.
        App("IOS_PRODUCER", "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            "clientVersion" to "0.147.945", "deviceMake" to "Apple", "deviceModel" to "iPhone16,2", "osName" to "iPhone", "osVersion" to "18.3.2.22D82"),
    )
    private val SITE = App("WEB", WEB, "clientVersion" to "2.20250925.01.00")

    @Volatile private var visitor = ""
    /** Hears which way did not work and why, for whoever has to find out what YouTube changed. */
    @Volatile var tell: (String) -> Unit = {}

    fun page(id: String) = "https://www.youtube.com/watch?v=$id"

    /** The video a web address points at. */
    fun id(s: String): String? = Regex("(?:youtu\\.be/|[?&]v=|/shorts/|/embed/|/live/|/v/)([A-Za-z0-9_-]{11})").find(s)?.groupValues?.get(1)
    fun playlist(s: String): String? = Regex("[?&]list=([A-Za-z0-9_-]{12,})").find(s)?.groupValues?.get(1)

    /** What was typed: words to look for, or the address of a video or a playlist. */
    fun search(query: String): List<Song> {
        val q = query.trim(); val link = q.startsWith("http://") || q.startsWith("https://")
        if (link) {
            val list = playlist(q)
            if (list != null) runCatching { songs(ask("browse", SITE, "browseId" to "VL$list")) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
            return listOf(video(id(q) ?: throw IOException("This address is not a YouTube video")))
        }
        // "EgIQAQ==" asks for videos only.
        return songs(ask("search", SITE, "query" to q, "params" to "EgIQAQ%3D%3D"))
    }

    fun songs(answer: JSONObject): List<Song> {
        val out = LinkedHashMap<String, Song>()
        fun words(o: JSONObject?): String = o?.str("simpleText")?.ifEmpty { null } ?: o?.optJSONArray("runs")?.let { a -> (0 until a.length()).joinToString("") { a.getJSONObject(it).str("text") } } ?: ""
        fun add(id: String, title: String, by: String, time: String) { if (id.length == 11 && title.isNotEmpty() && id !in out) out[id] = song(id, title, by, Feeds.duration(time)) }
        walk(answer) { key, o ->
            when (key) {
                "videoRenderer", "playlistVideoRenderer", "compactVideoRenderer" -> { add(o.str("videoId"), words(o.optJSONObject("title")), words(o.optJSONObject("ownerText") ?: o.optJSONObject("shortBylineText") ?: o.optJSONObject("longBylineText")), words(o.optJSONObject("lengthText"))); true }
                "lockupViewModel" -> {
                    val m = o.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel"); var time = ""
                    walk(o.optJSONObject("contentImage") ?: JSONObject()) { k, b -> if (k == "thumbnailBadgeViewModel" && Regex("[\\d:]+").matches(b.str("text"))) time = b.getString("text"); false }
                    val by = m?.optJSONObject("metadata")?.optJSONObject("contentMetadataViewModel")?.optJSONArray("metadataRows")?.optJSONObject(0)?.optJSONArray("metadataParts")?.optJSONObject(0)?.optJSONObject("text")?.str("content") ?: ""
                    if (o.str("contentType").endsWith("VIDEO")) add(o.str("contentId"), m?.optJSONObject("title")?.str("content") ?: "", by, time); true
                }
                else -> false
            }
        }
        return out.values.toList()
    }

    /** Visits every named object; [see] says true when there is no need to look inside. */
    private fun walk(o: Any?, see: (String, JSONObject) -> Boolean) {
        when (o) {
            is JSONObject -> for (k in o.keys()) { val v = o.opt(k); if (v !is JSONObject || !see(k, v)) walk(v, see) }
            is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i), see)
        }
    }

    fun art(id: String) = "https://i.ytimg.com/vi/$id/hqdefault.jpg"

    private fun song(id: String, title: String, channel: String, ms: Long): Song {
        val by = channel.removeSuffix(" - Topic")
        return Song(page(id), Names.alone(title, by), by, durationMs = ms, source = Source.YOUTUBE, art = art(id))
    }

    fun video(id: String): Song {
        var why = ""
        for (app in APPS) {
            val d = player(app, id); val v = d.optJSONObject("videoDetails")
            if (v == null) { why = reason(d); continue }
            return song(id, v.str("title"), v.str("author"), v.str("lengthSeconds").toLongOrNull()?.times(1000) ?: 0)
        }
        throw IOException(why)
    }

    /** The sound of a video: the best there is, or the best that is an .m4a to [keep]. */
    fun stream(id: String, keep: Boolean = false): Stream {
        var why = "YouTube has no sound for this video"
        for (app in APPS) try {
            val d = player(app, id); val s = pick(d, app.agent, keep)
            if (s == null) { val r = reason(d); if (r.isNotEmpty()) why = r; tell("${app.name}: ${r.ifEmpty { "no sound" }}"); continue }
            if (s.live || works(s)) return s
            why = "YouTube does not hand out this video right now"; tell("${app.name}: refused")
        } catch (e: Net.Failed) { why = "YouTube does not answer right now (${e.code})"; tell("${app.name}: ${e.code}") }
        throw IOException(why)
    }

    fun reason(d: JSONObject): String = d.optJSONObject("playabilityStatus")?.let { if (it.str("status") == "OK") "" else it.str("reason") }.orEmpty()
        .let { if ("not a bot" in it) "YouTube takes this connection for a robot. Try it later, or in another network" else it }

    fun pick(d: JSONObject, agent: String, keep: Boolean): Stream? {
        if (d.optJSONObject("playabilityStatus")?.str("status") != "OK") return null
        val s = d.optJSONObject("streamingData") ?: return null
        val until = System.currentTimeMillis() + (s.str("expiresInSeconds").toLongOrNull() ?: 3600) * 1000 - 600_000
        val hls = s.str("hlsManifestUrl")
        if (d.optJSONObject("videoDetails")?.optBoolean("isLive") == true && hls.isNotEmpty()) return if (keep) null else Stream(hls, "application/x-mpegURL", 128, 0, agent, true, until)
        val a = s.optJSONArray("adaptiveFormats") ?: return null
        val f = (0 until a.length()).map { a.getJSONObject(it) }.filter { it.str("mimeType").startsWith(if (keep) "audio/mp4" else "audio/") && it.str("url").isNotEmpty() }
            // The original voice before a dubbed one, untouched loudness before a levelled one.
            .maxWithOrNull(compareBy({ it.optJSONObject("audioTrack")?.optBoolean("audioIsDefault", true) ?: true }, { !it.optBoolean("isDrc") }, { it.optInt("bitrate") })) ?: return null
        return Stream(f.getString("url"), f.getString("mimeType"), f.optInt("bitrate") / 1000, f.str("contentLength").toLongOrNull() ?: 0, agent, false, until)
    }

    /** Some answers look fine and then refuse to play. A few bytes come even then, so this asks for as much as the player will. */
    private fun works(s: Stream): Boolean = try {
        val c = Net.open(s.url, mapOf("User-Agent" to s.agent, "Range" to "bytes=0-${PART - 1}"), 8000)
        try { c.responseCode in 200..299 } finally { c.disconnect() }
    } catch (e: IOException) { false }

    /** Writes the sound of a video as an .m4a that carries its title, artist and [cover]. */
    fun save(song: Song, cover: ByteArray?, out: OutputStream, progress: (Int) -> Unit) {
        val s = stream(id(song.id) ?: throw IOException("This is not a YouTube video"), keep = true)
        var at = 0L; var head: ByteArray? = ByteArray(0)
        while (s.bytes == 0L || at < s.bytes) {
            val part = Net.get(s.url, mapOf("User-Agent" to s.agent, "Range" to "bytes=$at-${at + PART - 1}"), 30_000)
            if (part.isEmpty()) break
            at += part.size
            if (head != null) { out.write(M4a.tag(part, song.title, song.artist, cover)); head = null } else out.write(part)
            progress(if (s.bytes > 0) (at * 100 / s.bytes).toInt() else 50)
            if (s.bytes == 0L) break
        }
    }

    private fun player(app: App, id: String): JSONObject = ask("player", app, "videoId" to id, "contentCheckOk" to true, "racyCheckOk" to true)

    private fun ask(what: String, app: App, vararg extra: Pair<String, Any>): JSONObject {
        if (visitor.isEmpty() && what == "player") visitor = runCatching { ask("visitor_id", SITE).getJSONObject("responseContext").getString("visitorData") }.getOrDefault("")
        val client = JSONObject().put("clientName", app.name).put("hl", "en").put("gl", "US")
        for ((k, v) in app.about) client.put(k, v)
        if (visitor.isNotEmpty()) client.put("visitorData", visitor)
        val body = JSONObject().put("context", JSONObject().put("client", client))
        for ((k, v) in extra) body.put(k, v)
        val head = mutableMapOf("User-Agent" to app.agent); if (visitor.isNotEmpty()) head["X-Goog-Visitor-Id"] = visitor
        val o = JSONObject(String(Net.post("$API$what?prettyPrint=false", body.toString().toByteArray(), "application/json", head), Charsets.UTF_8))
        if (what == "player" && reason(o).contains("bot", true)) visitor = ""
        return o
    }
}
