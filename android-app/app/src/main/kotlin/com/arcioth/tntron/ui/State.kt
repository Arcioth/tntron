package com.arcioth.tntron.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.arcioth.tntron.core.*

/** Art for a song: the picture, its pixel version and its colours. */
@Stable
class Cover(val key: String, val art: ImageBitmap?, val pixels: IntArray, val tint: Tint, val drawn: ImageBitmap)

/** Finds the art for songs, away from the screen's thread. */
interface Covers {
    fun ready(song: Song, big: Boolean): Cover?
    suspend fun load(song: Song, big: Boolean): Cover?
    object None : Covers {
        override fun ready(song: Song, big: Boolean): Cover? = null
        override suspend fun load(song: Song, big: Boolean): Cover? = null
    }
}

/** What one player is doing: the phone's own, or the one on the PC. */
@Stable
class Now {
    var song by mutableStateOf<Song?>(null)
    var playing by mutableStateOf(false)
    /** The song was at [atMs] when the clock said [stamp]; it has moved on since if it is playing. */
    var atMs by mutableStateOf(0L)
    var stamp by mutableStateOf(0L)
    var lengthMs by mutableStateOf(0L)
    var liked by mutableStateOf(false)
    var shuffle by mutableStateOf(false)
    var repeat by mutableStateOf(Repeat.OFF)
    var volume by mutableStateOf(100)
    var muted by mutableStateOf(false)
    var sound by mutableStateOf(Sound())
    var lyrics by mutableStateOf<Lyrics?>(null)
    /** Lines around the current one, from a PC that does not send the whole text. */
    var window by mutableStateOf<List<String>>(emptyList())
    var windowAt by mutableStateOf(0)
    var sleepUntil by mutableStateOf(0L)
    /** Loop a part of the song: from A to B, in milliseconds, -1 while unset. */
    var loopA by mutableStateOf(-1L)
    var loopB by mutableStateOf(-1L)
    var queue by mutableStateOf<List<Song>>(emptyList())
    var queueAt by mutableStateOf(-1)
    /** Lines of the queue that can be taken out; null when all can. */
    var loose by mutableStateOf<Set<Int>?>(null)
    var bpm by mutableStateOf(0)
    /** 16 loudness bands (0..1) and the beat, for everything that moves with the music. */
    var bands by mutableStateOf(FloatArray(16))
    var beat by mutableStateOf(0f)
    var error by mutableStateOf("")

    fun position(now: Long): Long {
        val p = if (playing) atMs + ((now - stamp) * sound.speed).toLong() else atMs
        return p.coerceIn(0, lengthMs.coerceAtLeast(0))
    }
    fun share(now: Long): Float = if (lengthMs > 0) position(now) / lengthMs.toFloat() else 0f
}

/** The link to the PC. */
@Stable
class Link {
    var name by mutableStateOf("")
    /** Something to call the PC before it has told us its name. */
    val label: String get() = name.ifEmpty { "Desktop PC" }
    var connected by mutableStateOf(false)
    var known by mutableStateOf(false)
    var via by mutableStateOf("")          // Bluetooth, Wi-Fi or USB
    var message by mutableStateOf("")
    var searching by mutableStateOf(false)
    /** PCs that answered on the Wi-Fi. */
    var found by mutableStateOf<List<Found>>(emptyList())
    var paired by mutableStateOf<List<Paired>>(emptyList())
    /** Set while the PC waits for the code on its screen. */
    var askCode by mutableStateOf<Found?>(null)
    var codeError by mutableStateOf("")
    /** The phone has not been allowed to use Bluetooth yet. */
    var askBluetooth by mutableStateOf(false)
    var theme by mutableStateOf<Theme?>(null)
    var outputs by mutableStateOf<List<Output>>(emptyList())
    var folders by mutableStateOf<List<Folder>>(emptyList())
    /** Songs can come from the PC over Wi-Fi or USB, not over Bluetooth. */
    var canStream by mutableStateOf(false)
    /** Paths of the PC's favourites that are known so far. */
    var liked by mutableStateOf<Set<String>>(emptySet())
    /** Songs the PC found for a search. */
    var search by mutableStateOf(SearchState())

    data class Found(val name: String, val host: String, val port: Int, val needsCode: Boolean)
    data class Paired(val name: String, val address: String)
    data class Output(val id: String, val name: String, val active: Boolean)
}

data class SearchState(val query: String = "", val busy: Boolean = false, val songs: List<Song> = emptyList(), val error: String = "")

/** Everything the screens show. The app fills it; the screens only read it and call [Actions]. */
@Stable
/** Says that something bright or dark lies behind the bottom of the screen, where the design has no plain ground. */
class Low(val bright: Boolean)

