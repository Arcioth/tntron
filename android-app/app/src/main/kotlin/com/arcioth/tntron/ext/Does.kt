package com.arcioth.tntron.ext

import com.arcioth.tntron.core.str
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.arcioth.tntron.Hub
import com.arcioth.tntron.MainActivity
import com.arcioth.tntron.R
import com.arcioth.tntron.core.Feeds
import com.arcioth.tntron.core.LyricLine
import com.arcioth.tntron.core.Lyrics
import com.arcioth.tntron.core.Song
import com.arcioth.tntron.core.Source
import com.arcioth.tntron.core.Words
import com.arcioth.tntron.core.Youtube
import com.arcioth.tntron.core.clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import kotlin.math.pow
import kotlin.math.roundToInt

/** Does what extensions ask for, the way the PC does it. What only a PC has is left alone. */
internal class Does(private val hub: Hub, private val ext: Extensions) {
    private val player get() = hub.player
    private val now get() = hub.state.phone

    private var added: List<String> = emptyList()
    /** Songs that extensions put behind the current one and that have not played yet. */
    val queued: List<Song> get() = now.queue.drop(now.queueAt + 1).takeWhile { it.id in added }
    /** The folder an extension looked into last. */
    var opened: String? = null
        private set
    /** Folders that were made but have no song in them yet; Android only knows folders by their songs. */
    val empty: Set<String> get() = hub.store.all("new_folders")
    /** Names of what extensions found on the web, for when it is played. */
    private val found = HashMap<String, Song>()

