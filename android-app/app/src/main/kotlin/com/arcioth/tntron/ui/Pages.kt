package com.arcioth.tntron.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.arcioth.tntron.core.*
import kotlinx.coroutines.delay

/** A page that no design draws itself: a title, a list, and the song that plays. */
@Composable
fun Page(title: String, end: @Composable RowScope.() -> Unit = {}, list: LazyListScope.() -> Unit) {
    val a = app
    val e = LocalEdges.current
    Column(Modifier.fillMaxSize().padding(top = e.top)) {
        Head(title, if (a.pages.size > 1 || a.layout?.page(a.page) == null) { { if (!a.back()) a.go("now") } } else null, end = end)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 20.dp), content = list)
        if (a.now.song != null && !LocalAround.current.player) Mini(last = true) else Spacer(Modifier.height(e.bottom))
    }
}

@Composable
fun FunctionPage(id: String) {
    val a = app
    when {
        id.startsWith("folder:") -> FolderPage(id.drop(7))
        id.startsWith("podcast:") -> PodcastPage(id.drop(8))
        id.startsWith("ext:") -> a.extTabs.firstOrNull { "ext:${it.ext}/${it.id}" == id }?.let { ExtPage(it) } ?: Page("Extension") { item { Note("This extension is switched off.") } }
        id.startsWith("extset:") -> ExtSettings(id.drop(7))
        else -> when (id) {
            "search" -> SearchPage(); "queue" -> QueuePage(); "lyrics" -> LyricsPage(); "presets" -> PresetsPage(); "outputs" -> OutputsPage(); "link" -> LinkPage()
            "youtube" -> YoutubePage(); "podcasts" -> PodcastsPage(); "stats" -> StatsPage(); "stream" -> StreamPage(); "extensions" -> ExtensionsPage()
            "design" -> DesignPage(); "colours" -> ColoursPage(); "music" -> MusicPage(); "words" -> WordsPage(); "about" -> AboutPage(); "licences" -> LicencesPage()
            // For designs that leave one of these out.
            "lib" -> Page("Folders") { item { val l = rememberLists(Block("folders", org.json.JSONObject())); Column { l.short(this) } } }
            "sound" -> PresetsPage()
            "set" -> Page("Setup") { items(SETTINGS.size) { SettingLine(SETTINGS[it], it == 0, it == SETTINGS.lastIndex) } }
            else -> Page("Not here") { item { Note("This page is not part of this design.") } }
        }
    }
}

// ---------------------------------------------------------------- music

@Composable
private fun FolderPage(id: String) {
    val a = app; val x = acts
    val f = a.library.firstOrNull { it.id == id } ?: a.folders.firstOrNull { it.id == id } ?: a.link.folders.firstOrNull { it.id == id }
    if (f == null) { Page("Folder") { item { Note("This folder is not here any more.") } }; return }
    LaunchedEffect(id) { x.openFolder(f) }
    val list = a.songsOf(f)
    Page(f.name) {
        item { PlayKeys(f, songs(f.count) + list.sumOf { it.durationMs }.let { if (it > 0) ", " + length(it) else "" }) }
        if (list.isEmpty() && f.count > 0) item { Note("Getting the songs from ${a.link.label}.") }
        items(list.size, { list[it].id }) { k -> SongLine(list[k], list[k].id == a.now.song?.id, first = k == 0, last = k == list.lastIndex) { x.play(list, k) } }
    }
}

