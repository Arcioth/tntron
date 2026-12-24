package com.arcioth.tntron.ext

import com.arcioth.tntron.core.str
import android.util.Log
import com.arcioth.tntron.Hub
import com.arcioth.tntron.core.Design
import com.arcioth.tntron.core.Repeat
import com.arcioth.tntron.core.Song
import com.arcioth.tntron.core.Source
import com.arcioth.tntron.core.Theme
import com.arcioth.tntron.core.Tnt
import com.arcioth.tntron.ui.ExtScreen
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.roundToLong

/**
 * The Lua extensions: designs, themes and everything else that people can add. The engine runs them on a thread of
 * its own; what they show and ask for is taken care of here. They see and control the phone's own player.
 */
class Extensions(private val hub: Hub) {
    private val line = Executors.newSingleThreadExecutor { r -> Thread(r, "tntron-lua").apply { isDaemon = true } }.asCoroutineDispatcher()
    /** Only touched on [line]. */
    private var engine = 0L
    private val does = Does(hub, this)
    private var builtin: List<Design> = emptyList()
    private val sounds = sortedMapOf<String, String>()

    /** Sound filters that extensions switched on. */
    val filters: Collection<String> get() = sounds.values
    var themes: List<Theme> = emptyList()
        private set

    /** Something is on that does more than bring looks. */
    private var busy = false
    private var beat: Job? = null

    fun start() {
        // The designs that come with the app are there with the first picture; the engine takes a moment longer.
        val a = JSONArray(hub.app.assets.open("designs.json").bufferedReader().use { it.readText() })
        builtin = ExtScreen(JSONObject().put("designs", a)).designs ?: emptyList()
        // What was added is remembered as well, so the app does not change its clothes while it starts.
        val last = hub.store.read("looks.json")?.let { t -> runCatching { ExtScreen(JSONObject(t)) }.getOrNull() }
        themes = last?.themes ?: emptyList()
        designs(if (builtin.any { it.slug == hub.store.s("design", "pixel") }) builtin else last?.designs ?: builtin)
        if (!Engine.here) return
        hub.scope.launch {
            withContext(line) { engine = Engine.open(File(hub.app.filesDir, "lua").path.encodeToByteArray()) }
            ask("start")
        }
    }

    // ------------------------------------------------------------ what the screens ask for

    fun enable(id: String, on: Boolean) { hub.scope.launch { ask("enable", "id" to id, "on" to on).let { if (it.isNotEmpty()) hub.toast(it) } } }
    fun all(on: Boolean, except: String) { hub.scope.launch { ask("enable_all", "on" to on, "except" to except) } }
    fun action(ext: String, action: String, value: Any?) { hub.scope.launch { ask("action", "ext" to ext, "id" to action, "value" to (value ?: JSONObject.NULL)) } }
    fun remove(id: String) { hub.scope.launch { ask("remove", "id" to id).let { hub.toast(it.ifEmpty { "The extension was removed" }) } } }

    /** False when this extension comes with the app anyway; says why it cannot be used otherwise. */
    suspend fun install(p: Tnt.Pack): Boolean {
        require(Engine.here) { "This version of tntron was made without the engine for extensions" }
        val e = ask("add", "slug" to p.slug, "manifest" to p.manifest, "lua" to p.lua)
        require(e.isEmpty() || e == "already here") { "${p.name}: $e" }
        return e.isEmpty()
    }

    // ------------------------------------------------------------ what happens on the phone

    fun songChanged(s: Song?) { does.turn(s); event("trackChange") }
    fun deleted(gone: Set<String>) = does.deleted(gone)
    fun playingChanged() = event("playbackStateChange")
    /** The names are the ones the PC uses. */
    private fun event(name: String) { if (busy) hub.scope.launch { ask("event", "name" to name) }; wake() }

    /** What came back for something the extension had asked for. */
    fun answer(ext: String, name: String, payload: JSONObject) { hub.scope.launch { ask("answer", "ext" to ext, "name" to name, "payload" to payload) } }

