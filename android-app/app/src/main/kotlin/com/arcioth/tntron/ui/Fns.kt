package com.arcioth.tntron.ui

import androidx.compose.runtime.Composable
import com.arcioth.tntron.core.Device
import com.arcioth.tntron.core.Repeat
import com.arcioth.tntron.core.Themes
import com.arcioth.tntron.core.clock

/**
 * What a key does, whatever it looks like. Designs name these in their `keys`, `buttons`, `chips` and `nav`.
 * [label] stands on a key, [title] in a list next to the [note], and [name] is what a screen reader says.
 */
class Fn(val icon: String, val label: String, val on: Boolean = false, val hot: Boolean = false, val note: String = "", val name: String = label, val title: String = label, val run: () -> Unit)

fun deviceIcon(a: AppState) = if (a.device == Device.PC) "pc" else if (a.tablet) "tablet" else "phone"
fun deviceName(a: AppState) = if (a.device == Device.PC) a.link.label else if (a.tablet) "This tablet" else "This phone"
fun phoneName(a: AppState) = if (a.tablet) "This tablet" else "This phone"
fun themeName(a: AppState): String = when (a.colours) { "cover" -> "From the cover"; "wallpaper" -> "From the wallpaper"; else -> a.themes.firstOrNull { "theme:" + it.slug == a.colours }?.label ?: Themes.openify.label }
fun sleepText(a: AppState): String { val u = a.now.sleepUntil; return if (u <= 0) "Off" else "${((u - a.clock()) / 60_000 + 1).coerceAtLeast(1)} min" }
/** The part of the song that is being repeated, while there is one. */
fun loopText(a: AppState): String { val n = a.now; return if (n.loopA < 0) "" else clock(n.loopA) + " to " + if (n.loopB < 0) "..." else clock(n.loopB) }

@Composable
fun fn(id: String): Fn? = fn(id, app, acts)

