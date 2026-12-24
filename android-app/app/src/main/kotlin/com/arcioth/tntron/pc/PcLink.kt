package com.arcioth.tntron.pc

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.arcioth.tntron.Hub
import com.arcioth.tntron.core.*
import com.arcioth.tntron.remote.LinkHub
import com.arcioth.tntron.remote.TntronRemoteClient
import com.arcioth.tntron.ui.Link
import com.arcioth.tntron.ui.SearchState
import com.arcioth.tntron.widget.PlayerWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** tntron on the PC: finds it, stays linked with it, shows what it plays and passes on what is pressed. */
class PcLink(private val hub: Hub) : LinkHub.Listener {
    private val st = hub.state
    private val link = st.link
    private val pc = st.pc
    private val clock get() = st.clock()
    private val main = Handler(Looper.getMainLooper())
    private val lh = LinkHub.get()
    private val client: TntronRemoteClient get() = lh.client

    /** The one PC this phone knows, and the ways to it. */
    private data class Known(val name: String = "", val id: String = "", val host: String = "", val port: Int = Lan.PORT, val token: String = "", val mac: String = "")
    private var known: Known? = null
    /** What this version of tntron on the PC offers. */
    private var can: Set<String> = emptySet()
    /** Where files can be fetched from, while there is a way for them. */
    @Volatile private var files: String? = null
    @Volatile private var token = ""

    private fun save(k: Known?) {
        known = k; token = k?.token ?: ""
        hub.store.secret("pc", k?.let { JSONObject().put("name", it.name).put("id", it.id).put("host", it.host).put("port", it.port).put("token", it.token).put("mac", it.mac).toString() } ?: "")
        hub.store.secret("pc_token", token)
        link.known = k != null; link.name = k?.name ?: ""
    }

    fun start() {
        val t = hub.store.secret("pc")
        if (t.isNotEmpty()) runCatching { val o = JSONObject(t); known = Known(o.str("name"), o.str("id"), o.str("host"), o.optInt("port", Lan.PORT), o.str("token"), o.str("mac")) }
        token = known?.token ?: ""; link.known = known != null; link.name = known?.name ?: ""
        lh.addListener(this)
        hub.places.pc = { path -> files?.let { "$it/song?" + Net.query("path" to path, "t" to token) } }
        hub.art.fromPc = ::picture
    }

    // ------------------------------------------------------------ staying linked

    private val leave = Runnable { if (!hub.visible && !hub.streaming.running && !fetching()) { lh.shutdownLink(); down() } }
    private fun fetching() = st.phone.playing && st.phone.song?.source == Source.PC

    /** Somebody looks at the app, or needs the PC. */
    fun wake() {
        main.removeCallbacks(leave)
        if (!hub.visible) rest()
        paired()
        if (known != null && !client.isActive) dial(known!!.host.isEmpty())
    }

    /** Waits up to six seconds for a link; the widget needs one before it can do anything. */
    suspend fun reach(): Boolean {
        if (known == null) return false
        wake()
        for (i in 0 until 60) { if (link.connected) return true; kotlinx.coroutines.delay(100) }
        return link.connected
    }

    /** Nobody looks any more: the link stays up for two minutes, then it would only cost power. */
    fun rest() { main.removeCallbacks(leave); main.postDelayed(leave, 120_000) }

    private fun dial(bluetooth: Boolean) {
        val k = known ?: return
        if (bluetooth && k.mac.isNotEmpty()) client.connectBluetooth(k.mac, k.name) else if (k.host.isNotEmpty()) client.configureAndConnect(k.host, k.port, k.token)
    }

    private var looking: Job? = null
    private var since = 0L

    override fun onConnectionChanged(connected: Boolean, message: String) {
        val was = link.connected
        link.connected = connected; link.message = if (connected) "" else message
        if (connected) {
            val tcp = client.mode == TntronRemoteClient.Mode.TCP
            link.via = if (!tcp) "Bluetooth" else if (client.host == "127.0.0.1") "USB" else "Wi-Fi"
            if (!was) { since = clock; up(tcp) }
            return
        }
        if (was) down()
        val k = known ?: return
        if (message == TntronRemoteClient.ASKS_FOR_CODE) { client.shutdown(); link.needsCode(k); return }
        // Two tries on one way, then the other one. A PC that moved to another address is looked for.
        if (client.failures < 2 || looking?.isActive == true) return
        val tcp = client.mode == TntronRemoteClient.Mode.TCP
        if (tcp) looking = hub.scope.launch {
            var at: Lan.Pc? = null
            if (k.id.isNotEmpty()) runCatching { runInterruptible(Dispatchers.IO) { Lan.search(2200) { p -> if (p.id == k.id) at = p } } }
            val p = at
            if (known != k || link.connected) return@launch
            if (p != null && (p.host != k.host || p.port != k.port)) { save(k.copy(host = p.host, port = p.port)); dial(false) } else if (k.mac.isNotEmpty() && mayBluetooth()) dial(true)
        } else if (k.host.isNotEmpty()) dial(false)
    }

