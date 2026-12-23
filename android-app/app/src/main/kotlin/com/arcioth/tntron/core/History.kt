package com.arcioth.tntron.core

import org.json.JSONArray
import org.json.JSONObject

/** Remembers what was heard on this phone. It never leaves the phone. */
class History {
    private class Heard(var song: Song, var ms: Long, var plays: Int)
    private val songs = LinkedHashMap<String, Heard>()
    /** Milliseconds listened, by day number. */
    private val days = java.util.TreeMap<Long, Long>()

    /** [ms] more of [song] were heard; [counts] once per play, when enough of it was. */
    @Synchronized fun add(song: Song, ms: Long, day: Long, counts: Boolean) {
        val h = songs.getOrPut(key(song)) { Heard(song, 0, 0) }
        h.song = song; h.ms += ms; if (counts) h.plays++
        days[day] = (days[day] ?: 0) + ms
    }

    @Synchronized fun clear() { songs.clear(); days.clear() }

    /** The same song from the phone, the PC or YouTube counts as one. */
    private fun key(s: Song) = (s.artist + "\n" + s.title).lowercase()

    data class Sum(val totalMs: Long, val weekMs: Long, val plays: Int, val streak: Int, val days: List<Int>, val top: List<Pair<Song, Int>>, val artists: List<Pair<String, Long>>)

    @Synchronized fun sum(today: Long): Sum {
        val week = (6 downTo 0).map { days[today - it] ?: 0L }
        // Today still counts while it is empty: the streak only breaks once the day is over.
        var streak = 0; var d = if ((days[today] ?: 0) >= 60_000) today else today - 1
        while ((days[d] ?: 0) >= 60_000) { streak++; d-- }
        val artists = HashMap<String, Long>()
        for (h in songs.values) if (h.song.artist.isNotBlank() && h.song.source != Source.PODCAST) artists[h.song.artist] = (artists[h.song.artist] ?: 0) + h.ms
        return Sum(days.values.sum(), week.sum(), songs.values.sumOf { it.plays }, streak, week.map { ((it + 30_000) / 60_000).toInt() },
            songs.values.filter { it.plays > 0 && it.song.source != Source.PODCAST }.sortedWith(compareBy({ -it.plays }, { -it.ms })).take(10).map { it.song to it.plays },
            artists.entries.sortedByDescending { it.value }.take(10).map { it.key to it.value })
    }

    @Synchronized fun write(): String {
        val s = JSONArray(); for (h in songs.values) s.put(json(h.song).put("ms", h.ms).put("plays", h.plays))
        val d = JSONObject(); for ((k, v) in days) d.put(k.toString(), v)
        return JSONObject().put("songs", s).put("days", d).toString()
    }

    @Synchronized fun read(text: String) {
        clear(); val o = JSONObject(text)
        val s = o.getJSONArray("songs"); for (i in 0 until s.length()) { val x = s.getJSONObject(i); val song = song(x); songs[key(song)] = Heard(song, x.optLong("ms"), x.optInt("plays")) }
        val d = o.getJSONObject("days"); for (k in d.keys()) days[k.toLong()] = d.getLong(k)
    }

    companion object {
        fun json(s: Song): JSONObject = JSONObject().put("id", s.id).put("title", s.title).put("artist", s.artist).put("album", s.album).put("folder", s.folder).put("length", s.durationMs).put("source", s.source.name).put("art", s.art)
        fun song(o: JSONObject) = Song(o.getString("id"), o.optString("title"), o.optString("artist"), o.optString("album"), o.optString("folder"), o.optLong("length"), Source.entries.firstOrNull { it.name == o.optString("source") } ?: Source.PHONE, o.optString("art"))
    }
}