/** How long something is, in words. */
fun length(ms: Long): String { val m = ms / 60_000; return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min" }

private fun short(ms: Long): String = if (ms < 3_600_000) "${ms / 60_000} min" else "%.1f h".format(ms / 3_600_000f)

@Composable
private fun PlayKeys(f: Folder, note: String) {
    val x = acts
    Column(Modifier.padding(bottom = if (skin.family == "pixel") 3.dp else 14.dp), Arrangement.spacedBy(8.dp)) {
        Read(note, if (skin.family == "disc") 24f else 15f, Modifier.padding(horizontal = (skin.side + if (skin.grouped) 4 else 0).dp))
        Keys(2, 2) { k, w -> if (k == 0) Key("play", "Play", w, hot = true, height = 64f, enabled = f.count > 0) { x.playFolder(f) } else Key("shuffle", "Mix", w, height = 64f, enabled = f.count > 0) { x.playFolder(f, true) } }
    }
}

@Composable
private fun SearchPage() {
    val a = app; val x = acts
    var q by remember { mutableStateOf("") }
    val pc = a.device == Device.PC; val there = a.link.search
    val words = q.trim().lowercase().split(' ').filter { it.isNotEmpty() }
    // The PC looks for itself; it knows folders that were never opened here.
    LaunchedEffect(q, pc) { if (pc) { if (words.isNotEmpty()) delay(260); x.pcSearch(q) } }
    val here = remember(q, a.songs, pc) { if (pc || words.isEmpty()) emptyList() else a.songs.filter { s -> val t = "${s.title} ${s.artist} ${s.album}".lowercase(); words.all { it in t } }.sortedBy { s -> if (s.title.lowercase().startsWith(words[0])) 0 else 1 }.take(200) }
    val found = if (pc) (if (words.isEmpty()) emptyList() else there.songs) else here
    val folders = if (words.isEmpty()) emptyList() else a.library.filter { f -> words.all { it in f.name.lowercase() } }
    Page("Search") {
        item { Field(q, if (pc) "Song or artist on the PC" else "Song or artist") { q = it } }
        if (words.isEmpty()) item { Note(if (pc) "Finds songs on ${a.link.label} by title, artist or album." else "Finds songs by title, artist or album.") }
        if (folders.isNotEmpty()) { item { Label("Folders") }; items(folders.size) { k -> val f = folders[k]; Line(f.name, songs(f.count), cover = cover(a.face(f)), picture = true, first = k == 0, last = k == folders.lastIndex) { x.openFolder(f); a.go("folder:" + f.id) } } }
        if (found.isNotEmpty()) { item { Label("Songs") }; items(found.size) { k -> SongLine(found[k], found[k].id == a.now.song?.id, first = k == 0, last = k == found.lastIndex) { x.play(found, k) } } }
        if (words.isNotEmpty() && found.isEmpty() && folders.isEmpty()) item { Note(if (pc && there.busy) "Asking ${a.link.label}." else if (pc && there.error.isNotEmpty()) there.error else "Nothing here matches \"$q\".") }
        if (words.isNotEmpty()) item { Spacer(Modifier.height(16.dp)); Big("Search YouTube", icon = "youtube", quiet = true) { x.youtubeSearch(q); a.go("youtube") } }
    }
}

@Composable
private fun QueuePage() {
    val a = app; val x = acts; val n = a.now
    Page("Next up") {
        if (n.queue.isEmpty()) item { Note("Nothing is waiting. Hold a song in a list to play it next.") }
        items(n.queue.size) { k ->
            SongLine(n.queue[k], k == n.queueAt, first = k == 0, last = k == n.queue.lastIndex, end = { if (k != n.queueAt && n.loose?.contains(k) != false) IconKey("x", "Remove ${n.queue[k].title}", bare = true, size = 40f) { x.removeAt(k) } }) { x.playAt(k) }
        }
    }
}

@Composable
private fun LyricsPage() {
    val a = app; val x = acts; val n = a.now; val i = ink
    val l = n.lyrics
    val lines = l?.lines ?: n.window.map { LyricLine(0, it) }
    val t = ticking(4)
    val at = if (l != null) l.at(n.position(t.value) + 120) else if (n.window.isNotEmpty()) n.windowAt else -1
    val state = rememberLazyListState()
    LaunchedEffect(at) { if (at >= 0) state.animateScrollToItem((at - 2).coerceAtLeast(0)) }
    val e = LocalEdges.current
    val size = when (skin.family) { "pixel" -> 34f; "disc" -> 44f; "soft" -> 29f; else -> 24f }
    Column(Modifier.fillMaxSize().padding(top = e.top)) {
        Head(n.song?.title ?: "Lyrics", { a.back() }) { IconKey("gear", "Lyrics settings", bare = true) { a.go("words") } }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state, PaddingValues(start = (skin.side + 4).dp, end = skin.side.dp, bottom = 160.dp), verticalArrangement = Arrangement.spacedBy(if (skin.family == "soft") 16.dp else 12.dp)) {
            if (lines.isEmpty()) item { Column(Modifier.padding(end = 4.dp), Arrangement.spacedBy(12.dp)) { Read(if (n.song == null) "Nothing is playing." else "No words found for this song. Put an .lrc file with the same name next to it, or look online.", 16f, lines = 5); if (n.song != null) Row { Chip("Look again", icon = "refresh") { x.findLyrics() } } } }
            items(lines.size) { k ->
                val w = lines[k]
                val c = if (l?.synced == false) i.text else if (k == at) i.text else i.muted.copy(alpha = if (k < at) .5f else .8f)
                Column(Modifier.fillMaxWidth().then(if (l?.synced == true) Modifier.tap { x.seek(w.ms) } else Modifier)) {
                    Say(w.text.ifEmpty { "..." }, size, color = c, lines = 5, lh = 1.12f)
                    if (w.translated.isNotEmpty() && w.translated != w.text) Read(w.translated, size * .6f, Modifier.padding(top = 3.dp), c, lines = 4)
                }
            }
            if (l != null && l.from.isNotEmpty()) item { Read("Words from ${l.from}", 13f, Modifier.padding(top = 14.dp)) }
        }
        if (!LocalAround.current.player) Mini(last = true)
    }
}