    /** Once a second while somebody looks or listens; nothing runs in a phone that rests. */
    fun wake() {
        if (!busy || beat?.isActive == true || !awake()) return
        beat = hub.scope.launch { while (busy && awake()) { delay(1000); ask("tick") }; ask("save") }
    }
    private fun awake() = hub.visible || hub.state.phone.playing

    /** Makes sure nothing is lost when Android ends the app. */
    fun save() { if (busy) hub.scope.launch { ask("save") } }

    // ------------------------------------------------------------ talking to the engine

    private var sent: List<Any?> = emptyList()
    private val looks = JSONObject()

    /** Asks one thing and carries out what comes back. Returns what went wrong, or nothing. */
    private suspend fun ask(what: String, vararg more: Pair<String, Any>): String {
        val q = JSONObject().put("do", what); for ((k, v) in more) q.put(k, v)
        if (what != "save") q.put("playback", playback())
        // The list of songs can be long, so it only goes along when it is another one.
        val st = hub.state; val dir = folder()
        val now = listOf(st.songs, st.folders, st.liked, dir, does.queued, does.empty)
        val songs = if (busy || what == "enable" || what == "enable_all" || what == "start") now.takeIf { it.size != sent.size || it.indices.any { i -> it[i] !== sent[i] && it[i] != sent[i] } } else null
        val queued = does.queued; val empty = does.empty; val all = st.songs; val folders = st.folders.filter { it.id != Hub.LIKED }; val liked = st.liked
        val (a, screen) = withContext(line) {
            if (engine == 0L) return@withContext null to null
            if (songs != null) q.put("library", library(all, folders.map { it.id to it.songs }, liked, dir, queued, empty))
            val t = Engine.call(engine, q.toString().encodeToByteArray()) ?: return@withContext null to null
            val o = JSONObject(String(t, Charsets.UTF_8)); o to o.optJSONObject("ui")?.let { ExtScreen(it) }
        }
        if (a == null) return ""
        // Only now is it sure that the engine has them.
        if (songs != null) sent = now
        if (screen != null) show(screen)
        a.optJSONObject("ui")?.let { u -> for (k in listOf("themes", "designs")) u.optJSONArray(k)?.let { looks.put(k, it) }; if (u.has("themes") || u.has("designs")) { val t = looks.toString(); hub.later { hub.store.write("looks.json", t) } } }
        val c = a.optJSONArray("commands"); if (c != null) for (i in 0 until c.length()) c.getJSONObject(i).let { x ->
            try { does.carryOut(x) } catch (e: Exception) { Log.w("tntron", "An extension asked for something that failed: $x", e) }
        }
        return a.str("error")
    }

    private fun show(s: ExtScreen) {
        val st = hub.state
        s.cards?.let { c -> st.extensions = c.sortedBy { it.name.lowercase() }; busy = c.any { it.on && !it.looks && it.error.isEmpty() }; wake() }
        s.tabs?.let { st.extTabs = it }
        s.settings?.let { st.extSettings = it }
        s.badges?.let { st.extBadges = it }
        s.themes?.let { themes = it; hub.themes() }
        s.designs?.let { designs(it); st.wrongDesigns = s.wrong }
    }

    private fun designs(all: List<Design>) {
        val st = hub.state
        // The one design that is always there keeps the settings within reach.
        st.designs = all.ifEmpty { builtin.filter { it.slug == "pixel" } }.sortedBy { ORDER.indexOf(it.slug).let { k -> if (k < 0) 99 else k } }
        val want = hub.store.s("design", "pixel")
        st.design = st.designs.firstOrNull { it.slug == want } ?: st.designs.firstOrNull()
    }

    fun sound(ext: String, filter: String) {
        if (if (filter.isEmpty()) sounds.remove(ext) == null else sounds.put(ext, filter) == filter) return
        hub.player.sound(hub.state.phone.sound)
    }

    // ------------------------------------------------------------ what extensions get to know

    /** Files have their path as a name, like on the PC; everything else has its web address. */
    fun nameOf(s: Song): String = if (s.source == Source.PHONE) hub.pathOf(s) ?: s.id else s.id

