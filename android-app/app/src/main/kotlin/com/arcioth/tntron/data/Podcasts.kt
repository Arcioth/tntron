package com.arcioth.tntron.data

import com.arcioth.tntron.core.str
import com.arcioth.tntron.Hub
import com.arcioth.tntron.core.Feeds
import com.arcioth.tntron.core.Net
import com.arcioth.tntron.core.Song
import com.arcioth.tntron.core.Source
import com.arcioth.tntron.ui.Episode
import com.arcioth.tntron.ui.Podcast
import com.arcioth.tntron.ui.PodcastSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Shows that are followed, how far each episode was heard, and the ones saved for later. */
class Podcasts(private val hub: Hub) {
    private class Place(var ms: Long, var done: Boolean)
    /** Everything known about a show, in the order of its feed. */
    private class Show(val feed: String, var title: String, var by: String, var art: String, var items: List<Feeds.Item>, var following: Boolean, var readAt: Long = 0)

    private val shows = LinkedHashMap<String, Show>()
    private val places = HashMap<String, Place>()
    private var searching: Job? = null
    private val dir get() = File(hub.store.dir, "podcasts")

    fun load() {
        runCatching {
            val o = JSONObject(hub.store.read("podcasts.json") ?: return)
            val a = o.getJSONArray("shows")
            for (i in 0 until a.length()) { val s = a.getJSONObject(i); val e = s.getJSONArray("items"); shows[s.getString("feed")] = Show(s.getString("feed"), s.getString("title"), s.str("by"), s.str("art"), (0 until e.length()).map { val x = e.getJSONObject(it); Feeds.Item(x.getString("id"), x.getString("title"), x.getString("url"), x.optLong("date"), x.optLong("length"), x.str("about")) }, true, s.optLong("read")) }
            val p = o.getJSONObject("places"); for (k in p.keys()) { val x = p.getJSONObject(k); places[k] = Place(x.optLong("ms"), x.optBoolean("done")) }
            val f = o.optJSONObject("files"); if (f != null) for (k in f.keys()) if (File(f.getString(k)).exists()) hub.places.saved[k] = f.getString(k)
        }
        show()
        // New episodes are looked for at most every two hours.
        for (s in shows.values.toList()) if (System.currentTimeMillis() - s.readAt > 7_200_000) read(s.feed)
    }

    fun save() {
        val o = JSONObject().put("shows", JSONArray().apply { for (s in shows.values) if (s.following) put(JSONObject().put("feed", s.feed).put("title", s.title).put("by", s.by).put("art", s.art).put("read", s.readAt).put("items", JSONArray().apply { for (e in s.items.take(60)) put(JSONObject().put("id", e.id).put("title", e.title).put("url", e.url).put("date", e.dateMs).put("length", e.durationMs).put("about", e.about.take(400))) })) })
            .put("places", JSONObject().apply { for ((k, v) in places) put(k, JSONObject().put("ms", v.ms).put("done", v.done)) }).put("files", JSONObject(hub.places.saved.toMap()))
        hub.later { hub.store.write("podcasts.json", o.toString()) }
    }