@Composable
private fun PresetsPage() {
    val a = app; val x = acts; val n = a.now
    Page("Sound") {
        item { Presets(null) }
        item { Spacer(Modifier.height(16.dp)) }
        for (w in listOf("speed", "pitch", "spatial")) item { SoundSlider(w, Modifier.padding(vertical = 7.dp)) }
        item { Line("Pitch follows speed", "Like a record that spins faster", end = { Toggle(n.sound.linkPitch, "Pitch follows speed") { x.sound(n.sound.copy(linkPitch = it)) } }) }
        item { Label("Quick moods") }
        item { Chips { for ((name, v) in Sound.SPEEDS) Chip(name, on = n.sound.speed == v.first && n.sound.pitch == v.second) { x.sound(n.sound.copy(speed = v.first, pitch = v.second, linkPitch = false)) } } }
    }
}

// ---------------------------------------------------------------- the PC

@Composable
private fun OutputsPage() {
    val a = app; val x = acts; val o = a.link.outputs
    Page("Outputs") {
        item { Note("Where ${a.link.label} plays its sound.") }
        if (o.isEmpty()) item { Note(if (a.link.connected) "The PC has not named any outputs." else "The PC is not reachable right now.") }
        items(o.size) { k -> Line(o[k].name, if (o[k].active) "Playing here" else "", icon = "volume", on = o[k].active, first = k == 0, last = k == o.lastIndex) { x.output(o[k].id) } }
    }
}

@Composable
private fun LinkPage() {
    val a = app; val x = acts; val l = a.link
    var address by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { if (!l.connected) x.findPcs() }
    Page("Linked PC") {
        if (l.known) {
            item { Line(l.label, if (l.connected) "Linked over ${l.via}" else l.message.ifEmpty { "Not reachable right now" }, icon = "pc", on = l.connected) }
            item { Spacer(Modifier.height(10.dp)) }
            item { Keys(2, 2) { k, w -> if (k == 0) Key("swap", "Hand over", w, note = "Continue there", enabled = l.connected) { x.handOff() } else Key("trash", "Forget", w, note = "Link another PC") { x.forgetPc() } } }
        } else item { Note("Open tntron on your PC. It shows up here by itself when both are on the same Wi-Fi.") }
        item { Label("On your Wi-Fi") }
        if (l.found.isEmpty()) item { Note(if (l.searching) "Looking for PCs with tntron." else "No PC with tntron answered.") }
        items(l.found.size) { k -> val p = l.found[k]; Line(p.name.ifEmpty { "Desktop PC" }, if (p.needsCode) "Asks for a code the first time" else p.host, icon = "wifi", first = k == 0, last = k == l.found.lastIndex) { x.connect(p) } }
        item { Spacer(Modifier.height(10.dp)); Chips { Chip(if (l.searching) "Looking" else "Look again", icon = "refresh") { x.findPcs() } } }
        item { Label("By Bluetooth") }
        if (l.askBluetooth) item { Note("To link without Wi-Fi, tntron needs to be allowed to use Bluetooth."); Spacer(Modifier.height(6.dp)); Big("Allow Bluetooth", icon = "bt", quiet = true) { x.allowBluetooth() } }
        else if (l.paired.isEmpty()) item { Note("Pair the PC in your phone's Bluetooth settings first, then it is listed here.") }
        items(l.paired.size) { k -> val p = l.paired[k]; Line(p.name.ifEmpty { p.address }, "", icon = "bt", first = k == 0, last = k == l.paired.lastIndex) { x.connectTo(p.address) } }
        item { Label("By address") }
        item { Field(address, "192.168.1.20", icon = "globe", done = { if (address.isNotBlank()) x.connectTo(address.trim()) }) { address = it } }
        item { Note("Over a USB cable with debugging on, use 127.0.0.1.") }
        if (l.message.isNotEmpty() && !l.known) item { Note(l.message, color = ink.text) }
    }
}

// ---------------------------------------------------------------- online

@Composable
private fun YoutubePage() {
    val a = app; val x = acts; val y = a.youtube
    var q by remember { mutableStateOf(y.query) }
    LaunchedEffect(y.query) { if (y.query.isNotEmpty()) q = y.query }
    Page("YouTube") {
        item { Field(q, "Search YouTube", icon = "youtube", done = { if (q.isNotBlank()) x.youtubeSearch(q.trim()) }) { q = it } }
        if (y.busy) item { Note("Searching.") }
        if (y.error.isNotEmpty()) item { Note(y.error, color = ink.text) }
        if (y.songs.isEmpty() && !y.busy && y.error.isEmpty()) item { Note("Search for a song and play it here, or save its sound to this phone.") }
        items(y.songs.size, { y.songs[it].id }) { k ->
            val s = y.songs[k]; val d = a.downloads[s.id]
            SongLine(s, s.id == a.now.song?.id, first = k == 0, last = k == y.songs.lastIndex, note = if (d == null) listOf(s.artist, if (s.durationMs > 0) clock(s.durationMs) else "").filter { it.isNotEmpty() }.joinToString(", ") else if (d >= 100) "Saved on this phone" else "Saving, $d %",
                end = { if (d == null) IconKey("download", "Save ${s.title}", bare = true) { x.youtubeDownload(s) } else if (d >= 100) IconKey("check", "Saved", bare = true) {} }) { x.play(y.songs, k) }
        }
    }
}