class AppState {
    /** Milliseconds that only ever go up; every position is worked out from it. */
    var clock: () -> Long = { System.nanoTime() / 1_000_000 }
    var covers: Covers = Covers.None
    val phone = Now()
    val pc = Now()
    val link = Link()
    var device by mutableStateOf(Device.PHONE)
    val now: Now get() = if (device == Device.PC) pc else phone

    /** A large screen, whichever way it is held. */
    var tablet by mutableStateOf(false)
    /** There is room for the tablet side of a design. */
    var wide by mutableStateOf(false)
    var low by mutableStateOf<Low?>(null)
    var folders by mutableStateOf<List<Folder>>(emptyList())
    var songs by mutableStateOf<List<Song>>(emptyList())
    var liked by mutableStateOf<Set<String>>(emptySet())
    /** The phone has not been allowed to read its music yet. */
    var needsMusic by mutableStateOf(false)
    var scanning by mutableStateOf(false)
    /** Songs of the PC folder that is open. */
    var pcSongs by mutableStateOf<Map<String, List<Song>>>(emptyMap())

    var designs by mutableStateOf<List<Design>>(emptyList())
    var design by mutableStateOf<Design?>(null)
    /** `theme:<slug>`, `cover` or `wallpaper`. */
    var colours by mutableStateOf("theme:openify")
    /** For colours that have a light side: `system`, `light` or `dark`. */
    var mode by mutableStateOf("system")
    var themes by mutableStateOf(Themes.builtin)
    var wallpaper by mutableStateOf<Tint?>(null)
    var canWallpaper by mutableStateOf(false)
    var showLyrics by mutableStateOf(false)
    /** `off`, `soft` or `full`. */
    var moving by mutableStateOf("full")
    var toast by mutableStateOf("")

    /** Open pages, the visible one last. */
    val pages = mutableStateListOf<String>()
    /** What is pulled up from the bottom: `device`, `sleep`, `song`. */
    var sheet by mutableStateOf("")
    var sheetSong by mutableStateOf<Song?>(null)
    /** Which entry the wheels and dials point at, by page. */
    val at = mutableStateMapOf<String, Int>()

    val layout: Layout? get() = design?.let { if (wide) it.tablet else it.phone }
    val page: String get() = pages.lastOrNull() ?: layout?.home ?: "now"
    /** The music of the device that is being controlled. */
    val library: List<Folder> get() = if (device == Device.PC) link.folders else folders
    fun songsOf(f: Folder): List<Song> = if (f.source == Source.PC) pcSongs[f.id] ?: f.songs else f.songs
    /** The song that lends a folder its picture. */
    fun face(f: Folder): Song? = songsOf(f).firstOrNull() ?: f.face
    fun isLiked(s: Song): Boolean = s.id in if (s.source == Source.PC) link.liked else liked

    fun go(id: String) {
        sheet = ""
        if (layout?.page(id) != null && layout?.page(id)?.nav == true) pages.clear()
        if (pages.lastOrNull() != id) { pages.remove(id); pages.add(id) }
    }

    /** False when there is nothing left to go back to. */
    fun back(): Boolean {
        if (sheet.isNotEmpty()) { sheet = ""; return true }
        if (pages.size > 1) { pages.removeAt(pages.size - 1); return true }
        val home = layout?.home ?: return false
        if (page == home) return false
        pages.clear(); pages.add(home)
        return true
    }

    var extensions by mutableStateOf<List<ExtCard>>(emptyList())
    var extTabs by mutableStateOf<List<ExtPanel>>(emptyList())
    var extSettings by mutableStateOf<List<ExtPanel>>(emptyList())
    var extBadges by mutableStateOf<List<ExtBadge>>(emptyList())
    /** Extensions whose design cannot be drawn, and why. */
    var wrongDesigns by mutableStateOf<Map<String, String>>(emptyMap())

    var youtube by mutableStateOf(SearchState())
    var podcasts by mutableStateOf<List<Podcast>>(emptyList())
    var podcastSearch by mutableStateOf(PodcastSearch())
    var downloads by mutableStateOf<Map<String, Int>>(emptyMap())
    var stats by mutableStateOf(Stats())
    var stream by mutableStateOf(StreamState())
    var musicFolders by mutableStateOf<List<MusicFolder>>(emptyList())
    var lyricsOnline by mutableStateOf(true)
    var lyricsLang by mutableStateOf("")
    /** Newer Android versions only show .lrc files in folders the person has opened: 0 no need, 1 not yet, 2 done. */
    var lyricsFolder by mutableStateOf(0)
    var version by mutableStateOf("")
}

