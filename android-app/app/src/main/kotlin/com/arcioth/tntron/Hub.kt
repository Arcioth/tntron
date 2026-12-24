package com.arcioth.tntron

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.arcioth.tntron.core.*
import com.arcioth.tntron.data.*
import com.arcioth.tntron.ext.Extensions
import com.arcioth.tntron.pc.PcLink
import com.arcioth.tntron.player.PhonePlayer
import com.arcioth.tntron.player.Places
import com.arcioth.tntron.player.PlayerService
import com.arcioth.tntron.stream.Streaming
import com.arcioth.tntron.ui.*
import com.arcioth.tntron.widget.PlayerWidget
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*
import java.time.LocalDate

/** The parts of the phone that only a visible screen can ask for. */
interface Window {
    fun askMusic()
    fun askBluetooth()
    fun askCapture()
    fun askDelete(songs: List<Uri>)
    fun pickFile()
    fun pickFolder()
}

/**
 * The centre of the app. It lives as long as the process, owns the player and everything the screens show, and
 * carries out what they ask for, on the phone or on the PC.
 */
class Hub private constructor(val app: Application) : Actions {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e -> Log.e("tntron", "Something failed on the side", e) })
    private val main = Handler(Looper.getMainLooper())
    val store = Store(app)
    val state = AppState().apply { clock = { SystemClock.elapsedRealtime() } }
    val places = Places()
    val art = Art(app)
    val library: Library = Library(app) { scan() }
    val podcasts = Podcasts(this)
    val videos = Videos(this)
    private val finder = LyricsFinder(this)
    private val history = History()
    val ext = Extensions(this)
    val pc = PcLink(this)
    val player = PhonePlayer(app, this)
    val streaming = Streaming(this)

    var window: Window? = null
    var visible = false
        private set

    private val phone get() = state.phone
    private val onPc get() = state.device == Device.PC

    // ------------------------------------------------------------ starting

    private val first = CompletableDeferred<Unit>()
    /** Waits until the music and the last list are known. */
    suspend fun ready() { withTimeoutOrNull(8_000) { first.await() } }

    @Volatile private var byId: Map<String, Song> = emptyMap()
    @Volatile private var paths: Map<String, String> = emptyMap()
    @Volatile private var ids: Map<String, String> = emptyMap()
    /** Songs from elsewhere that were played or put in the list. */
    private val guests = java.util.concurrent.ConcurrentHashMap<String, Song>()
    private var found = Library.Found(emptyList(), emptyList(), emptyMap())

    fun songById(id: String): Song? = byId[id] ?: guests[id] ?: likes.values.firstOrNull { it.song.id == id }?.song
    fun pathOf(s: Song): String? = paths[s.id]
    fun songAt(path: String): Song? = ids[path]?.let { byId[it] }

    private fun start() {
        Net.agent = "tntron/${BuildConfig.VERSION_NAME} (https://github.com/Arcioth/tntron)"
        fonts()
        state.covers = art
        state.version = BuildConfig.VERSION_NAME
        state.colours = store.s("colours", "theme:openify"); state.mode = store.s("mode", "system"); state.moving = store.s("moving", "full")
        state.showLyrics = store.b("show_lyrics", false); state.lyricsOnline = store.b("lyrics_online", true); state.lyricsLang = store.s("lyrics_lang")
        state.canWallpaper = Build.VERSION.SDK_INT >= 31
        wallpaper(); themes(); lyricsFiles()
        guard()
        ext.start()
        player.sound(store.sound())
        pc.start(); streaming.start()
        state.device = if (state.link.known && store.s("device") == "pc") Device.PC else Device.PHONE
        state.needsMusic = !library.allowed()
        scope.launch {
            likes()
            val old = withContext(Dispatchers.IO) { store.read("history.json")?.let { runCatching { history.read(it) } }; store.queue() }
            podcasts.load(); stats()
            if (library.allowed()) read()
            if (old != null && player.exo.mediaItemCount == 0) {
                val songs = old.songs.map { known(it) }; guests(songs)
                val ms = if (store.s("at_song") == old.songs[old.at].id) store.s("at_ms").toLongOrNull() ?: old.ms else old.ms
                player.play(songs, old.at, false, ms, false)
                if (old.repeat != Repeat.OFF) player.repeat(old.repeat)
            }
            first.complete(Unit)
        }
    }

    /** The typefaces of the designs, for the screens and the widget. */
    private fun fonts() {
        Fonts.pixel = FontFamily(Font(R.font.jersey10))
        Fonts.text = FontFamily(Font(R.font.geist_regular), Font(R.font.geist_semibold, FontWeight.SemiBold))
        Fonts.round = FontFamily(Font(R.font.round_regular), Font(R.font.round_semibold, FontWeight.SemiBold), Font(R.font.round_bold, FontWeight.Bold))
        Fonts.narrow = FontFamily(Font(R.font.sofia_bold, FontWeight.Bold), Font(R.font.sofia_extrabold, FontWeight.ExtraBold))
        Fonts.wide = FontFamily(Font(R.font.archivo_wide, FontWeight.ExtraBold))
    }

    /** The colours Android made from the wallpaper. */
    fun wallpaper() {
        if (Build.VERSION.SDK_INT >= 31) state.wallpaper = Tint(app.getColor(android.R.color.system_accent1_600), app.getColor(android.R.color.system_accent1_200), app.getColor(android.R.color.system_accent1_900))
    }

    // ------------------------------------------------------------ the phone's music

    private var scanning: Job? = null
    fun scan() {
        state.needsMusic = !library.allowed()
        if (state.needsMusic) return
        scanning?.cancel()
        scanning = scope.launch { state.scanning = true; try { read() } finally { state.scanning = false } }
    }

    private suspend fun read() {
        val f = withContext(Dispatchers.IO) { library.read() }
        found = f; byId = f.songs.associateBy { it.id }; paths = f.paths; ids = f.paths.entries.associate { it.value to it.key }
        show(); PlayerService.libraryChanged()
        videos.known(byId.keys, paths.values)
    }

    private fun shown(id: String) = when { id in store.all("folders_off") -> false; id in store.all("folders_on") -> true; else -> library.looksLikeMusic(id) }

    private fun show() {
        val on = found.folders.filter { shown(it.id) }
        // A liked file can get a new number when Android looks through its storage again.
        val hearts = likes.values.mapNotNull { l -> if (l.song.source != Source.PHONE) l.song else byId[l.song.id]?.takeIf { paths[it.id] == l.path } ?: songAt(l.path) }.reversed()
        state.liked = hearts.map { it.id }.toSet()
        state.musicFolders = found.folders.map { MusicFolder(it.id, it.name, it.count, shown(it.id)) }
        state.songs = on.flatMap { it.songs }
        state.folders = (if (hearts.isEmpty()) emptyList() else listOf(Folder(LIKED, "Favourites", hearts))) + on
        phone.song?.let { phone.liked = state.isLiked(it) }
    }

    /** The song as the phone knows it now; saved lists can hold old numbers. */
    private fun known(s: Song): Song = if (s.source != Source.PHONE) s else byId[s.id] ?: found.songs.firstOrNull { it.title == s.title && it.artist == s.artist && it.durationMs == s.durationMs } ?: s

    fun find(q: String): List<Song> {
        val words = q.trim().lowercase().split(' ').filter { it.isNotEmpty() }; if (words.isEmpty()) return emptyList()
        return state.songs.filter { s -> val t = "${s.title} ${s.artist} ${s.album}".lowercase(); words.all { it in t } }.sortedBy { if (it.title.lowercase().startsWith(words[0])) 0 else 1 }.take(200)
    }

    /** Android itself asks before anything is deleted. */
    fun delete(songs: List<Song>) {
        val here = songs.filter { it.source == Source.PHONE }.map { Uri.parse(it.id) }; if (here.isEmpty()) return
        if (Build.VERSION.SDK_INT < 30) toast("On this phone only its own file app can delete songs") else window?.askDelete(here)
    }
    fun deleted(gone: List<Uri>) {
        val ids = gone.map { it.toString() }.toSet()
        ext.deleted(ids); player.forget(ids)
        toast(if (gone.size == 1) "The song was deleted" else "${songs(gone.size)} were deleted"); scan()
    }

    override fun allowMusic() { window?.askMusic() }
    override fun rescan() { if (onPc) pc.rescan() else { toast("Looking for new music"); scan() } }
    override fun folderShown(id: String, on: Boolean) {
        store.set("folders_off", if (on) store.all("folders_off") - id else store.all("folders_off") + id)
        store.set("folders_on", if (on) store.all("folders_on") + id else store.all("folders_on") - id)
        show()
    }

    // ------------------------------------------------------------ favourites

    private class Like(val song: Song, val path: String)
    private val likes = LinkedHashMap<String, Like>()

    private suspend fun likes() {
        val t = withContext(Dispatchers.IO) { store.read("likes.json") } ?: return
        runCatching { val a = org.json.JSONArray(t); for (i in 0 until a.length()) { val o = a.getJSONObject(i); val s = History.song(o); val p = o.str("path"); likes[p.ifEmpty { s.id }] = Like(s, p) } }
    }

    fun likedSongs(): List<Song> = state.folders.firstOrNull { it.id == LIKED }?.songs ?: emptyList()

    private fun likeHere(s: Song) {
        val p = if (s.source == Source.PHONE) paths[s.id] ?: "" else ""; val k = p.ifEmpty { s.id }
        if (likes.remove(k) == null) likes[k] = Like(s, p)
        val a = org.json.JSONArray(); for (l in likes.values) a.put(History.json(l.song).put("path", l.path))
        later { store.write("likes.json", a.toString()) }
        show()
        if (s.id == phone.song?.id) { PlayerService.liked(phone.liked); PlayerWidget.update(app, this) }
    }

    fun likePhone() { phone.song?.let(::likeHere) }
    override fun like() { if (onPc) pc.like() else likePhone() }
    override fun likeSong(song: Song) { if (song.source == Source.PC) pc.like(song) else likeHere(song) }

    // ------------------------------------------------------------ playing

    /** Work that writes files, one after the other. */
    private val writer = Dispatchers.IO.limitedParallelism(1)
    fun later(work: () -> Unit) { scope.launch(writer) { work() } }

    private fun guests(songs: List<Song>) { for (s in songs) guest(s) }
    fun guest(s: Song) { if (s.source != Source.PHONE) guests[s.id] = s }

    override fun toggle() { if (onPc) pc.toggle() else player.toggle() }
    override fun next() { if (onPc) pc.next() else player.next() }
    override fun prev() { if (onPc) pc.prev() else player.prev() }
    override fun seek(ms: Long) { if (onPc) pc.seek(ms) else player.seek(ms) }
    override fun shuffle() { if (onPc) pc.shuffle() else player.shuffle() }
    override fun repeat() { if (onPc) pc.repeat() else player.repeat() }
    override fun volume(v: Int) { if (onPc) pc.volume(v) else player.volume(v) }
    override fun mute() { if (onPc) pc.mute() else player.mute() }
    override fun sleep(minutes: Int) { if (onPc) pc.sleep(minutes) else player.sleep(minutes) }
    override fun loopMark() {
        if (onPc) pc.loopMark() else player.loopMark()
        // Most designs only have a small sign for it, so it says what comes next.
        val n = state.now; if (n.loopA >= 0 && n.loopB < 0) toast("Repeats from ${clock(n.loopA)}. Press again where it should end")
    }
    override fun sound(s: Sound) { if (onPc) pc.sound(s) else soundHere(s) }
    fun soundHere(s: Sound) { player.sound(s); saveSoon() }

    override fun play(songs: List<Song>, at: Int, shuffle: Boolean) {
        val s = songs.getOrNull(at) ?: return
        if (onPc && s.source == Source.PC) { pc.play(songs, at, shuffle); return }
        if (onPc && s.source == Source.YOUTUBE && pc.playYoutube(s)) return
        playHere(songs, at, shuffle)
    }

    /** Plays on this phone, wherever the songs come from. */
    fun playHere(songs: List<Song>, at: Int, shuffle: Boolean, fromMs: Long = -1) {
        guests(songs)
        if (onPc) use(Device.PHONE)
        player.play(songs, at, shuffle, fromMs)
    }
    override fun playFolder(folder: Folder, shuffle: Boolean) {
        val list = state.songsOf(folder)
        if (onPc && folder.source == Source.PC) pc.playFolder(folder, shuffle) else if (list.isNotEmpty()) play(list, if (shuffle) list.indices.random() else 0, shuffle)
    }
    override fun playHere(song: Song, list: List<Song>) = playHere(list, list.indexOf(song).coerceAtLeast(0), false)

    override fun playNext(song: Song) { if (onPc && song.source == Source.PC) pc.playNext(song) else { guests(listOf(song)); player.playNext(song) }; toast("${song.title} plays next") }
    override fun enqueue(song: Song) { if (onPc && song.source == Source.PC) pc.enqueue(song) else { guests(listOf(song)); player.enqueue(song) }; toast("${song.title} was added") }
    override fun playAt(index: Int) { if (onPc) pc.playAt(index) else player.playAt(index) }
    override fun removeAt(index: Int) { if (onPc) pc.removeAt(index) else player.removeAt(index) }
    override fun openFolder(folder: Folder) { if (folder.source == Source.PC) pc.openFolder(folder) }

    /** Episodes go on where they were left. */
    fun placeIn(s: Song): Long = if (s.source == Source.PODCAST) podcasts.placeIn(s.id) else 0
    fun extFilters(): Collection<String> = ext.filters

    // ------------------------------------------------------------ what the phone's player reports

    private var queueSaved: List<Song>? = null
    private var restMs = 0L
    private var counted = false

    fun phoneChanged(playingChanged: Boolean) {
        if (queueSaved !== phone.queue && first.isCompleted) { queueSaved = phone.queue; saveQueue() }
        if (playingChanged) {
            if (!phone.playing) { keepPlace(); saveHistory() }
            ext.playingChanged()
        }
        if (playingChanged || widgetOf != phone.song) { widgetOf = phone.song; PlayerWidget.update(app, this) }
        if (phone.shuffle != shuffleSaved || phone.repeat != repeatSaved) { shuffleSaved = phone.shuffle; repeatSaved = phone.repeat; if (first.isCompleted) saveQueue() }
    }
    private var widgetOf: Song? = null
    private var shuffleSaved = false
    private var repeatSaved = Repeat.OFF

    fun songChanged(s: Song?) {
        restMs = 0; counted = false
        phone.liked = s != null && state.isLiked(s)
        PlayerService.liked(phone.liked)
        finder.look(s)
        if (first.isCompleted) { saveQueue(); stats() }
        ext.songChanged(s)
    }

    fun songAgain() { restMs = 0; counted = false }
    fun wordsInFile(l: Lyrics) = finder.inFile(l)

    private var ticks = 0
    fun heard(s: Song, ms: Long, at: Long) {
        restMs += ms
        val counts = !counted && (restMs >= 240_000 || phone.lengthMs in 1..restMs * 2); if (counts) counted = true
        history.add(s, ms, LocalDate.now().toEpochDay(), counts)
        if (s.source == Source.PODCAST) podcasts.heard(s.id, at, phone.lengthMs)
        ticks++
        if (ticks % 10 == 0) keepPlace()
        if (counts || ticks % 30 == 0) stats()
        if (counts || ticks % 60 == 0) saveHistory()
    }

    private fun stats() { scope.launch { state.stats = withContext(Dispatchers.Default) { history.sum(LocalDate.now().toEpochDay()).let { Stats(it.totalMs, it.weekMs, it.plays, it.streak, it.days, it.top.map { (s, n) -> known(s) to n }, it.artists) } } } }
    private fun saveHistory() { later { store.write("history.json", history.write()) } }
    private fun keepPlace() { phone.song?.let { store.place(it.id, phone.position(state.clock())) } }

    private val writeQueue = Runnable {
        val q = phone.queue; val at = phone.queueAt
        val s = if (q.isEmpty() || at !in q.indices) null else Store.Queue(q, at, phone.position(state.clock()), phone.repeat)
        later { store.queue(s) }
    }
    private fun saveQueue() { main.removeCallbacks(writeQueue); main.postDelayed(writeQueue, 800) }
    private val writeSound = Runnable { store.sound(phone.sound) }
    private fun saveSoon() { main.removeCallbacks(writeSound); main.postDelayed(writeSound, 600) }

    fun lastQueue(): Store.Queue? = if (phone.queue.isNotEmpty() && phone.queueAt in phone.queue.indices) Store.Queue(phone.queue, phone.queueAt, phone.position(state.clock()), phone.repeat) else store.queue()

    // ------------------------------------------------------------ the service that keeps it playing

    private var controller: ListenableFuture<MediaController>? = null
    private val letGo = Runnable { if (!visible) releaseService() }

    /** Starts the service around the player; it stays by itself while music plays. */
    fun wakeService() {
        if (controller == null) controller = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlayerService::class.java))).buildAsync()
        main.removeCallbacks(letGo); if (!visible) main.postDelayed(letGo, 15_000)
    }
    private fun releaseService() { controller?.let { MediaController.releaseFuture(it) }; controller = null }

    fun seen(on: Boolean) {
        visible = on
        if (on) { wakeService(); if (library.allowed() == state.needsMusic) scan(); pc.wake(); wallpaper(); ext.wake() }
        else { releaseService(); keepPlace(); saveHistory(); pc.rest(); ext.save() }
        listen()
    }

    /** The ear costs power, so it is only open while something moves with the music. */
    fun listen() { player.ear.listening = visible && state.moving != "off" || streaming.running }

    /** Called for every picture the screen draws. */
    fun move() { if (state.moving != "off") { if (onPc) pc.move() else player.move() } }

    // ------------------------------------------------------------ phone and PC

    override fun use(device: Device) {
        if (device == Device.PC && !state.link.known) { state.go("link"); return }
        if (state.device == device) return
        state.device = device; store.set("device", if (device == Device.PC) "pc" else "phone")
        // Pages of one device's folders mean nothing on the other.
        state.pages.removeAll { it.startsWith("folder:") || it == "outputs" }
        if (device == Device.PC) pc.wake()
        PlayerWidget.update(app, this)
    }

    override fun handOff() { if (onPc) pc.toPhone() else pc.toPc() }
    override fun findPcs() = pc.search()
    override fun connect(pc: Link.Found) = this.pc.connect(pc)
    override fun connectTo(address: String) = pc.connectTo(address)
    override fun code(code: String) = pc.code(code)
    override fun forgetPc() { if (onPc) use(Device.PHONE); pc.forget() }
    override fun output(id: String) = pc.output(id)
    override fun pcSearch(query: String) = pc.find(query)

    // ------------------------------------------------------------ looks

    /** A design that somebody made can bring the app down each time it is drawn. After that, Pixel is back at the next start. */
    private fun guard() {
        store.s("broken").takeIf { it.isNotEmpty() }?.let { store.set("broken", ""); main.post { toast("tntron stopped while $it was on, so here is Pixel") } }
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            state.design?.takeIf { t === Looper.getMainLooper().thread && !it.extension.startsWith("tntron.") }?.let { d ->
                store.prefs.edit().putString("design", "pixel").putString("broken", d.label).commit()
            }
            before?.uncaughtException(t, e)
        }
    }

    override fun design(slug: String) {
        val d = state.designs.firstOrNull { it.slug == slug } ?: return
        val page = state.page
        state.design = d; store.set("design", slug); state.at.clear()
        // The settings page the finger is on stays open in the new design.
        if (state.pages.isEmpty() && state.layout?.home != page) state.pages.add(page)
        PlayerWidget.update(app, this)
    }
    override fun colours(what: String) { state.colours = what; store.set("colours", what); PlayerWidget.update(app, this) }
    override fun mode(mode: String) { state.mode = mode; store.set("mode", mode); PlayerWidget.update(app, this) }
    override fun moving(how: String) { state.moving = how; store.set("moving", how); if (how == "off") { phone.bands = FloatArray(16); phone.beat = 0f; state.pc.bands = FloatArray(16); state.pc.beat = 0f }; listen() }

    /** The built-in themes, those from files and those from extensions. */
    fun themes() {
        val own = store.all("themes").mapNotNull { runCatching { Tnt.theme(org.json.JSONObject(it)) }.getOrNull() }.sortedBy { it.label.lowercase() }
        state.themes = Themes.builtin + own + ext.themes
    }

    override fun importFile() { window?.pickFile() }
    override fun licences() = org.json.JSONObject(app.assets.open("licences.json").bufferedReader().use { it.readText() })
    override fun addWidget() {
        val m = android.appwidget.AppWidgetManager.getInstance(app)
        val asked = m.isRequestPinAppWidgetSupported && try { m.requestPinAppWidget(android.content.ComponentName(app, com.arcioth.tntron.widget.PlayerWidget::class.java), null, null) } catch (e: IllegalStateException) { false }
        if (!asked) toast("Press and hold an empty place on your home screen, then look for tntron under Widgets")
    }

    /** A theme, an extension or a whole backup from the PC. */
    fun imported(name: String, data: ByteArray) {
        val t = try { Tnt.read(name, data) } catch (e: Exception) { toast(e.message ?: "tntron cannot read this file"); return }
        scope.launch { try { take(t) } catch (e: IllegalArgumentException) { toast(e.message ?: "tntron cannot use this file") } }
    }

    private suspend fun take(t: Tnt.Content) {
        val new = t.extensions.filter { ext.install(it) }
        t.theme?.let { th -> store.set("themes", store.all("themes").filterTo(HashSet()) { runCatching { Tnt.theme(org.json.JSONObject(it))?.slug != th.slug }.getOrDefault(false) } + Tnt.write(th).toString()); themes() }
        val on = state.themes.firstOrNull { it.slug == t.slug }?.also { colours("theme:" + it.slug) }
        // What does more than bring looks waits for its switch, next to what it can do.
        val waiting = new.map { org.json.JSONObject(it.manifest).str("id") }.mapNotNull { id -> state.extensions.firstOrNull { it.id == id && !it.on } }
        if (waiting.size == 1) state.go("extset:" + waiting[0].id) else if (waiting.isNotEmpty()) state.go("extensions")
        toast(when { new.size == 1 -> "${new[0].name} was added"; new.isNotEmpty() -> "${new.size} extensions were added"; on != null -> "${on.label} is on"; else -> "Everything in this file is already here" })
    }

    // ------------------------------------------------------------ words

    override fun lyricsMode(on: Boolean) { state.showLyrics = on; store.set("show_lyrics", on) }
    override fun lyricsOnline(on: Boolean) { state.lyricsOnline = on; store.set("lyrics_online", on); if (on && phone.lyrics == null) finder.look(phone.song) }
    override fun lyricsLang(code: String) { state.lyricsLang = code; store.set("lyrics_lang", code); if (onPc) pc.translate(code); finder.translate() }
    override fun findLyrics() { if (onPc) toast("The PC looks for its own lyrics") else { toast("Looking for the words"); finder.look(phone.song, true) } }
    override fun lyricsFolder() { window?.pickFolder() }
    /** Since Android 11 an app sees other files than music only in folders that were opened for it. */
    private fun lyricsFiles() { state.lyricsFolder = if (Build.VERSION.SDK_INT < 30) 0 else if (store.all("trees").isEmpty()) 1 else 2 }
    override fun allowBluetooth() { window?.askBluetooth() }
    fun folderOpened(tree: Uri) {
        app.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        store.set("trees", store.all("trees") + tree.toString()); lyricsFiles(); finder.look(phone.song)
        toast("Lyrics files next to your songs are used from now on")
    }

    // ------------------------------------------------------------ everything else

    override fun extension(id: String, on: Boolean) = ext.enable(id, on)
    override fun extAction(ext: String, action: String, value: Any?) = this.ext.action(ext, action, value)
    override fun removeExtension(id: String) { state.pages.remove("extset:$id"); ext.remove(id) }
    override fun youtubeSearch(query: String) = videos.search(query)
    override fun youtubeDownload(song: Song) = videos.save(song)
    override fun podcastSearch(query: String) = podcasts.search(query)
    override fun podcastOpen(feed: String) = podcasts.open(feed)
    override fun podcastFollow(p: Podcast, on: Boolean) = podcasts.follow(p, on)
    override fun podcastPlay(p: Podcast, e: Episode) = podcasts.play(p, e)
    override fun podcastSave(p: Podcast, e: Episode) = podcasts.keep(e)
    override fun stream(s: StreamState) = streaming.change(s)
    override fun streamStart() { streaming.problem()?.let { toast(it) } ?: window?.askCapture() }
    override fun streamStop() = streaming.stop()
    override fun open(url: String) { try { app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: android.content.ActivityNotFoundException) { toast("No app on this phone opens web pages") } }

    fun toast(text: String) { state.toast = text }

    companion object {
        const val LIKED = "liked"
        @Volatile private var it: Hub? = null

        /** The one hub. It is made on the main thread, also when somebody else asks first. */
        fun get(c: Context): Hub = it ?: if (Looper.myLooper() == Looper.getMainLooper()) make(c) else runBlocking(Dispatchers.Main) { make(c) }
        private fun make(c: Context): Hub = it ?: Hub(c.applicationContext as Application).also { h -> it = h; h.start() }
    }
}
