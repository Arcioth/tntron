package com.arcioth.tntron.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arcioth.tntron.core.*

val LISTS = setOf("folders", "songs", "settings", "functions")

/** A list that can stand on its own or be part of a page that scrolls. */
class Lists(private val rows: List<@Composable () -> Unit>) {
    fun LazyListScope.items(pad: FloatArray? = null) {
        if (pad == null) { items(rows.size) { rows[it]() }; return }
        items(rows.size) { k -> Column(Modifier.padding(pad[0].dp, if (k == 0) pad[1].dp else 0.dp, pad[2].dp, if (k == rows.lastIndex) pad[3].dp else 0.dp)) { rows[k]() } }
    }
    @Composable fun short(c: ColumnScope) { for (r in rows) r() }
}

@Composable
fun rememberLists(b: Block): Lists {
    val a = app; val x = acts; val s = skin
    val limit = b.i("limit", Int.MAX_VALUE)
    return Lists(when (b.type) {
        "folders" -> folderRows(a, x, b.s("style").ifEmpty { when (s.family) { "pixel" -> "dots"; "soft" -> "carousel"; "panels" -> "pairs"; "cover" -> "tiles"; else -> "rows" } }, a.library.take(limit))
        "songs" -> songRows(a, x, b, limit)
        "functions" -> { val ids = if (b.items.isNotEmpty()) b.items.map { it.id } else functions(a); listOf { Functions(ids, b) } }
        else -> { val ids = if (b.items.isNotEmpty()) b.items.map { it.id } else SETTINGS; ids.mapIndexed { k, id -> { SettingLine(id, k == 0, k == ids.lastIndex) } } }
    })
}

@Composable
private fun Functions(ids: List<String>, b: Block) {
    val list = ids.mapNotNull { fn(it) }
    val columns = b.i("columns", if (skin.family == "pixel") 3 else 2)
    Keys(columns, list.size, Modifier.padding(bottom = if (skin.family == "pixel") 3.dp else 14.dp)) { k, w -> val f = list[k]; Key(f.icon, f.label, w, f.on, note = f.note, height = b.f("tall", 0f), small = columns > 2, onClick = f.run) }
}

@Composable
fun SettingLine(id: String, first: Boolean = true, last: Boolean = true) {
    val f = fn(id) ?: return
    val short = skin.family == "pixel"
    Line(f.label, if (short) "" else f.note, icon = f.icon, value = if (short) f.note else "", first = first, last = last, onClick = f.run)
}

private fun playing(a: AppState, f: Folder): Boolean { val s = a.now.song ?: return false; return if (f.source == Source.PC) s.folder == f.id || s.id.startsWith(f.id + "/") else s.folder == f.id }

private fun open(a: AppState, x: Actions, f: Folder) { x.openFolder(f); a.go("folder:" + f.id) }
private fun start(a: AppState, x: Actions, f: Folder) { x.openFolder(f); x.play(a.songsOf(f), 0) }

private fun folderRows(a: AppState, x: Actions, style: String, list: List<Folder>): List<@Composable () -> Unit> {
    if (list.isEmpty()) return listOf { NoMusic() }
    return when (style) {
        "dots" -> list.map { f -> { FolderDots(f) } }
        "carousel" -> listOf { Carousel(list) }
        "pairs" -> list.chunked(2).map { p -> { Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), Arrangement.spacedBy(6.dp)) { for (f in p) FolderCard(f, Modifier.weight(1f)); if (p.size == 1) Spacer(Modifier.weight(1f)) } } }
        "tiles" -> listOf<@Composable () -> Unit> { FolderTile(list[0], Modifier.fillMaxWidth().height(212.dp), true) } + list.drop(1).chunked(2).map { p -> { Row(Modifier.fillMaxWidth().padding(top = 3.dp), Arrangement.spacedBy(3.dp)) { for (f in p) FolderTile(f, Modifier.weight(1f).aspectRatio(1f), false); if (p.size == 1) Spacer(Modifier.weight(1f)) } } }
        "names" -> list.map { f -> { val on = playing(a, f); Say(f.name, 46f, Modifier.tap(on = on, hold = { start(a, x, f) }) { open(a, x, f) }, if (on) ink.text else ink.muted.copy(alpha = .66f), weight = if (on) skin.heavy else skin.light, lh = 1.04f) } }
        else -> list.mapIndexed { k, f -> { Line(f.name, songs(f.count), cover = cover(a.songsOf(f).firstOrNull()), picture = true, on = playing(a, f), first = k == 0, last = k == list.lastIndex, hold = { start(a, x, f) }) { open(a, x, f) } } }
    }
}