    private fun Link.needsCode(k: Known) { if (hub.visible) ask(Link.Found(k.name, k.host, k.port, true)) else message = "The PC asks for a new code" }

    private fun up(tcp: Boolean) {
        can = emptySet(); files = null; link.canStream = false
        cmd("hello") { r ->
            val h = r?.optJSONObject("hello")
            if (h != null) {
                val p = Lan.read(h, client.host); can = p.can
                known?.let { k -> if (k.name != p.name || k.id != p.id) save(k.copy(name = p.name.ifEmpty { k.name }, id = p.id)) }
            }
            // Paired over Bluetooth is linked enough: songs and covers may then come over Wi-Fi without a code.
            if (!tcp && "key" in can && token.isEmpty()) cmd("phone_key", "id" to id, "name" to me) { a ->
                val t = a?.str("token") ?: ""; val k = known
                if (t.isNotEmpty() && k != null) { save(k.copy(token = t)); outputs() }
            }
            if (tcp) reach(client.host, client.port)
            folders()
        }
        outputs()
    }

    private fun down() {
        files = null; link.canStream = false; link.connected = false
        pc.playing = false; target = FloatArray(16); targetBeat = 0f
    }

    /** Files need Wi-Fi or USB, also while everything else goes over Bluetooth. */
    private fun reach(host: String, port: Int) { if ("files" in can) { files = "http://$host:$port"; link.canStream = true } }

    private fun cmd(name: String, vararg p: Pair<String, Any?>, done: ((JSONObject?) -> Unit)? = null) {
        if (known == null) { done?.invoke(null); return }
        if (!client.isActive) wake()
        val o = JSONObject().put("cmd", name); for ((k, v) in p) if (v != null) o.put(k, v)
        client.send(o) { r -> done?.invoke(r) }
    }

    // ------------------------------------------------------------ finding and linking

    private var searching: Job? = null

    fun search() {
        paired(); searching?.cancel(); link.searching = true; link.found = emptyList()
        searching = hub.scope.launch {
            try {
                runInterruptible(Dispatchers.IO) { Lan.search(4000) { p -> main.post { link.found = link.found.filter { it.host != p.host } + Link.Found(p.name, p.host, p.port, p.needsCode) } } }
            } catch (e: IOException) { link.message = "This phone is not on a Wi-Fi" } finally { link.searching = false }
        }
    }