@Composable
private fun PodcastsPage() {
    val a = app; val x = acts; val s = a.podcastSearch
    var q by remember { mutableStateOf(s.query) }
    val mine = a.podcasts.filter { it.following }
    Page("Podcasts") {
        item { Field(q, "Name of a show, or its feed address", icon = "podcast", done = { if (q.isNotBlank()) x.podcastSearch(q.trim()) }) { q = it } }
        if (s.busy) item { Note("Searching.") }
        if (s.error.isNotEmpty()) item { Note(s.error, color = ink.text) }
        if (s.found.isNotEmpty()) { item { Label("Found") }; items(s.found.size) { k -> val p = s.found[k]; ShowLine(p, k == 0, k == s.found.lastIndex) } }
        if (mine.isNotEmpty()) { item { Label("Your shows") }; items(mine.size) { k -> ShowLine(mine[k], k == 0, k == mine.lastIndex) } }
        val open = mine.flatMap { p -> p.episodes.filter { !it.done }.take(3).map { p to it } }.sortedByDescending { it.second.at }.take(12)
        if (open.isNotEmpty()) { item { Label("New episodes") }; items(open.size) { k -> EpisodeLine(open[k].first, open[k].second, k == 0, k == open.lastIndex, true) } }
        if (mine.isEmpty() && s.found.isEmpty() && !s.busy) item { Note("Search for a show and follow it. New episodes then turn up here.") }
    }
}

@Composable
private fun ShowLine(p: Podcast, first: Boolean, last: Boolean) {
    val a = app; val x = acts
    Line(p.title, p.by, cover = cover(Song("podcast:" + p.feed, p.title, p.by, art = p.art, source = Source.PODCAST)), picture = true, first = first, last = last) { x.podcastOpen(p.feed); a.go("podcast:" + p.feed) }
}

@Composable
private fun EpisodeLine(p: Podcast, e: Episode, first: Boolean, last: Boolean, show: Boolean = false) {
    val a = app; val x = acts
    val left = if (e.done) "Heard" else if (e.playedMs > 30_000 && e.durationMs > 0) "${length(e.durationMs - e.playedMs)} left" else if (e.durationMs > 0) length(e.durationMs) else ""
    Line(e.title, listOf(if (show) p.title else e.date, left).filter { it.isNotEmpty() }.joinToString(", "), icon = if (show) "" else if (e.done) "check" else "play", on = a.now.song?.id == e.url, first = first, last = last, height = 72f,
        end = { val d = a.downloads[e.url]; IconKey(if (e.saved || d == 100) "check" else "download", if (e.saved) "Saved" else "Save ${e.title}", bare = true) { if (!e.saved && d == null) x.podcastSave(p, e) } }) { x.podcastPlay(p, e) }
}

@Composable
private fun PodcastPage(feed: String) {
    val a = app; val x = acts
    LaunchedEffect(feed) { x.podcastOpen(feed) }
    val p = a.podcasts.firstOrNull { it.feed == feed } ?: a.podcastSearch.found.firstOrNull { it.feed == feed }
    if (p == null) { Page("Podcast") { item { Note("Getting the show.") } }; return }
    Page(p.title) {
        item { if (p.by.isNotEmpty()) Note(p.by) }
        item { Column(Modifier.padding(bottom = 12.dp)) { if (p.following) Big("Following", icon = "check", quiet = true) { x.podcastFollow(p, false) } else Big("Follow", icon = "plus") { x.podcastFollow(p, true) } } }
        if (p.episodes.isEmpty()) item { Note("Getting the episodes.") }
        items(p.episodes.size) { k -> EpisodeLine(p, p.episodes[k], k == 0, k == p.episodes.lastIndex) }
    }
}