data class ExtCard(val id: String, val name: String, val about: String, val version: String, val author: String, val on: Boolean, val needs: List<String>, val error: String, val pcOnly: Boolean,
    /** Came from a file, so it can be taken out again. */
    val own: Boolean = false,
    /** Only brings designs or colours. */
    val looks: Boolean = false,
    /** What it is allowed to do, in the PC's words. */
    val can: List<String> = emptyList(),
)
class ExtPanel(val ext: String, val id: String, val title: String, val icon: String, val widgets: List<Block>)
data class ExtBadge(val ext: String, val text: String, val icon: String, val action: String, val accent: Boolean = false)
data class MusicFolder(val id: String, val name: String, val count: Int, val on: Boolean)

data class Episode(val id: String, val title: String, val url: String, val date: String, val durationMs: Long, val about: String = "", val playedMs: Long = 0, val done: Boolean = false, val saved: Boolean = false, val at: Long = 0)
data class Podcast(val feed: String, val title: String, val by: String = "", val art: String = "", val episodes: List<Episode> = emptyList(), val following: Boolean = false)
data class PodcastSearch(val query: String = "", val busy: Boolean = false, val found: List<Podcast> = emptyList(), val error: String = "")

/** What was heard on this phone. [days] counts minutes for the last 7 days, oldest first. */
data class Stats(val totalMs: Long = 0, val weekMs: Long = 0, val plays: Int = 0, val streak: Int = 0, val days: List<Int> = List(7) { 0 }, val top: List<Pair<Song, Int>> = emptyList(), val artists: List<Pair<String, Long>> = emptyList())

data class StreamState(
    val state: String = "off", val message: String = "", val music: String = "", val kbps: Int = 0, val fps: Int = 0,
    val youtube: Boolean = true, val key: String = "", val server: String = "", val height: Int = 720, val fps60: Boolean = false, val portrait: Boolean = true, val bitrate: Int = 4000,
    val hostMusic: Boolean = true, val musicVolume: Int = 100, val deviceAudio: Int = 0, val card: Boolean = true, val lyrics: Boolean = true, val spectrum: Boolean = true, val glow: Boolean = false, val top: Boolean = false,
) {
    val live: Boolean get() = state == "live"
    val busy: Boolean get() = state != "off" && state != "failed"
}

/** Everything the screens can ask for. */
interface Actions {
    fun toggle() {}
    fun next() {}
    fun prev() {}
    fun seek(ms: Long) {}
    fun like() {}
    fun shuffle() {}
    fun repeat() {}
    fun volume(v: Int) {}
    fun mute() {}
    fun sound(s: Sound) {}
    /** Minutes, or 0 to turn it off. */
    fun sleep(minutes: Int) {}
    fun loopMark() {}
    fun play(songs: List<Song>, at: Int, shuffle: Boolean = false) {}
    /** Works before the songs of a PC folder are known. */
    fun playFolder(folder: Folder, shuffle: Boolean = false) {}
    fun playNext(song: Song) {}
    fun enqueue(song: Song) {}
    fun playAt(index: Int) {}
    fun removeAt(index: Int) {}
    fun likeSong(song: Song) {}
    fun openFolder(folder: Folder) {}
    fun allowMusic() {}
    fun rescan() {}
    fun folderShown(id: String, on: Boolean) {}

    fun use(device: Device) {}
    /** Continue on the other device at the same second. */
    fun handOff() {}
    fun findPcs() {}
    fun connect(pc: Link.Found) {}
    /** An address in the network, or the address of a Bluetooth device. */
    fun connectTo(address: String) {}
    fun code(code: String) {}
    fun forgetPc() {}
    fun output(id: String) {}
    fun playHere(song: Song, list: List<Song>) {}
    /** Looks through everything on the PC, opened or not. */
    fun pcSearch(query: String) {}

    fun design(slug: String) {}
    fun colours(what: String) {}
    fun mode(mode: String) {}
    fun moving(how: String) {}
    fun importFile() {}
    fun addWidget() {}
    fun licences(): org.json.JSONObject = org.json.JSONObject()
    fun lyricsMode(on: Boolean) {}
    fun lyricsOnline(on: Boolean) {}
    fun lyricsLang(code: String) {}
    fun findLyrics() {}
    /** Lets the person open a folder, so that .lrc files in it can be read. */
    fun lyricsFolder() {}
    fun allowBluetooth() {}

    fun extension(id: String, on: Boolean) {}
    fun extAction(ext: String, action: String, value: Any?) {}
    fun removeExtension(id: String) {}
    fun youtubeSearch(query: String) {}
    fun youtubeDownload(song: Song) {}
    fun podcastSearch(query: String) {}
    fun podcastOpen(feed: String) {}
    fun podcastFollow(p: Podcast, on: Boolean) {}
    fun podcastPlay(p: Podcast, e: Episode) {}
    fun podcastSave(p: Podcast, e: Episode) {}
    fun stream(s: StreamState) {}
    fun streamStart() {}
    fun streamStop() {}
    fun open(url: String) {}
}