    private fun ui(s: Show) = Podcast(s.feed, s.title, s.by, s.art, s.items.map { e ->
        val p = places[e.url]; Episode(e.id, e.title, e.url, if (e.dateMs > 0) DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(e.dateMs)) else "", e.durationMs, e.about, p?.ms ?: 0, p?.done == true, hub.places.saved.containsKey(e.url), e.dateMs)
    }, s.following)

    private fun show() { hub.state.podcasts = shows.values.map(::ui) }

    fun search(q: String) {
        searching?.cancel()
        hub.state.podcastSearch = PodcastSearch(q, busy = true)
        searching = hub.scope.launch {
            hub.state.podcastSearch = try {
                val found = withContext(Dispatchers.IO) { if (q.startsWith("http://") || q.startsWith("https://")) listOf(Feeds.load(q)) else Feeds.search(q) }
                for (f in found) if (f.episodes.isNotEmpty()) shows.getOrPut(f.feed) { Show(f.feed, f.title, f.by, f.art, f.episodes, false, System.currentTimeMillis()) }
                show()
                PodcastSearch(q, found = found.map { Podcast(it.feed, it.title, it.by, it.art, following = shows[it.feed]?.following == true) }, error = if (found.isEmpty()) "Nothing found for \"$q\"." else "")
            } catch (e: java.io.IOException) { PodcastSearch(q, error = "No answer. Is the phone online?") } catch (e: org.json.JSONException) { PodcastSearch(q, error = "The directory sent something unreadable.") }
        }
    }

    fun open(feed: String) { if (shows[feed]?.let { System.currentTimeMillis() - it.readAt < 600_000 } != true) read(feed) }

    private fun read(feed: String) {
        hub.scope.launch {
            try {
                val f = withContext(Dispatchers.IO) { Feeds.load(feed) }
                val known = shows[feed]; val hit = hub.state.podcastSearch.found.firstOrNull { it.feed == feed }
                shows[feed] = Show(feed, f.title, f.by.ifEmpty { hit?.by ?: known?.by ?: "" }, hit?.art?.ifEmpty { null } ?: f.art.ifEmpty { known?.art ?: "" }, f.episodes, known?.following == true, System.currentTimeMillis())
                show(); if (known?.following == true) save()
            } catch (e: Exception) { if (shows[feed]?.items.isNullOrEmpty()) hub.toast("This show does not answer right now") }
        }
    }

    fun follow(p: Podcast, on: Boolean) {
        val s = shows.getOrPut(p.feed) { Show(p.feed, p.title, p.by, p.art, emptyList(), false) }; s.following = on
        show(); hub.state.podcastSearch = hub.state.podcastSearch.let { x -> x.copy(found = x.found.map { if (it.feed == p.feed) it.copy(following = on) else it }) }
        save(); if (s.items.isEmpty()) read(p.feed)
    }

    fun song(p: Podcast, e: Episode) = Song(e.url, e.title, p.title, "", "podcast:" + p.feed, e.durationMs, Source.PODCAST, p.art)

    /** The episode, then the ones that came out after it. */
    fun play(p: Podcast, e: Episode) {
        val i = p.episodes.indexOfFirst { it.url == e.url }
        val list = if (i < 0) listOf(e) else p.episodes.take(i + 1).reversed()
        hub.playHere(list.map { song(p, it) }, 0, false)
    }

    /** What is new and unheard, for the car. */
    fun fresh(): List<Song> = hub.state.podcasts.filter { it.following }.flatMap { p -> p.episodes.filter { !it.done }.take(5).map { it.at to song(p, it) } }.sortedByDescending { it.first }.map { it.second }.take(40)

    /** Where to go on in an episode, a few seconds before the point it was left at. */
    fun placeIn(url: String): Long = places[url]?.let { if (it.done) 0 else (it.ms - 3000).coerceAtLeast(0) } ?: 0

    private var lastSaved = 0L
    fun heard(url: String, ms: Long, length: Long) {
        val p = places.getOrPut(url) { Place(0, false) }
        p.ms = ms; p.done = length > 0 && ms > length - 45_000
        if (System.currentTimeMillis() - lastSaved > 15_000) { lastSaved = System.currentTimeMillis(); show(); save() }
    }

    fun keep(e: Episode) {
        val st = hub.state; if (st.downloads.containsKey(e.url)) return
        st.downloads = st.downloads + (e.url to 0)
        hub.scope.launch {
            try {
                val f = withContext(Dispatchers.IO) {
                    dir.mkdirs(); val f = File(dir, Integer.toHexString(e.url.hashCode()) + ".audio"); val t = File(dir, f.name + ".new")
                    var url = e.url; var c = Net.open(url, timeout = 30_000); var hops = 0
                    while (c.responseCode in 301..308 && hops++ < 6) { url = java.net.URL(java.net.URL(url), c.getHeaderField("Location") ?: break).toString(); c.disconnect(); c = Net.open(url, timeout = 30_000) }
                    if (c.responseCode !in 200..299) throw Net.Failed(c.responseCode, url)
                    val size = c.contentLengthLong; var at = 0L; var told = 0
                    c.inputStream.use { i -> t.outputStream().use { o -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); at += n; val p = if (size > 0) (at * 100 / size).toInt().coerceAtMost(99) else 50; if (p != told) { told = p; withContext(Dispatchers.Main) { st.downloads = st.downloads + (e.url to p) } } } } }
                    t.renameTo(f); f
                }
                hub.places.saved[e.url] = f.path; st.downloads = st.downloads + (e.url to 100); show(); save()
            } catch (x: java.io.IOException) { File(dir, Integer.toHexString(e.url.hashCode()) + ".audio.new").delete(); st.downloads = st.downloads - e.url; hub.toast("Could not save ${e.title}") }
        }
    }
}