@Composable
private fun StatsPage() {
    val a = app; val x = acts; val s = a.stats; val i = ink
    Page("Stats") {
        if (s.plays == 0) { item { Note("Play some music first. What you hear is counted on this phone and never leaves it.") }; return@Page }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = skin.side.dp), Arrangement.spacedBy(skin.gap.dp)) {
                for ((v, l) in listOf(short(s.weekMs) to "7 days", short(s.totalMs) to "in all", "${s.streak}" to if (s.streak == 1) "day running" else "days running")) Column(Modifier.weight(1f).height(84.dp).clip(round(skin.corner.coerceAtMost(24f))).background(i.key).padding(horizontal = 12.dp), Arrangement.Center) { Say(v, when (skin.family) { "disc" -> 38f; "pixel" -> 32f; "cover" -> 18f; else -> 23f }, lh = 1.1f); Read(l, 13f) }
            }
        }
        item { Label("Minutes a day") }
        item {
            val most = (s.days.maxOrNull() ?: 0).coerceAtLeast(1)
            Row(Modifier.fillMaxWidth().padding(horizontal = skin.side.dp).height(130.dp), Arrangement.spacedBy(skin.gap.dp), Alignment.Bottom) {
                s.days.forEachIndexed { k, m -> Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Read(if (m > 0) "$m" else "", 13f, color = i.text)
                    Box(Modifier.fillMaxWidth().height((96f * m / most).coerceAtLeast(3f).dp).clip(round(if (skin.family == "pixel") 0f else 8f)).background(if (k == 6) i.accent else i.line))
                } }
            }
        }
        if (s.top.isNotEmpty()) { item { Label("Most played") }; items(s.top.size) { k -> SongLine(s.top[k].first, false, first = k == 0, last = k == s.top.lastIndex, end = { Read("${s.top[k].second}\u00D7", 14f, Modifier.padding(end = 10.dp)) }) { x.play(s.top.map { it.first }, k) } } }
        if (s.artists.isNotEmpty()) { item { Label("Artists") }; items(s.artists.size) { k -> Line(s.artists[k].first, "", value = length(s.artists[k].second), first = k == 0, last = k == s.artists.lastIndex) } }
    }
}

@Composable
private fun StreamPage() {
    val a = app; val x = acts; val s = a.stream
    fun set(n: StreamState) = x.stream(n)
    Page("Stream") {
        item { Column(Modifier.padding(bottom = 6.dp)) { if (s.busy) Big(if (s.live) "Stop the stream" else "Stop", icon = "stop") { x.streamStop() } else Big("Go live", icon = "cast", enabled = if (s.youtube) s.key.isNotBlank() else s.server.isNotBlank()) { x.streamStart() } } }
        item { Note(when { s.busy -> listOf(s.message, if (s.kbps > 0) "${s.kbps} kbit/s, ${s.fps} pictures a second" else "", s.music).filter { it.isNotEmpty() }.joinToString("\n"); s.message.isNotEmpty() -> s.message; else -> "Shows this phone's screen on YouTube Live or your own server, with the song on top." }, color = if (s.state == "failed") ink.text else ink.muted) }
        item { Label("Where to") }
        item { Chips { Chip("YouTube", on = s.youtube) { set(s.copy(youtube = true)) }; Chip("Own server", on = !s.youtube) { set(s.copy(youtube = false)) } } }
        item { Spacer(Modifier.height(10.dp)) }
        if (!s.youtube) item { Field(s.server, "rtmp://server/live", icon = "globe") { set(s.copy(server = it)) }; Spacer(Modifier.height(8.dp)) }
        item { Field(s.key, if (s.youtube) "Stream key from YouTube Studio" else "Key, if it needs one", icon = "key", secret = true) { set(s.copy(key = it)) } }
        item { Label("Picture") }
        item { Chips { for (h in listOf(480, 720, 1080)) Chip("${h}p", on = s.height == h) { set(s.copy(height = h)) }; Chip(if (s.portrait) "Upright" else "Wide", icon = if (s.portrait) "phone" else "tablet") { set(s.copy(portrait = !s.portrait)) }; Chip("60 fps", on = s.fps60) { set(s.copy(fps60 = !s.fps60)) } } }
        item { Spacer(Modifier.height(8.dp)); Chips { for (k in listOf(1500, 2500, 4000, 6000)) Chip("${k / 1000.0} Mbit".replace(".0 ", " "), on = s.bitrate == k) { set(s.copy(bitrate = k)) } } }
        item { Label("Sound") }
        item { Line("tntron's music", if (a.link.connected) "What the PC or this phone plays" else "What this phone plays", end = { Toggle(s.hostMusic, "tntron's music") { set(s.copy(hostMusic = it)) } }, last = false) }
        item { Line("Other apps", "Games and videos on this phone", end = { Toggle(s.deviceAudio == 1 || s.deviceAudio == 3, "Other apps") { set(s.copy(deviceAudio = s.deviceAudio xor 1)) } }, first = false, last = false) }
        item { Line("Microphone", "Your voice", end = { Toggle(s.deviceAudio >= 2, "Microphone") { set(s.copy(deviceAudio = s.deviceAudio xor 2)) } }, first = false) }
        if (s.hostMusic) item { Slide("Music in the stream", s.musicVolume / 150f, "${s.musicVolume} %", Modifier.padding(vertical = 12.dp), if (skin.family == "soft") "volume" else "", steps = 30) { set(s.copy(musicVolume = Math.round(it * 150))) } }
        item { Label("On the picture") }
        item { Line("The song", end = { Toggle(s.card, "The song") { set(s.copy(card = it)) } }, last = false) }
        item { Line("Lyrics", end = { Toggle(s.lyrics, "Lyrics") { set(s.copy(lyrics = it)) } }, first = false, last = false) }
        item { Line("Bars that move with the music", end = { Toggle(s.spectrum, "Bars") { set(s.copy(spectrum = it)) } }, first = false, last = false) }
        item { Line("Glow on the beat", end = { Toggle(s.glow, "Glow") { set(s.copy(glow = it)) } }, first = false, last = false) }
        item { Line("At the top", "Instead of the bottom", end = { Toggle(s.top, "At the top") { set(s.copy(top = it)) } }, first = false) }
    }
}