    fun carryOut(c: JSONObject) {
        val from = c.str("ext")
        when (c.str("action")) {
            "set_audio_filter" -> ext.sound(from, c.str("filter").trim())
            "clear_audio_filter" -> ext.sound(from, "")
            "audio_set_preset" -> PRESETS[c.str("preset").lowercase()]?.let { hub.soundHere(now.sound.withPreset(it)) }
            "audio_set_spatial" -> hub.soundHere(now.sound.copy(spatial = c.optBoolean("enabled"), spatialHz = c.optDouble("orbit_hz", .08).toFloat().coerceIn(.05f, 1.5f)))
            "audio_set_pitch" -> {
                val p = c.optDouble("pitch_st", 0.0).toFloat().coerceIn(-12f, 12f); val link = if (c.isNull("link_pitch")) now.sound.linkPitch else c.optBoolean("link_pitch")
                hub.soundHere(now.sound.copy(pitch = p, linkPitch = link, speed = if (link) 2f.pow(p / 12).coerceIn(.25f, 3f) else now.sound.speed))
            }
            "set_speed" -> hub.soundHere(now.sound.copy(speed = c.optDouble("speed", 1.0).toFloat().coerceIn(.25f, 3f)))
            "set_volume" -> player.volume(c.optDouble("volume", 100.0).roundToInt().coerceIn(0, 100))
            "playback_set_mute" -> if (now.muted != c.optBoolean("muted")) player.mute()
            "playback_toggle" -> if (now.song != null) player.toggle()
            "playback_set_paused" -> if (now.song != null) { if (c.optBoolean("paused")) player.exo.pause() else player.resume() }
            "playback_next" -> player.next()
            "playback_prev" -> player.prev()
            "seek" -> player.seek((c.optDouble("seconds", 0.0) * 1000).toLong())
            "seek_relative" -> player.seek(now.position(hub.state.clock()) + (c.optDouble("delta", 0.0) * 1000).toLong())
            "playback_play_path" -> play(c.str("path"))
            "queue_add" -> song(c.str("path"))?.let(::queue)
            "queue_clear" -> { player.removeNext(queued.size); added = emptyList() }
            "themes_set_active" -> if (hub.state.themes.any { it.slug == c.str("slug") }) hub.colours("theme:" + c.str("slug"))
            "library_rescan" -> hub.scan()
            "library_open_folder" -> folder(c.str("path"))?.let { opened = it.id; hub.state.go("folder:" + it.id) }
            "library_play_folder" -> folder(c.str("path"))?.let { f -> opened = f.id; val mix = c.optBoolean("shuffle"); if (f.songs.isNotEmpty()) hub.playHere(f.songs, if (mix) f.songs.indices.random() else 0, mix) }
            "fs_create_folder" -> create(c.str("name"))
            "fs_delete_folder" -> { leaves = null; folder(c.str("path")).let { f -> if (f != null) hub.delete(f.songs) else hub.store.set("new_folders", empty - c.str("path")) } }
            "fs_delete_track" -> song(c.str("path"))?.let { leaves = it.folder; hub.delete(listOf(it)) }
            "fs_copy_track_to_folder" -> song(c.str("track_path"))?.let { copy(it, c.str("folder_path")) }
            "extensions_set_all" -> ext.all(c.optBoolean("enabled"), from)
            "notify_desktop" -> notify(from, c.str("summary"), c.str("body"))
            "toast" -> hub.toast(c.str("message"))
            "ui_open_sidebar" -> hub.state.extTabs.firstOrNull { it.ext == from && it.id == c.str("tab_id") }?.let { hub.state.go("ext:${it.ext}/${it.id}") }
            "ui_copy_clipboard" -> hub.app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("tntron", c.str("text")))
            "ui_request_clipboard_paste" -> hub.app.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(hub.app)?.let { ext.action(from, "clipboard_pasted", it.toString()) }
            "lyrics_load" -> words(from, c)
            "lyrics_translate" -> translate(from, c)
            "net_fetch_rss" -> feed(from, c.str("url"))
            "net_yt_search" -> search(from, c.str("query"))
            "net_yt_play" -> {
                val id = Youtube.id(c.str("url"))
                val s = if (id == null) null else found[Youtube.page(id)] ?: Song(Youtube.page(id), if (c.isNull("title")) "YouTube" else c.str("title"), source = Source.YOUTUBE, art = Youtube.art(id))
                if (s != null) hub.playHere(listOf(s), 0, false)
                ext.answer(from, "ytPlaying", if (s != null) JSONObject().put("ok", true).put("title", s.title) else JSONObject().put("ok", false).put("error", "This is not a YouTube video"))
            }
            "net_yt_download" -> {
                val id = Youtube.id(c.str("url"))
                if (id == null) ext.answer(from, "ytDownloaded", JSONObject().put("ok", false).put("error", "This is not a YouTube video"))
                else hub.videos.save(found[Youtube.page(id)] ?: Song(Youtube.page(id), "YouTube", source = Source.YOUTUBE, art = Youtube.art(id))) { e ->
                    ext.answer(from, "ytDownloaded", if (e == null) JSONObject().put("ok", true).put("message", "Saved in Music/tntron") else JSONObject().put("ok", false).put("error", e))
                }
            }
        }
    }

    // ------------------------------------------------------------ songs

    private fun web(path: String) = path.startsWith("http://") || path.startsWith("https://")

    /** A song by its path or web address. */
    private fun song(path: String): Song? = when {
        path.isEmpty() -> null
        web(path) -> found[path] ?: Youtube.id(path)?.let { Song(Youtube.page(it), "YouTube", source = Source.YOUTUBE, art = Youtube.art(it)) }
            ?: Song(path, path.substringBefore('?').trimEnd('/').substringAfterLast('/').ifEmpty { "Stream" }, "From the web", source = Source.PODCAST)
        else -> hub.songAt(path)
    }

    private fun folder(path: String) = hub.state.folders.firstOrNull { it.id == path && it.id != Hub.LIKED }

    /** A song that is in the list already is only jumped to; any other one brings its folder along. */
    private fun play(path: String) {
        val s = song(path) ?: return hub.toast("This song is not on the phone any more")
        val at = now.queue.indexOfFirst { it.id == s.id }
        if (at >= 0) { player.playAt(at); return }
        val all = folder(s.folder)?.songs?.takeIf { l -> l.any { it.id == s.id } } ?: listOf(s)
        hub.playHere(all, all.indexOfFirst { it.id == s.id }, now.shuffle && all.size > 1)
    }

    /** Behind the current song and behind what was put there before. */
    private fun queue(s: Song) {
        hub.guest(s)
        if (now.queue.isEmpty()) { player.playNext(s); return }
        player.playAfter(now.queueAt + queued.size, s); added = added + s.id
    }

    /** A queued song that is playing now has had its turn. */
    fun turn(s: Song?) { if (s != null) added = added - s.id }

    private fun create(name: String) {
        val clean = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "").trim().trim('.').take(80); if (clean.isEmpty()) return
        val path = hub.library.home + "/" + clean
        if (folder(path) != null) { hub.toast("There is a folder called $clean already"); return }
        hub.store.set("new_folders", empty + path); hub.toast("$clean joins your folders once there is a song in it")
    }

    /** The folder of a song that is about to be deleted. */
    private var leaves: String? = null

    /** A playlist is still one after its last song has left it. */
    fun deleted(gone: Set<String>) {
        val dir = leaves ?: return; leaves = null
        if (folder(dir)?.songs?.all { it.id in gone } == true) hub.store.set("new_folders", empty + dir)
    }

    private fun copy(s: Song, dir: String) {
        if (s.source != Source.PHONE) { hub.toast("Only songs that are on this phone can be copied"); return }
        hub.scope.launch {
            try {
                runInterruptible(Dispatchers.IO) { hub.library.copy(s, hub.pathOf(s) ?: throw java.io.IOException("The song is not there any more"), dir) }
                hub.store.set("new_folders", empty - dir); hub.toast("${s.title} is in ${dir.substringAfterLast('/')} now"); hub.scan()
            } catch (e: java.io.IOException) { hub.toast(e.message ?: "The song could not be copied") }
        }
    }

    // ------------------------------------------------------------ messages

    /** On the screen while tntron is open, as a message of the phone while it is not. */
    private fun notify(from: String, title: String, text: String) {
        if (hub.visible) { hub.toast(listOf(title, text).filter { it.isNotBlank() }.joinToString(": ")); return }
        val m = hub.app.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel(CHANNEL, "Extensions", NotificationManager.IMPORTANCE_LOW))
        if (Build.VERSION.SDK_INT >= 33 && !m.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(hub.app, 0, Intent(hub.app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        m.notify(from, 40, NotificationCompat.Builder(hub.app, CHANNEL).setSmallIcon(R.drawable.ic_mark).setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build())
    }

    // ------------------------------------------------------------ the web

    private fun words(from: String, c: JSONObject) {
        val path = c.str("path"); val who = if (c.isNull("provider")) "auto" else c.str("provider").lowercase().ifEmpty { "auto" }; val sec = c.optDouble("duration_sec", 0.0)
        val here = now.song?.takeIf { ext.nameOf(it) == path }?.let { now.lyrics }
        hub.scope.launch {
            val l = runInterruptible(Dispatchers.IO) {
                (if (who == "auto" || who == "local") hub.library.words(path, hub.store.all("trees")) else null) ?: here?.takeIf { who == "auto" }
                    ?: if (who == "local") null else Words.find(c.str("title"), c.str("artist"), (sec * 1000).toLong(), who)
            }
            val o = JSONObject().put("path", path).put("source", l?.from ?: "None").put("lines", JSONArray().apply { l?.let { for (x in Words.timed(it, sec).lines) put(JSONObject().put("time_sec", x.ms / 1000.0).put("text", x.text)) } })
            if (l == null) o.put("error", if (who == "local") "There is no .lrc file next to this song" else "No words found for this song")
            ext.answer(from, "lyricsLoaded", o)
        }
    }

    private fun translate(from: String, c: JSONObject) {
        val a = c.optJSONArray("lines") ?: JSONArray(); val to = c.str("target_lang"); val lines = (0 until a.length()).map { LyricLine(0, a.str(it)) }
        hub.scope.launch {
            val o = JSONObject().put("path", c.str("path")).put("target_lang", to)
            try {
                val t = runInterruptible(Dispatchers.IO) { Words.translate(Lyrics(lines, false), to) }
                o.put("detected_lang", "auto").put("provider", "Google Translate").put("translations", JSONArray(t.lines.map { it.translated.ifEmpty { it.text } }))
            } catch (e: Exception) { o.put("translations", JSONArray()).put("error", "The words could not be translated right now") }
            ext.answer(from, "lyricsTranslated", o)
        }
    }

    private fun feed(from: String, url: String) = hub.scope.launch {
        val o = try {
            val f = runInterruptible(Dispatchers.IO) { Feeds.load(url) }
            for (e in f.episodes) found[e.url] = Song(e.url, e.title, f.title, durationMs = e.durationMs, source = Source.PODCAST, art = f.art)
            JSONObject().put("ok", true).put("url", url).put("title", f.title).put("episodes", JSONArray().apply { for (e in f.episodes) put(JSONObject().put("title", e.title).put("audio_url", e.url).put("duration", if (e.durationMs > 0) clock(e.durationMs) else "").put("published", if (e.dateMs > 0) DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(e.dateMs)) else "")) })
        } catch (e: Exception) { JSONObject().put("ok", false).put("url", url).put("error", "This feed does not answer right now") }
        ext.answer(from, "rssFetched", o)
    }

    private fun search(from: String, query: String) = hub.scope.launch {
        val o = try {
            val l = runInterruptible(Dispatchers.IO) { Youtube.search(query) }
            for (s in l) found[s.id] = s
            JSONObject().put("ok", true).put("query", query).put("results", JSONArray().apply { for (s in l) put(JSONObject().put("id", Youtube.id(s.id) ?: "").put("title", s.title).put("channel", s.artist).put("duration", if (s.durationMs > 0) clock(s.durationMs) else "live").put("url", s.id)) })
        } catch (e: Exception) { JSONObject().put("ok", false).put("query", query).put("error", "YouTube does not answer right now") }
        ext.answer(from, "ytSearch", o)
    }

    private companion object {
        const val CHANNEL = "extensions"
        val PRESETS = mapOf("flat" to "Flat", "bass" to "Bass Boost", "bassboost" to "Bass Boost", "bass_boost" to "Bass Boost", "bass boost" to "Bass Boost", "vocal" to "Vocal", "warm" to "Warm", "rock" to "Rock", "8d" to "8D Spatial", "spatial" to "8D Spatial", "spatial8d" to "8D Spatial", "8d spatial" to "8D Spatial")
    }
}