    private fun mayBluetooth() = Build.VERSION.SDK_INT < 31 || hub.app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** PCs that are paired in the phone's Bluetooth settings. */
    @SuppressLint("MissingPermission")
    fun paired() {
        if (!mayBluetooth()) { link.askBluetooth = true; return }
        link.askBluetooth = false
        val all = (hub.app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.bondedDevices ?: emptySet()
        // Computers first; headphones and watches are no help here.
        val pcs = all.filter { it.bluetoothClass?.majorDeviceClass == android.bluetooth.BluetoothClass.Device.Major.COMPUTER }
        link.paired = pcs.ifEmpty { all.filter { it.bluetoothClass?.majorDeviceClass !in listOf(android.bluetooth.BluetoothClass.Device.Major.AUDIO_VIDEO, android.bluetooth.BluetoothClass.Device.Major.WEARABLE) } }.map { Link.Paired(it.name ?: it.address, it.address) }
    }

    /** Tells this phone apart from another one with the same name. */
    private val id: String by lazy { hub.store.secret("me").ifEmpty { java.util.UUID.randomUUID().toString().also { hub.store.secret("me", it) } } }

    /** What the PC calls this phone. */
    private val me: String get() = Settings.Global.getString(hub.app.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL

    fun connect(p: Link.Found) {
        val k = known
        if (p.needsCode && !(k != null && k.token.isNotEmpty() && k.host == p.host)) { ask(p); return }
        use((k?.takeIf { it.host == p.host } ?: Known(mac = if (k?.name == p.name) k.mac else "")).copy(name = p.name, host = p.host, port = p.port), false)
    }

    fun connectTo(address: String) {
        if (Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}").matches(address)) {
            val name = link.paired.firstOrNull { it.address == address }?.name ?: ""
            use((known?.takeIf { it.name == name } ?: Known(name = name)).copy(mac = address), true); return
        }
        val host = address.substringBefore(':'); val port = address.substringAfter(':', "").toIntOrNull() ?: Lan.PORT
        link.message = "Looking at $host"
        hub.scope.launch {
            val p = withContext(Dispatchers.IO) { Lan.ask(host, port) }
            if (p == null) { link.message = "Nothing answers at $host. Is tntron open on the PC?"; hub.toast(link.message) } else connect(Link.Found(p.name, host, port, p.needsCode))
        }
    }

    private fun use(k: Known, bluetooth: Boolean) {
        val new = known?.let { it.name != k.name || it.id != k.id } ?: true
        save(k); link.message = "Linking with ${link.label}"
        if (new) { link.folders = emptyList(); st.pcSongs = emptyMap(); link.liked = emptySet(); pc.song = null }
        dial(bluetooth)
    }

    private fun ask(p: Link.Found) {
        link.codeError = ""
        hub.scope.launch {
            try { withContext(Dispatchers.IO) { Lan.pair(p.host, p.port, id, me) }; link.askCode = p }
            catch (e: Lan.Refused) { hub.toast(e.message ?: "The PC does not link phones right now") }
            catch (e: IOException) { hub.toast("${p.name.ifEmpty { "The PC" }} does not answer") }
        }
    }

    fun code(code: String) {
        val p = link.askCode ?: return
        hub.scope.launch {
            try {
                val t = withContext(Dispatchers.IO) { Lan.code(p.host, p.port, id, code) }
                link.askCode = null; st.sheet = ""
                use(Known(p.name, host = p.host, port = p.port, token = t, mac = known?.takeIf { it.name == p.name }?.mac ?: ""), false)
                hub.toast("Linked with ${p.name.ifEmpty { "your PC" }}")
            } catch (e: Lan.Refused) { link.codeError = e.message ?: "This is not the code" } catch (e: IOException) { link.codeError = "The PC does not answer" }
        }
    }

    fun forget() {
        val k = known
        looking?.cancel(); lh.shutdownLink(); save(null); down()
        // The key is worth nothing from then on, also when somebody finds it later.
        if (k != null && k.token.isNotEmpty() && k.host.isNotEmpty()) hub.scope.launch(Dispatchers.IO) { Lan.leave(k.host, k.port, k.token) }
        link.message = ""; link.via = ""; link.theme = null; style = ""; link.folders = emptyList(); link.outputs = emptyList(); link.liked = emptySet(); st.pcSongs = emptyMap(); pc.song = null; pc.lyrics = null; pc.window = emptyList(); pc.queue = emptyList()
    }

    // ------------------------------------------------------------ what the PC reports

    /** What was just pressed here wins over reports that were already on their way. */
    private val held = HashMap<String, Long>()
    private fun hold(what: String, ms: Long = 900) { held[what] = clock + ms }
    private fun free(what: String) = clock >= (held[what] ?: 0)

    private var style = ""
    private var target = FloatArray(16)
    private var targetBeat = 0f
    private var words = ""
    private var trouble = -1L

    override fun onStatus(s: JSONObject) {
        // A stream is known by the page it came from; the address the PC plays it from is only good there.
        val t = clock; val path = s.str("page").ifEmpty { s.str("track_path") }
        s.optJSONObject("trouble")?.let { o -> val n = o.optLong("id"); if (n != trouble) { trouble = n; if (t - since > 1500) hub.toast("${link.label}: ${o.str("text")}") } }
        val playing = s.str("state") == "playing"
        val length = (s.optDouble("duration", 0.0) * 1000).roundToLong(); val at = (s.optDouble("position", 0.0) * 1000).roundToLong()
        var new = false
        if (path.isEmpty()) { if (pc.song != null) { pc.song = null; pc.lyrics = null } }
        else if (path != pc.song?.id || s.str("title") != pc.song?.title) {
            new = true
            pc.song = Song(path, s.str("title"), s.str("artist").takeIf { it != "Unknown Artist" } ?: "", s.str("album").takeIf { it != "Unknown Album" } ?: "", if (path.startsWith("/")) path.substringBeforeLast('/', "") else "", length, Source.PC, art = Youtube.id(path)?.let { Youtube.art(it) } ?: "")
            pc.lyrics = null; words = ""; held.remove("place")
        }
        val sound = Sound(s.str("dsp_preset", "Flat"), s.optDouble("bass_db", 0.0).roundToInt(), s.optDouble("mid_db", 0.0).roundToInt(), s.optDouble("treble_db", 0.0).roundToInt(), s.optBoolean("spatial_on"), s.optDouble("spatial_hz", .08).toFloat(), s.optDouble("speed", 1.0).toFloat(), s.optDouble("pitch_st", 0.0).toFloat(), s.optBoolean("link_pitch"))
        if (free("sound")) { sent = sound; if (pc.sound != sound) { val p = pc.position(t); pc.sound = sound; pc.atMs = p; pc.stamp = t } }
        pc.lengthMs = length
        val turned = free("playing") && playing != pc.playing
        if (free("place") && (new || turned || abs(pc.position(t) - at) > 450 || t - pc.stamp > 8000)) { pc.atMs = at; pc.stamp = t }
        if (turned) { pc.playing = playing; PlayerWidget.update(hub.app, hub) } else if (new) PlayerWidget.update(hub.app, hub)
        if (free("volume")) { pc.volume = s.optDouble("volume", 100.0).roundToInt(); pc.muted = s.optBoolean("muted") }
        if (free("list")) { pc.shuffle = s.optBoolean("shuffle"); pc.repeat = when (s.str("loop_mode")) { "All" -> Repeat.ALL; "Track" -> Repeat.ONE; else -> Repeat.OFF } }
        if (free("like")) pc.liked = s.optBoolean("is_favorite")
        val left = if (s.isNull("sleep_remaining_sec")) 0L else s.optLong("sleep_remaining_sec")
        val until = if (left > 0) t + left * 1000 else 0; if (abs(until - pc.sleepUntil) > 2500) pc.sleepUntil = until
        if (free("loop")) { pc.loopA = if (s.isNull("ab_loop_a")) -1 else (s.optDouble("ab_loop_a") * 1000).roundToLong(); pc.loopB = if (s.isNull("ab_loop_b")) -1 else (s.optDouble("ab_loop_b") * 1000).roundToLong() }
        pc.bpm = if (s.isNull("bpm")) 0 else s.optDouble("bpm").roundToInt()
        val b = s.optJSONArray("bands"); target = FloatArray(16) { b?.optDouble(it, 0.0)?.toFloat()?.coerceIn(0f, 1f) ?: 0f }; targetBeat = s.optDouble("beat", 0.0).toFloat().coerceIn(0f, 1f)
        queue(s); lyrics(s)
        s.optJSONObject("ui_style")?.let { u -> val key = u.toString(); if (key != style) { style = key; link.theme = theme(u) } }
    }

    private fun theme(u: JSONObject): Theme? = Tnt.theme(u.put("slug", u.str("theme_slug")).put("label", u.str("theme_label")))

    /** What plays next on the PC: songs that were added come before the rest of its list. */
    private sealed class Line { class Listed(val index: Int) : Line(); class Added(val index: Int) : Line() }
    private var lines: List<Line> = emptyList()
    private var queueKey = ""

    private fun queue(s: JSONObject) {
        val a = s.optJSONArray("playlist_items") ?: JSONArray(); val q = s.optJSONArray("queue_items") ?: JSONArray()
        val key = a.toString() + q; if (key == queueKey) return; queueKey = key
        val songs = ArrayList<Song>(); val l = ArrayList<Line>(); var at = -1
        fun song(o: JSONObject, what: String) = Song("$what:${o.optInt("playlist_index")}", o.str("title"), o.str("artist").takeIf { it != "Unknown Artist" } ?: "", durationMs = if (o.isNull("duration")) 0 else (o.optDouble("duration") * 1000).roundToLong(), source = Source.PC)
        fun added() { for (i in 0 until q.length()) q.optJSONObject(i)?.let { songs.add(song(it, "added")); l.add(Line.Added(it.optInt("playlist_index", i))) } }
        for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; songs.add(song(o, "listed")); l.add(Line.Listed(o.optInt("playlist_index", i))); if (o.optBoolean("is_current")) { at = songs.lastIndex; added() } }
        if (at < 0) added()
        lines = l; pc.queue = songs; pc.queueAt = at; pc.loose = l.indices.filterTo(HashSet()) { l[it] is Line.Added }
    }