// ---------------------------------------------------------------- extensions

@Composable
private fun ExtensionsPage() {
    val a = app; val x = acts
    Page("Extensions", end = { IconKey("plus", "Add an extension from a file", bare = true) { x.importFile() } }) {
        item { Note("Small Lua files that change what tntron does. The same ones run on your PC.") }
        val mine = a.extensions.filter { !it.pcOnly }; val pc = a.extensions.filter { it.pcOnly }
        items(mine.size, { mine[it].id }) { k -> val e = mine[k]; Line(e.name, e.error.ifEmpty { e.about }, first = k == 0, last = k == mine.lastIndex, height = 76f, end = {
            if (e.on && a.extSettings.any { it.ext == e.id }) IconKey("gear", "Settings of ${e.name}", bare = true) { a.go("extset:" + e.id) }
            Toggle(e.on, e.name) { x.extension(e.id, it) }
        }) { if (e.on) (a.extTabs.firstOrNull { it.ext == e.id }?.let { a.go("ext:${it.ext}/${it.id}") } ?: if (a.extSettings.any { it.ext == e.id }) a.go("extset:" + e.id) else Unit) } }
        if (pc.isNotEmpty()) { item { Label("Only on the PC") }; items(pc.size, { pc[it].id }) { k -> Line(pc[k].name, pc[k].about, first = k == 0, last = k == pc.lastIndex, height = 76f) } }
    }
}

@Composable
private fun ExtPage(p: ExtPanel) = Page(p.title) { items(p.widgets.size) { Widget(p.ext, p.widgets[it], Modifier.fillMaxWidth()) } }

@Composable
private fun ExtSettings(ext: String) {
    val a = app
    val name = a.extensions.firstOrNull { it.id == ext }?.name ?: "Extension"
    Page(name) { for (p in a.extSettings.filter { it.ext == ext }) { item { Label(p.title) }; items(p.widgets.size) { Widget(ext, p.widgets[it], Modifier.fillMaxWidth()) } } }
}