    /** The folder that is open, or else the one the music comes from. */
    private fun folder(): String {
        val open = hub.state.pages.lastOrNull { it.startsWith("folder:") }?.removePrefix("folder:")
        return listOf(open, does.opened, hub.state.phone.song?.folder).firstOrNull { d -> d != null && hub.state.folders.any { it.id == d && it.id != Hub.LIKED } } ?: hub.state.folders.firstOrNull { it.id != Hub.LIKED }?.id ?: ""
    }

    private fun Double.short() = if (isFinite()) (this * 1000).roundToLong() / 1000.0 else 0.0

    private fun playback(): JSONObject {
        val n = hub.state.phone; val t = hub.state.clock(); val at = n.position(t); val s = n.song; val v = n.sound; val sum = hub.state.stats
        val o = JSONObject().put("playing", n.playing).put("paused", s != null && !n.playing).put("stopped", s == null).put("muted", n.muted)
            .put("position_sec", (at / 1000.0).short()).put("duration_sec", (n.lengthMs / 1000.0).short()).put("volume", n.volume.toDouble()).put("speed", v.speed.toDouble().short())
            .put("pitch_st", v.pitch.toDouble().short()).put("link_pitch", v.linkPitch).put("spatial_on", v.spatial).put("spatial_hz", v.spatialHz.toDouble().short())
            .put("shuffle", n.shuffle).put("loop_mode", when (n.repeat) { Repeat.OFF -> "Off"; Repeat.ONE -> "Track"; Repeat.ALL -> "All" })
            .put("title", s?.title ?: "").put("artist", s?.artist ?: "").put("album", s?.album ?: "").put("track_path", s?.let(::nameOf) ?: "")
            .put("lyric", n.lyrics?.let { l -> l.lines.getOrNull(l.at(at))?.text } ?: "").put("beat_pulse", n.beat.toDouble().short()).put("peak_db", -96.0)
            .put("bands", JSONArray().apply { for (b in n.bands) put(b.toDouble().short()) }).put("lifetime_listen_sec", sum.totalMs / 1000).put("lifetime_plays", sum.plays)
        if (n.bpm > 0) o.put("bpm", n.bpm.toDouble())
        hub.player.exo.audioFormat?.let { f ->
            f.sampleMimeType?.let { o.put("codec", CODECS[it] ?: it.substringAfter('/')) }
            if (f.sampleRate > 0) o.put("sample_rate_hz", f.sampleRate); if (f.channelCount > 0) o.put("channels", f.channelCount); if (f.bitrate > 0) o.put("bitrate_kbps", f.bitrate / 1000)
        }
        return o
    }

    private fun library(all: List<Song>, folders: List<Pair<String, List<Song>>>, liked: Set<String>, dir: String, queued: List<Song>, empty: Set<String>): JSONObject {
        fun row(s: Song) = JSONObject().put("title", s.title).put("artist", s.artist).put("album", s.album).put("folder", s.folder.substringAfterLast('/')).put("path", nameOf(s)).put("duration_sec", s.durationMs / 1000.0).put("is_favorite", s.id in liked)
        fun rows(l: List<Song>) = JSONArray().apply { for (s in l) put(row(s)) }
        fun place(path: String, songs: List<Song>) = JSONObject().put("name", path.substringAfterLast('/')).put("path", path).put("track_count", songs.size).put("total_duration_sec", songs.sumOf { it.durationMs } / 1000.0)
        return JSONObject().put("current_dir", dir).put("tracks", rows(folders.firstOrNull { it.first == dir }?.second ?: emptyList())).put("library_tracks", rows(all))
            .put("folders", JSONArray().apply { for ((p, l) in folders) put(place(p, l)); for (p in empty) if (folders.none { it.first == p }) put(place(p, emptyList())) })
            .put("favorites", JSONArray().apply { for (s in all) if (s.id in liked) put(nameOf(s)) }).put("queue", rows(queued))
    }

    companion object {
        private val ORDER = listOf("pixel", "disc", "android", "panels", "cover")
        private val CODECS = mapOf("audio/mpeg" to "mp3", "audio/mp4a-latm" to "aac", "audio/raw" to "pcm", "audio/alac" to "alac")
    }
}