    /** The whole text when the PC can send it, else the few lines around the one being sung. */
    private fun lyrics(s: JSONObject) {
        val w = s.optJSONArray("lyrics_window"); val n = w?.length() ?: 0
        if ("lyrics" in can) {
            val key = if (n == 0) "" else s.str("track_path") + s.str("lyrics_target_lang") + (s.optJSONArray("lyrics_window_translated")?.length() ?: 0)
            if (key == words) return; words = key
            if (key.isEmpty()) { pc.lyrics = null; return }
            cmd("get_lyrics") { r ->
                val a = r?.optJSONArray("lyrics") ?: return@cmd; if (key != words) return@cmd
                val all = (0 until a.length()).map { val o = a.getJSONObject(it); LyricLine((o.optDouble("time", 0.0) * 1000).roundToLong(), o.str("text"), o.str("translated")) }
                pc.window = emptyList(); pc.lyrics = if (all.isEmpty()) null else Lyrics(all, all.any { it.ms > 0 }, "")
            }
            return
        }
        val list = (0 until n).map { w!!.str(it) }
        pc.windowAt = list.indexOfFirst { it.startsWith("> ") }
        val plain = list.map { it.removePrefix("> ").trim() }; if (plain != pc.window) pc.window = plain
    }

    private var shown: Bitmap? = null
    override fun onCoverChanged(cover: Bitmap?) {
        shown = cover
        // The key of a picture is part of the song, so a late one is noticed.
        if (cover != null) pc.song = pc.song?.let { it.copy(art = "pc" + cover.generationId) }
    }