/** Pixel's folder: its picture, its name, and a square for every song. */
@Composable
private fun FolderDots(f: Folder) {
    val a = app; val x = acts; val i = ink
    val songs = a.songsOf(f)
    val c = cover(songs.firstOrNull())
    val on = playing(a, f)
    val at = if (on) songs.indexOfFirst { it.id == a.now.song?.id } else -1
    val count = f.count
    val blink = if (on && a.now.playing) ticking(2).value / 500 % 2 == 0L else true
    Row(Modifier.fillMaxWidth().height(98.dp).drawBehind { drawRect(i.key, size = Size(size.width, 3.dp.toPx())) }.padding(top = 3.dp).background(if (on) i.key else Color.Transparent).tap(on = on, hold = { start(a, x, f) }) { open(a, x, f) }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Picture(c, Modifier.size(95.dp))
        Column(Modifier.weight(1f).padding(end = 12.dp), Arrangement.spacedBy(9.dp)) {
            Say(f.name, 32f, lh = 1f)
            // Two rows at most; in a big folder one square stands for several songs.
            androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(if (count > 14) 29.dp else 13.dp)) {
                val d = 13.dp.toPx(); val step = 16.dp.toPx()
                val per = ((size.width + 3.dp.toPx()) / step).toInt().coerceAtLeast(1)
                val n = minOf(count, per * 2)
                val cur = if (at >= 0) at * n / count.coerceAtLeast(1) else -1
                val one = Color(c?.tint?.bright ?: i.p.accent); val two = Color(c?.tint?.strong ?: i.p.muted)
                for (k in 0 until n) drawRect(if (k == cur) i.text else if (noise(k, f.name.length) > .5f) two else one, Offset(k % per * step, k / per * step), Size(d, d), if (k == cur && !blink) .25f else 1f)
            }
        }
    }
}

@Composable
private fun FolderCard(f: Folder, m: Modifier) {
    val a = app; val x = acts; val on = playing(a, f)
    Row(m.height(54.dp).clip(round(8f)).background(if (on) ink.line else Color.Transparent).tap(on = on, hold = { start(a, x, f) }) { open(a, x, f) }.padding(horizontal = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Picture(cover(a.songsOf(f).firstOrNull()), Modifier.size(42.dp).clip(round(5f)))
        Column(Modifier.weight(1f)) { Say(f.name, 13.5f, color = if (on) ink.accent else ink.text); Read(songs(f.count), 12f) }
    }
}

@Composable
private fun FolderTile(f: Folder, m: Modifier, big: Boolean) {
    val a = app; val x = acts
    Box(m.tap(on = playing(a, f), hold = { start(a, x, f) }) { open(a, x, f) }, Alignment.BottomStart) {
        Picture(cover(a.songsOf(f).firstOrNull(), true), Modifier.fillMaxSize().drawWithContent { drawContent(); drawRect(Brush.verticalGradient(.35f to Color.Transparent, 1f to Color.Black.copy(alpha = .72f))) })
        Column(Modifier.padding(if (big) 20.dp else 13.dp, 12.dp)) { Fit(f.name, if (big) 30f else 17f, 12f, color = Color.White); if (big) Read(songs(f.count), 14f, color = Color.White) }
    }
}

@Composable
private fun Carousel(list: List<Folder>) {
    val a = app; val x = acts
    LazyRow(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 14.dp).height(182.dp), contentPadding = PaddingValues(horizontal = skin.side.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(list) { k, f ->
            Box(Modifier.width(if (k == 0) 186.dp else 124.dp).fillMaxHeight().clip(RoundedCornerShape(28.dp)).tap(on = playing(a, f), hold = { start(a, x, f) }) { open(a, x, f) }, Alignment.BottomStart) {
                Picture(cover(a.songsOf(f).firstOrNull(), true), Modifier.fillMaxSize().drawWithContent { drawContent(); drawRect(Brush.verticalGradient(.4f to Color.Transparent, 1f to Color.Black.copy(alpha = .66f))) })
                Say(f.name, if (k == 0) 22f else 16f, Modifier.padding(14.dp, 12.dp), Color.White, lines = 2)
            }
        }
    }
}

private fun songRows(a: AppState, x: Actions, b: Block, limit: Int): List<@Composable () -> Unit> {
    val folder = a.library.firstOrNull { playing(a, it) } ?: a.library.firstOrNull()
    val all = b.s("of", "folder") == "all"
    val list = if (all && a.device == Device.PHONE) a.songs else folder?.let { a.songsOf(it) } ?: emptyList()
    val rows = ArrayList<@Composable () -> Unit>()
    if (b.b("name") && folder != null) rows.add {
        Row(Modifier.fillMaxWidth().padding(start = (skin.side).dp, end = 12.dp, top = 4.dp, bottom = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Say(folder.name, 19f, Modifier.weight(1f))
            IconKey("play", "Play ${folder.name}", hot = true, size = 40f) { start(a, x, folder) }
        }
    }
    val shown = list.take(limit)
    shown.forEachIndexed { k, s -> rows.add { SongLine(s, s.id == a.now.song?.id, first = k == 0, last = k == shown.lastIndex) { x.play(list, k) } } }
    return rows
}

/** Shown instead of an empty library. */
@Composable
fun NoMusic() {
    val a = app; val x = acts
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(12.dp)) {
        when {
            a.device == Device.PC && !a.link.connected -> { Note("${a.link.label} is not reachable right now. Is it on, and is tntron running there?"); Big("Link a PC", icon = "pc") { a.go("link") } }
            a.device == Device.PC -> Note("Waiting for the folders on ${a.link.label}.")
            a.needsMusic -> { Note("tntron plays the music that is already on ${phoneName(a).lowercase()}. For that it needs to be allowed to read your music files."); Big("Allow", icon = "folder") { x.allowMusic() } }
            a.scanning -> Note("Looking for your music.")
            else -> { Note("There is no music on ${phoneName(a).lowercase()} yet. Copy some songs over, link your PC, or search YouTube."); Big("Look again", icon = "refresh") { x.rescan() }; Big("Link a PC", icon = "pc", quiet = true) { a.go("link") } }
        }
    }
}