/** What an extension puts on the screen, in the look of the active design. */
@Composable
fun Widget(ext: String, w: Block, m: Modifier = Modifier) {
    val x = acts; val i = ink
    val side = Modifier.padding(horizontal = skin.side.dp, vertical = 5.dp)
    when (w.type) {
        "heading" -> Label(w.s("text"), m)
        "text" -> Read(w.s("text"), if (skin.family == "disc") 23f else 15f, m.then(side), if (w.b("muted")) i.muted else i.text, lines = 30, lh = 1.4f)
        "badge" -> Row(m.then(side)) { Row(Modifier.clip(round(if (skin.family == "pixel") 0f else 99f)).background(if (w.b("accent")) i.accent else i.key).padding(12.dp, 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { if (w.s("icon").isNotEmpty()) Icon(w.s("icon"), if (w.b("accent")) i.onAccent else i.text, size = 16.dp); Read(w.s("text"), 14f, color = if (w.b("accent")) i.onAccent else i.text) } }
        "row" -> Row(m, verticalAlignment = Alignment.CenterVertically) { for (c in w.children) Widget(ext, c, Modifier.weight(1f)) }
        "grid" -> Column(m.padding(vertical = 4.dp), Arrangement.spacedBy(skin.gap.dp)) { val n = w.i("columns", 2).coerceIn(1, 3); for (r in w.children.chunked(n)) Row(verticalAlignment = Alignment.Top) { for (c in r) Widget(ext, c, Modifier.weight(1f)); repeat(n - r.size) { Spacer(Modifier.weight(1f)) } } }
        "button" -> Box(m.padding(horizontal = (skin.side / 2).dp, vertical = 4.dp)) { Key(w.s("icon"), w.s("label"), Modifier.fillMaxWidth(), on = w.b("active"), hot = w.b("accent"), height = 54f) { x.extAction(ext, w.s("id"), null) } }
        "toggle" -> Line(w.s("label"), end = { Toggle(w.b("value"), w.s("label")) { x.extAction(ext, w.s("id"), it) } }, height = 60f)
        "slider" -> { val lo = w.f("min"); val hi = w.f("max", 1f); val st = w.f("step", 1f).coerceAtLeast(.0001f); val v = w.f("value"); fun n(f: Float) = if (st >= 1) "${Math.round(f)}" else "%.2f".format(f)
            Slide(w.s("label"), (v - lo) / (hi - lo).coerceAtLeast(.0001f), n(v) + w.s("unit").let { if (it.isEmpty()) "" else " $it" }, m.padding(vertical = 7.dp), if (skin.family == "soft") "sliders" else "", steps = ((hi - lo) / st).let { if (it <= 200) Math.round(it) else 0 }) { p -> x.extAction(ext, w.s("id"), (lo + Math.round(p * (hi - lo) / st) * st).toDouble()) } }
        "progress" -> { val v = w.f("value") / w.f("max", 1f).coerceAtLeast(.0001f); Column(m.then(side)) { Read(w.s("label"), 14f, Modifier.padding(bottom = 6.dp), i.text); Row(Modifier.fillMaxWidth().height(if (skin.family == "pixel") 14.dp else 8.dp).clip(round(if (skin.family == "pixel") 0f else 99f)).background(i.line)) { Box(Modifier.fillMaxHeight().fillMaxWidth(v.coerceIn(0f, 1f)).background(i.accent)) } } }
        "input" -> { var t by remember(w.s("id")) { mutableStateOf(w.s("value")) }; Column(m.padding(vertical = 6.dp)) { if (w.s("label").isNotEmpty()) Read(w.s("label"), 14f, side, i.text); Field(t, w.s("placeholder"), icon = "", done = { x.extAction(ext, w.s("submit_action").ifEmpty { w.s("id") }, t) }) { t = it; x.extAction(ext, w.s("id"), it) }; if (w.s("submit_label").isNotEmpty()) Box(side) { Key("", w.s("submit_label"), Modifier.fillMaxWidth(), hot = true, height = 50f) { x.extAction(ext, w.s("submit_action").ifEmpty { w.s("id") }, t) } } } }
        "visualizer" -> Bars(m.then(side).height(90.dp), i.accent)
        "card" -> Column(m.then(side).clip(round(skin.corner.coerceAtMost(24f))).background(if (w.b("active")) i.soft else i.key).then(if (w.b("accent")) Modifier.border(2.dp, i.accent, round(skin.corner.coerceAtMost(24f))) else Modifier).then(if (w.s("id").isNotEmpty()) Modifier.tap { x.extAction(ext, w.s("id"), null) } else Modifier).padding(15.dp), Arrangement.spacedBy(3.dp)) {
            val c = if (w.b("active")) i.onSoft else i.text
            if (w.s("eyebrow").isNotEmpty()) Read(w.s("eyebrow"), 12.5f)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) { if (w.s("icon").isNotEmpty()) Icon(w.s("icon"), i.accent, size = 20.dp); Say(w.s("title"), if (skin.family == "pixel") 25f else if (skin.family == "disc") 31f else 16.5f, Modifier.weight(1f), c, 2); if (w.s("badge").isNotEmpty()) Read(w.s("badge"), 13f, color = i.accent) }
            if (w.s("subtitle").isNotEmpty()) Read(w.s("subtitle"), 14f, lines = 4)
            for (ch in w.children) Widget(ext, ch, Modifier.fillMaxWidth())
        }
    }
}

// ---------------------------------------------------------------- settings

@Composable
private fun DesignPage() {
    val a = app; val x = acts
    Page("Design") {
        item { Note("Every design is a small Lua extension. They all do the same things in their own way.") }
        items(a.designs.size) { k ->
            val d = a.designs[k]; val on = a.design?.slug == d.slug
            Line(d.label, d.about, icon = if (on) "check" else "grid", on = on, first = k == 0, last = k == a.designs.lastIndex, height = 82f) { x.design(d.slug) }
        }
        item { Spacer(Modifier.height(14.dp)); Big("Add a design", icon = "plus", quiet = true) { x.importFile() } }
    }
}

@Composable
private fun ColoursPage() {
    val a = app; val x = acts
    Page("Colours") {
        item { Line("From the cover", "Every song brings its own", icon = "palette", on = a.colours == "cover", last = !a.canWallpaper) { x.colours("cover") } }
        if (a.canWallpaper) item { Line("From the wallpaper", "Like the rest of ${phoneName(a).lowercase()}", icon = "phone", on = a.colours == "wallpaper", first = false) { x.colours("wallpaper") } }
        if (a.colours == "cover" || a.colours == "wallpaper") item { Spacer(Modifier.height(10.dp)); Chips { for ((k, l) in listOf("system" to "Like the phone", "light" to "Light", "dark" to "Dark")) Chip(l, on = a.mode == k) { x.mode(k) } } }
        item { Label("Themes", value = if (a.colours.startsWith("theme:")) themeName(a) else "") }
        item { Swatches() }
        item { Note("While you control the PC, its theme is used.") }
        item { Spacer(Modifier.height(8.dp)); Big("Open a .tnt theme", icon = "file", quiet = true) { x.importFile() } }
    }
}

@Composable
private fun MusicPage() {
    val a = app; val x = acts
    Page("Music folders", end = { IconKey("refresh", "Look for new music", bare = true) { x.rescan() } }) {
        if (a.needsMusic || a.musicFolders.isEmpty()) item { NoMusic() }
        else item { Note("All music on ${phoneName(a).lowercase()} shows up by itself. Switch off folders you do not want to see.") }
        items(a.musicFolders.size) { k -> val f = a.musicFolders[k]; Line(f.name, songs(f.count), first = k == 0, last = k == a.musicFolders.lastIndex, height = 64f, end = { Toggle(f.on, f.name) { x.folderShown(f.id, it) } }) }
    }
}

private val LANGS = listOf("" to "Off", "en" to "English", "de" to "German", "tr" to "Turkish", "es" to "Spanish", "fr" to "French", "it" to "Italian", "pt" to "Portuguese", "ru" to "Russian", "ja" to "Japanese", "ko" to "Korean", "ar" to "Arabic")

@Composable
private fun WordsPage() {
    val a = app; val x = acts
    Page("Lyrics") {
        item { Line("Look online", "When a song has no .lrc file and no words inside", end = { Toggle(a.lyricsOnline, "Look online") { x.lyricsOnline(it) } }) }
        if (a.lyricsFolder > 0) item { Line("Lyrics files", if (a.lyricsFolder == 2) "Read next to your songs" else "Open your music folder once, so tntron can read .lrc files", icon = "folder", height = 76f) { x.lyricsFolder() } }
        item { Note("Title and artist of the song are sent to lrclib.net and, if that finds nothing, to the other services your PC uses.") }
        item { Label("Translate into") }
        item { Chips { for ((c, n) in LANGS) Chip(n, on = a.lyricsLang == c) { x.lyricsLang(c) } } }
        item { Note("Translating sends the words to Google Translate.") }
        item { Spacer(Modifier.height(8.dp)); Big("Look again for this song", icon = "refresh", quiet = true) { x.findLyrics() } }
    }
}

@Composable
private fun AboutPage() {
    val a = app; val x = acts
    Page("About") {
        item { Row(Modifier.padding(horizontal = (skin.side + 4).dp, vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Mark(Modifier.size(72.dp, 64.dp)); Column { Say("tntron", 38f); Read("Version ${a.version}", 15f) } } }
        item { Note("Plays the music on your phone and controls tntron on your PC. Made by Arcioth, free under the MIT licence.") }
        item { Line("Source code", "github.com/Arcioth/tntron", icon = "globe", last = false) { x.open("https://github.com/Arcioth/tntron") } }
        item { Line("New versions", "github.com/Arcioth/tntron/releases", icon = "download", first = false, last = false) { x.open("https://github.com/Arcioth/tntron/releases") } }
        item { Line("Licences", "Fonts and parts made by others", icon = "file", first = false) { a.go("licences") } }
    }
}

@Composable
private fun LicencesPage() {
    val x = acts
    val list = listOf(
        Triple("Jersey 10", "The Soft Type Project Authors, SIL Open Font License", "https://github.com/scfried/soft-type-jersey"),
        Triple("Geist", "Vercel, SIL Open Font License", "https://github.com/vercel/geist-font"),
        Triple("Google Sans Flex", "Google, SIL Open Font License", "https://fonts.google.com/specimen/Google+Sans+Flex"),
        Triple("Sofia Sans Extra Condensed", "The Sofia Sans Project Authors, SIL Open Font License", "https://github.com/lettersoup/Sofia-Sans"),
        Triple("Archivo", "The Archivo Project Authors, SIL Open Font License", "https://github.com/Omnibus-Type/Archivo"),
        Triple("AndroidX, Compose and Media3", "The Android Open Source Project, Apache License 2.0", "https://github.com/androidx/media"),
        Triple("RootEncoder", "pedroSG94, Apache License 2.0", "https://github.com/pedroSG94/RootEncoder"),
        Triple("Lua and mlua", "PUC-Rio and the mlua authors, MIT License", "https://github.com/mlua-rs/mlua"),
    )
    Page("Licences") { items(list.size) { k -> Line(list[k].first, list[k].second, first = k == 0, last = k == list.lastIndex, height = 70f) { x.open(list[k].third) } } }
}