    /** Pictures of the PC's songs: the one that plays over any link, the others over Wi-Fi and USB. */
    private fun picture(s: Song, px: Int): Bitmap? {
        if (s.art.startsWith("pc")) shown?.let { return it }
        if (s.art.startsWith("http")) return hub.art.decode(Net.get(s.art, timeout = 6000), px)
        val at = files ?: return null; if (!s.id.startsWith("/")) return null
        return hub.art.decode(Net.get("$at/cover?" + Net.query("path" to s.id, "size" to px.toString(), "t" to token), timeout = 6000), px)
    }

    /** Lets the bars glide between two reports. */
    fun move() {
        val old = pc.bands; val to = if (pc.playing) target else ZERO
        if (to === ZERO && old.all { it == 0f }) { if (pc.beat != 0f) pc.beat = 0f; return }
        pc.bands = FloatArray(16) { (old[it] + (to[it] - old[it]) * if (to[it] > old[it]) .5f else .18f).let { v -> if (v < .008f) 0f else v } }
        pc.beat = maxOf(if (pc.playing) targetBeat else 0f, pc.beat * .86f).let { if (it < .01f) 0f else it }
    }

    // ------------------------------------------------------------ the PC's music

    private fun songs(a: JSONArray?): List<Song> = if (a == null) emptyList() else (0 until a.length()).map { i -> val o = a.getJSONObject(i); val p = o.str("path")
        Song(p, o.str("title"), o.str("artist").takeIf { it != "Unknown Artist" } ?: "", o.str("album").takeIf { it != "Unknown Album" } ?: "", p.substringBeforeLast('/', ""), if (o.isNull("duration")) 0 else (o.optDouble("duration") * 1000).roundToLong(), Source.PC) }

    private fun hearts(a: JSONArray?) { if (a != null) link.liked = link.liked + (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optBoolean("is_favorite") }.map { it.str("path") } }

    /** Titles the PC was still reading: the same question is asked again until they are there. */
    private fun late(l: JSONObject, tries: Int, again: () -> Unit) { if (l.optBoolean("pending") && tries < 12) main.postDelayed({ if (link.connected) again() }, 600L + tries * 300) }

    private fun folders() {
        cmd("get_library", "limit" to 1) { r ->
            val l = r?.optJSONObject("library") ?: return@cmd; val a = l.optJSONArray("folders") ?: return@cmd
            // The songs come when a folder is opened; until then the PC names one that lends it its picture.
            fun face(o: JSONObject, dir: String) = o.str("face").takeIf { it.isNotEmpty() }?.let { Song(it, "", folder = dir, source = Source.PC) }
            val all = (0 until a.length()).map { val o = a.getJSONObject(it); val p = o.str("path"); Folder(p, o.str("name"), count = o.optInt("track_count"), source = Source.PC, face = face(o, p)) }.filter { it.count > 0 }
            // Songs that lie in the music folder itself have no folder of their own.
            val loose = l.str("root").takeIf { l.optInt("loose") > 0 }?.let { listOf(Folder(it, it.substringAfterLast('/'), count = l.optInt("loose"), source = Source.PC, face = face(l, it))) } ?: emptyList()
            link.folders = link.folders.filter { it.id == LIKED } + all + loose
        }
        if ("favorites" in can) favourites(0)
    }

