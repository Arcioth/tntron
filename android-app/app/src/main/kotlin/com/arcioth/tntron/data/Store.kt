package com.arcioth.tntron.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.arcioth.tntron.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** What the app remembers between two starts. */
class Store(c: Context) {
    val prefs: SharedPreferences = c.getSharedPreferences("tntron", Context.MODE_PRIVATE)
    val dir: File = c.filesDir
    /** Keys and codes. This file is left out of backups. */
    val secrets: SharedPreferences = c.getSharedPreferences("secret", Context.MODE_PRIVATE)
    fun secret(k: String) = secrets.getString(k, "") ?: ""
    fun secret(k: String, v: String) = secrets.edit { putString(k, v) }

    fun s(k: String, d: String = "") = prefs.getString(k, d) ?: d
    fun b(k: String, d: Boolean) = prefs.getBoolean(k, d)
    fun set(k: String, v: String) = prefs.edit { putString(k, v) }
    fun set(k: String, v: Boolean) = prefs.edit { putBoolean(k, v) }
    fun all(k: String): Set<String> = prefs.getStringSet(k, null)?.toSet() ?: emptySet()
    fun set(k: String, v: Set<String>) = prefs.edit { putStringSet(k, v.toSet()) }

    /** A file that is either the old or the new one, never half of it. */
    fun write(name: String, text: String) { val t = File(dir, "$name.new"); try { t.writeText(text); t.renameTo(File(dir, name)) } catch (e: IOException) { t.delete() } }
    fun read(name: String): String? = File(dir, name).takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() }

    /** A list in the order it plays; a mixed one stays the way it was mixed. */
    class Queue(val songs: List<Song>, val at: Int, val ms: Long, val repeat: Repeat)

    fun queue(): Queue? = read("queue.json")?.let { t -> runCatching {
        val o = JSONObject(t); val a = o.getJSONArray("songs")
        Queue((0 until a.length()).map { History.song(a.getJSONObject(it)) }, o.getInt("at"), o.getLong("ms"), Repeat.entries.getOrElse(o.optInt("repeat")) { Repeat.OFF }).takeIf { it.songs.isNotEmpty() && it.at in it.songs.indices }
    }.getOrNull() }

    fun queue(q: Queue?) {
        if (q == null) { File(dir, "queue.json").delete(); return }
        // Long lists are kept around the song that plays.
        val from = (q.at - 200).coerceAtLeast(0); val part = q.songs.subList(from, (q.at + 800).coerceAtMost(q.songs.size))
        write("queue.json", JSONObject().put("songs", JSONArray().apply { part.forEach { put(History.json(it)) } }).put("at", q.at - from).put("ms", q.ms).put("repeat", q.repeat.ordinal).toString())
    }

    /** Where the song was, noted more often than the whole list. */
    fun place(id: String, ms: Long) = prefs.edit { putString("at_song", id); putString("at_ms", ms.toString()) }

    fun sound(): Sound = runCatching { val o = JSONObject(s("sound")); Sound(o.getString("preset"), o.getInt("bass"), o.getInt("mid"), o.getInt("treble"), o.getBoolean("spatial"), o.getDouble("hz").toFloat(), o.getDouble("speed").toFloat(), o.getDouble("pitch").toFloat(), o.getBoolean("link")) }.getOrDefault(Sound())
    fun sound(v: Sound) = set("sound", JSONObject().put("preset", v.preset).put("bass", v.bass).put("mid", v.mid).put("treble", v.treble).put("spatial", v.spatial).put("hz", v.spatialHz.toDouble()).put("speed", v.speed.toDouble()).put("pitch", v.pitch.toDouble()).put("link", v.linkPitch).toString())

    /** Lyrics that were found once are not asked for again. */
    fun words(s: Song): Lyrics? = read("words/" + name(s))?.let { Lrc.parse(it.substringAfter('\n'), it.substringBefore('\n')) }
    fun words(s: Song, l: Lyrics) { File(dir, "words").mkdirs(); write("words/" + name(s), l.from + "\n" + Lrc.write(l)) }
    fun forgetWords(s: Song) { File(dir, "words/" + name(s)).delete() }
    private fun name(s: Song) = java.security.MessageDigest.getInstance("SHA-256").digest((s.artist + "\n" + s.title + "\n" + s.durationMs / 5000).lowercase().toByteArray()).take(12).joinToString("") { "%02x".format(it) }
}