fun fn(id: String, a: AppState, x: Actions): Fn? {
    val n = a.now
    val pc = a.device == Device.PC
    return when (id) {
        "play" -> Fn(if (n.playing) "pause" else "play", "", name = if (n.playing) "Pause" else "Play") { x.toggle() }
        "prev" -> Fn("prev", "", name = "Previous song") { x.prev() }
        "next" -> Fn("next", "", name = "Next song") { x.next() }
        "like" -> Fn(if (n.liked) "star" else "star0", "Like", n.liked) { x.like() }
        "shuffle" -> Fn("shuffle", "Mix", n.shuffle, name = "Shuffle") { x.shuffle() }
        "repeat" -> Fn("repeat", if (n.repeat == Repeat.ONE) "This song" else "Repeat", n.repeat != Repeat.OFF, note = when (n.repeat) { Repeat.OFF -> "Off"; Repeat.ALL -> "The whole list"; Repeat.ONE -> "This song" }, title = "Repeat") { x.repeat() }
        "lyrics" -> Fn("lyrics", "Lyrics", a.showLyrics) { x.lyricsMode(!a.showLyrics) }
        "device" -> Fn(deviceIcon(a), if (pc) "PC" else if (a.tablet) "Tablet" else "Phone", hot = pc, name = "Where it plays: ${deviceName(a)}") { a.sheet = "device" }
        "sleep" -> Fn("timer", if (n.sleepUntil > 0) sleepText(a) else "Sleep", n.sleepUntil > 0, note = sleepText(a), name = "Sleep timer") { a.sheet = "sleep" }
        "loop" -> Fn("loop", if (n.loopA >= 0 && n.loopB < 0) "Set B" else "A-B", n.loopA >= 0, note = loopText(a).ifEmpty { "Off" }, name = "Repeat a part", title = "Repeat a part") { x.loopMark() }
        "queue" -> Fn("queue", "Next up") { a.go("queue") }
        "search" -> Fn("search", "Search") { a.go("search") }
        "sound" -> Fn("sliders", "Sound", note = n.sound.preset) { a.go("sound") }
        "folders", "library" -> Fn("folder", "Folders") { a.go("lib") }
        "setup", "settings" -> Fn("gear", "Setup") { a.go("set") }
        "close" -> Fn("down", "Close", name = "Back to the library") { if (!a.back()) a.go(a.layout?.pages?.firstOrNull { it.nav }?.id ?: "lib") }
        "volume" -> Fn("volume", "Volume", note = "${n.volume}") { a.sheet = "device" }
        "mute" -> Fn("volume", "Mute", n.muted) { x.mute() }
        "outputs" -> Fn("volume", "Outputs", note = a.link.outputs.firstOrNull { it.active }?.name ?: "The PC's speakers") { a.go("outputs") }
        "link" -> Fn("pc", "Linked PC", note = if (a.link.connected) "${a.link.label}, ${a.link.via}" else if (a.link.known) "Not reachable" else "None yet") { a.go("link") }
        "handoff" -> Fn("swap", "Hand-off", note = if (pc) "PC to phone" else "Phone to PC", name = if (pc) "Continue on this phone" else "Continue on the PC") { x.handOff() }
        "youtube" -> Fn("youtube", "YouTube", note = "Search and play") { a.go("youtube") }
        "podcasts" -> Fn("podcast", "Podcasts", note = a.podcasts.count { it.following }.let { if (it == 0) "Find one" else if (it == 1) "1 show" else "$it shows" }) { a.go("podcasts") }
        "stats" -> Fn("stats", "Stats", note = "What you heard") { a.go("stats") }
        "stream" -> Fn("cast", "Stream", a.stream.busy, note = if (a.stream.live) "Live now" else "Your screen") { a.go("stream") }
        "extensions" -> Fn("puzzle", "Extensions", note = "${a.extensions.count { it.on }} on") { a.go("extensions") }
        "design" -> Fn("grid", "Design", note = a.design?.label ?: "") { a.go("design") }
        "colours" -> Fn("palette", "Colours", note = themeName(a)) { a.go("colours") }
        "moving" -> Fn("fx", "Motion", note = when (a.moving) { "off" -> "Off"; "soft" -> "Calm"; else -> "With the beat" }) { x.moving(when (a.moving) { "full" -> "soft"; "soft" -> "off"; else -> "full" }) }
        "widget" -> Fn("tablet", "Widget", note = "Add to home screen") { x.addWidget() }
        "music" -> Fn("file", "Music folders", note = if (a.musicFolders.all { it.on }) "All of ${phoneName(a).lowercase()}" else "${a.musicFolders.count { it.on }} of ${a.musicFolders.size}") { a.go("music") }
        "words" -> Fn("lyrics", "Lyrics", note = if (a.lyricsOnline) "Files, then online" else "Only from files") { a.go("words") }
        "about" -> Fn("info", "About", note = a.version) { a.go("about") }
        else -> when {
            id.startsWith("page:") -> a.layout?.page(id.drop(5))?.let { p -> Fn(p.icon, p.label, a.page == p.id) { a.go(p.id) } }
            id.startsWith("ext:") -> a.extTabs.firstOrNull { "ext:${it.ext}/${it.id}" == id }?.let { p -> Fn(p.icon, p.title) { a.go(id) } }
            else -> a.layout?.page(id)?.let { p -> Fn(p.icon, p.label, a.page == p.id) { a.go(p.id) } }
        }
    }
}

/** Everything tntron can do besides playing: shown as keys. */
fun functions(a: AppState): List<String> = listOf("youtube", "podcasts", "handoff", "stream", "stats", "extensions") + a.extTabs.map { "ext:${it.ext}/${it.id}" }

/** Shown as a list below the functions. What the design has no key for is among them, so nothing gets out of reach. */
fun settings(a: AppState): List<String> =
    listOf("design", "colours", "moving") + listOf("search", "queue", "repeat", "loop").filter { a.layout?.offers(it) != true } + listOf("sleep", "widget", "music", "link", "words", "about")