    private fun favourites(tries: Int) {
        cmd("get_library", "favorites" to true, "limit" to 500) { r ->
            val l = r?.optJSONObject("library") ?: return@cmd; val a = l.optJSONArray("tracks"); hearts(a); val s = songs(a)
            st.pcSongs = st.pcSongs + (LIKED to s); link.folders = (if (s.isEmpty()) emptyList() else listOf(Folder(LIKED, "Favourites", s, source = Source.PC))) + link.folders.filter { it.id != LIKED }
            late(l, tries) { favourites(tries + 1) }
        }
    }

    fun openFolder(f: Folder) { if (f.id != LIKED) page(f.id, 0, emptyList(), 0) }

    private fun page(folder: String, from: Int, before: List<Song>, tries: Int) {
        cmd("get_library", "folder" to folder, "limit" to 500, "offset" to if (from > 0) from else null, "here" to if ("here" in can) true else null) { r ->
            val l = r?.optJSONObject("library") ?: return@cmd; val a = l.optJSONArray("tracks"); hearts(a)
            val new = songs(a)
            if (tries > 0) { val by = new.associateBy { it.id }; st.pcSongs[folder]?.let { old -> st.pcSongs = st.pcSongs + (folder to old.map { by[it.id] ?: it }) } }
            else {
                val all = before + new
                // The PC goes by file name.
                st.pcSongs = st.pcSongs + (folder to all.sortedWith(compareBy(Names.natural) { it.id.substringAfterLast('/').lowercase() }))
                if (l.optBoolean("more") && new.isNotEmpty()) page(folder, all.size, all, 0)
            }
            late(l, tries) { page(folder, from, before, tries + 1) }
        }
    }

    fun find(q: String) {
        if (q.isBlank()) { link.search = SearchState(); return }
        link.search = SearchState(q, busy = true, songs = link.search.songs)
        find(q, 0)
    }

    private fun find(q: String, tries: Int) {
        cmd("get_library", "query" to q.trim(), "limit" to 200) { r ->
            if (link.search.query != q) return@cmd
            val l = r?.optJSONObject("library"); val a = l?.optJSONArray("tracks"); hearts(a); val s = songs(a)
            link.search = SearchState(q, busy = s.isEmpty() && l?.optBoolean("pending") == true && tries < 12, songs = s, error = if (r == null) "The PC does not answer right now." else "")
            if (l != null) late(l, tries) { if (link.search.query == q) find(q, tries + 1) }
        }
    }

    fun rescan() { cmd("rescan"); hub.toast("The PC looks for new music"); main.postDelayed({ folders() }, 4000) }

    private fun outputs() {
        cmd("get_android_status") { r ->
            val a = r?.optJSONObject("android") ?: return@cmd
            val o = a.optJSONArray("sinks"); link.outputs = if (o == null) emptyList() else (0 until o.length()).map { val x = o.getJSONObject(it); Link.Output(x.str("name"), x.str("description").ifEmpty { x.str("name") }, x.optBoolean("is_default")) }
            // Linked over Bluetooth, but maybe in the same Wi-Fi as well: then files can come that way.
            if (client.mode == TntronRemoteClient.Mode.BLUETOOTH && "files" in can && token.isNotEmpty()) {
                val ips = a.optJSONArray("lan_ips")?.let { l -> (0 until l.length()).map { l.str(it) } } ?: emptyList(); val port = a.optInt("lan_port", Lan.PORT)
                hub.scope.launch { withContext(Dispatchers.IO) { ips.firstOrNull { it.isNotEmpty() && Lan.ask(it, port, 1200) != null } }?.let { reach(it, port) } }
            }
        }
    }

    fun output(id: String) { link.outputs = link.outputs.map { it.copy(active = it.id == id) }; cmd("set_audio_sink", "sink_name" to id) { main.postDelayed({ outputs() }, 900) } }

    // ------------------------------------------------------------ what can be pressed

    fun toggle() { pc.atMs = pc.position(clock); pc.stamp = clock; pc.playing = !pc.playing; hold("playing"); hold("place", 500); cmd("toggle") }
    private fun moved() { held.remove("place"); held.remove("playing") }
    fun next() { moved(); cmd("next") }
    fun prev() { moved(); cmd("prev") }
    fun seek(ms: Long) { pc.atMs = ms.coerceIn(0, pc.lengthMs.coerceAtLeast(0)); pc.stamp = clock; hold("place", 700); soon("seek") { cmd("seek", "value" to ms / 1000.0) } }
    fun shuffle() { pc.shuffle = !pc.shuffle; hold("list"); cmd("shuffle") }
    fun repeat() { hold("list", 300); cmd("cycle_loop") }
    fun volume(v: Int) { pc.volume = v; pc.muted = false; hold("volume"); soon("volume") { cmd("volume", "value" to v) } }
    fun step(d: Int) = volume((pc.volume + d).coerceIn(0, 100))
    fun mute() { pc.muted = !pc.muted; hold("volume"); cmd("mute", "value" to pc.muted) }
    fun like() { pc.song?.let { like(it) } }
    fun like(s: Song) {
        val path = s.id.takeIf { it.startsWith("/") } ?: return
        link.liked = if (path in link.liked) link.liked - path else link.liked + path
        if (path == pc.song?.id) { pc.liked = !pc.liked; hold("like") }
        cmd("toggle_favorite", "path" to path) { folders() }
    }
    /** The PC counts whole minutes; the end of the song is worked out here. */
    fun sleep(minutes: Int) { val m = if (minutes < 0) ((pc.lengthMs - pc.position(clock)) / 60_000 + 1).toInt() else minutes; pc.sleepUntil = if (m == 0) 0 else clock + m * 60_000L; cmd("sleep", "minutes" to if (m == 0) JSONObject.NULL else m) }
    fun loopMark() {
        hold("loop"); val at = pc.position(clock)
        when { pc.loopA < 0 -> { pc.loopA = at; cmd("ab_loop", "action" to "a") }; pc.loopB < 0 -> { pc.loopB = at; cmd("ab_loop", "action" to "b") }; else -> { pc.loopA = -1; pc.loopB = -1; cmd("ab_loop", "action" to "clear") } }
    }
    fun translate(lang: String) { cmd("translate_lyrics", "lang" to lang) }

    fun play(list: List<Song>, at: Int, shuffle: Boolean) {
        val s = list[at]; moved()
        val folder = s.folder.takeIf { f -> list.all { it.folder == f } && (link.folders.firstOrNull { it.id == f }?.count ?: -1) == list.size }
        if (folder != null || "play_list" !in can) { if (shuffle && folder != null) cmd("play_folder", "path" to folder, "shuffle" to true) else cmd("play_path", "path" to s.id); return }
        val most = if (link.via == "Bluetooth") 150 else 1000; val from = (at - most / 4).coerceIn(0, (list.size - most).coerceAtLeast(0))
        cmd("play_list", "paths" to JSONArray(list.drop(from).take(most).map { it.id }), "start" to s.id, "shuffle" to shuffle)
    }

    /** A folder can be started before its songs are known here. */
    fun playFolder(f: Folder, shuffle: Boolean) {
        if (f.id != LIKED) { moved(); cmd("play_folder", "path" to f.id, "shuffle" to shuffle); return }
        val list = st.songsOf(f); if (list.isNotEmpty()) play(list, if (shuffle) list.indices.random() else 0, shuffle)
    }

    /** The PC plays videos itself when its YouTube extension is there. */
    fun playYoutube(s: Song, ms: Long = 0): Boolean {
        if ("youtube" !in can || !link.connected) return false
        moved(); cmd("play_youtube", "url" to s.id, "title" to s.title, "artist" to s.artist, "position" to ms / 1000.0) { r -> if (r?.optBoolean("ok") != true) hub.toast(r?.str("error")?.ifEmpty { null } ?: "The PC could not play this video") }
        return true
    }

    fun playNext(s: Song) { if (s.id.startsWith("/")) cmd("play_next_in_queue", "path" to s.id) }
    fun enqueue(s: Song) { if (s.id.startsWith("/")) cmd("add_to_queue", "path" to s.id) }
    fun playAt(i: Int) { moved(); when (val l = lines.getOrNull(i)) { is Line.Listed -> cmd("play_upcoming", "index" to l.index); is Line.Added -> cmd("play_queue_item", "index" to l.index); null -> Unit } }
    fun removeAt(i: Int) { (lines.getOrNull(i) as? Line.Added)?.let { cmd("remove_from_queue", "index" to it.index) } }

    /** What the PC's sound was last told to be; its bands can only be moved in steps. */
    private var sent = Sound()
    fun sound(s: Sound) {
        val p = pc.position(clock); pc.sound = s; pc.atMs = p; pc.stamp = clock
        hold("sound", 1400); soon("sound") { push(pc.sound) }
    }

    private fun push(to: Sound) {
        var from = sent; sent = to
        if (to.preset != from.preset && to.preset != "Custom") { cmd("dsp_preset", "preset" to to.preset); from = from.withPreset(to.preset) }
        if (to.bass != from.bass) cmd("step_bass", "delta" to to.bass - from.bass)
        if (to.mid != from.mid) cmd("step_mid", "delta" to to.mid - from.mid)
        if (to.treble != from.treble) cmd("step_treble", "delta" to to.treble - from.treble)
        if (to.spatial != from.spatial) cmd("set_spatial", "enabled" to to.spatial)
        if (to.spatialHz != from.spatialHz) cmd("set_spatial", "delta_hz" to (to.spatialHz - from.spatialHz).toDouble())
        if (to.speed != from.speed) cmd("speed", "value" to to.speed.toDouble())
        if (to.pitch != from.pitch || to.linkPitch != from.linkPitch) cmd("pitch", "value" to to.pitch.toDouble(), "link_pitch" to to.linkPitch)
    }

    /** A finger on a slider moves faster than the PC needs to know: the newest value goes out every 90 ms. */
    private val waiting = HashMap<String, () -> Unit>()
    private val last = HashMap<String, Long>()
    private fun soon(what: String, work: () -> Unit) {
        val free = waiting.put(what, work) == null
        if (free) main.postDelayed({ last[what] = clock; waiting.remove(what)?.invoke() }, (90 - (clock - (last[what] ?: 0))).coerceIn(0, 90))
    }

    // ------------------------------------------------------------ going on somewhere else

    /** The song on this phone goes on at the PC, at the same second. */
    fun toPc() {
        val s = st.phone.song
        if (!link.connected) { hub.toast("${link.label} is not reachable right now"); return }
        if (s == null) { hub.use(Device.PC); return }
        fun gone() { hub.player.exo.pause(); hub.use(Device.PC); hub.toast("Goes on at ${link.label}") }
        fun ms() = st.phone.position(clock)
        if (s.source == Source.PC) { start(s.id, ms()); gone(); return }
        if (s.source == Source.YOUTUBE && playYoutube(s, ms())) { gone(); return }
        cmd("get_library", "query" to s.title, "limit" to 100) { r ->
            val hit = songs(r?.optJSONObject("library")?.optJSONArray("tracks")).firstOrNull { Names.same(it, s) }
            if (hit != null) { start(hit.id, ms()); gone() } else hub.toast(if (r == null) "${link.label} does not answer" else "${link.label} does not have ${s.title}")
        }
    }

    private fun start(path: String, ms: Long) {
        moved()
        if ("play_list" in can) { cmd("play_path", "path" to path, "position" to ms / 1000.0); return }
        // Older versions need the song to be open before they can jump.
        val t = clock; cmd("play_path", "path" to path) { main.postDelayed({ cmd("seek", "value" to (ms + clock - t) / 1000.0) }, 700) }
    }

    /** The song on the PC goes on here. */
    fun toPhone() {
        val s = pc.song
        if (s == null) { hub.use(Device.PHONE); return }
        val at = pc.position(clock)
        val here = st.songs.firstOrNull { Names.same(it, s) }
        when {
            here != null -> { val list = st.folders.firstOrNull { it.id == here.folder }?.songs ?: listOf(here); cmd("pause"); hub.playHere(list, list.indexOf(here).coerceAtLeast(0), false, at) }
            link.canStream && s.id.startsWith("/") -> { val list = st.pcSongs[s.folder]?.takeIf { l -> l.any { it.id == s.id } } ?: listOf(s); cmd("pause"); hub.playHere(list, list.indexOfFirst { it.id == s.id }.coerceAtLeast(0), false, at) }
            s.id.startsWith("http") && Youtube.id(s.id) != null -> { cmd("pause"); hub.playHere(listOf(s.copy(source = Source.YOUTUBE)), 0, false, at) }
            else -> { hub.toast("${s.title} is only on the PC. Link over Wi-Fi to play it here."); return }
        }
        hub.toast("Goes on here")
    }

    companion object { const val LIKED = "pc:liked"; private val ZERO = FloatArray(16) }
}
