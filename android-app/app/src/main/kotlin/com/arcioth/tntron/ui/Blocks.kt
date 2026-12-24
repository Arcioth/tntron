package com.arcioth.tntron.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arcioth.tntron.core.*
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin

/** The page that is open, for a frame's `slot`; set by [App]. */
val LocalSlot = staticCompositionLocalOf<@Composable (Modifier) -> Unit> { {} }

/** What the frame around the pages shows already, so that pages leave it out. */
class Around(val nav: Boolean = false, val player: Boolean = false)
val LocalAround = staticCompositionLocalOf { Around() }

/** Whether a block's `when` fits the moment. Several words must all fit. */
@Composable
private fun wanted(b: Block): Boolean {
    val w = b.s("when")
    if (w.isEmpty()) return true
    val a = app
    return w.split(',', ' ').filter { it.isNotEmpty() }.all {
        when (it) {
            "pc" -> a.device == Device.PC; "phone" -> a.device == Device.PHONE; "lyrics" -> a.showLyrics; "nolyrics" -> !a.showLyrics
            "song" -> a.now.song != null; "nosong" -> a.now.song == null; "linked" -> a.link.connected; "music" -> a.library.isNotEmpty(); "nomusic" -> a.library.isEmpty(); else -> true
        }
    }
}

@Composable
private fun dim(b: Block, k: String): Dp? = if (!b.has(k)) null else when (b.s(k)) { "top" -> LocalEdges.current.top; "bottom" -> LocalEdges.current.bottom; else -> b.f(k, -1f).takeIf { it >= 0 }?.dp }

@Composable
private fun Modifier.sized(b: Block): Modifier {
    var m = this
    val w = b.s("width")
    if (w.endsWith("%")) m = m.fillMaxWidth((w.dropLast(1).toFloatOrNull() ?: 100f) / 100) else dim(b, "width")?.let { m = m.width(it) }
    val h = b.s("height")
    if (h.endsWith("%")) m = m.fillMaxHeight((h.dropLast(1).toFloatOrNull() ?: 100f) / 100) else dim(b, "height")?.let { m = m.height(it) }
    return m
}

/** Margin, background, corners, border and padding of a container. */
@Composable
private fun Modifier.dress(b: Block): Modifier {
    val i = ink
    var m = this
    b.f("margin", 0f).takeIf { it > 0 }?.let { m = m.padding(it.dp) }
    if (b.b("safe")) { val e = LocalEdges.current; m = m.padding(top = e.top) }
    val shape = round(b.f("radius", 0f))
    if (b.f("radius") > 0) m = m.clip(shape)
    i.named(b.s("color"))?.let { m = m.background(it) }
    i.named(b.s("border"))?.let { m = m.border(1.dp, it, shape) }
    // A light behind the panel in the colour of the cover, stronger on the beat.
    if (b.b("glow")) {
        val a = app; val c = Color(cover(a.now.song)?.tint?.strong ?: i.p.accent); val mv = moving()
        m = m.drawBehind { mv.value; val v = if (a.moving == "off") .3f else .3f + a.now.beat * .3f; drawRect(Brush.radialGradient(listOf(c.copy(alpha = v), Color.Transparent), Offset(size.width / 2, size.width * .55f), size.width * .95f)) }
    }
    // Lists that run on under a floating bar fade out behind it.
    if (b.b("fade")) m = m.background(Brush.verticalGradient(0f to i.ground.copy(alpha = 0f), .4f to i.ground.copy(alpha = .88f), 1f to i.ground))
    b.pad?.let { m = m.padding(it[0].dp, it[1].dp, it[2].dp, it[3].dp) }
    return m
}
private fun Modifier.inside(b: Block): Modifier = b.pad?.let { padding(it[0].dp, it[1].dp, it[2].dp, it[3].dp) } ?: this

/** Draws one block of a design. */
@Composable
fun Show(b: Block, m: Modifier = Modifier) {
    val gap = b.f("gap").dp
    when (b.type) {
        "column" -> Column(m.dress(b), if (b.s("arrange") == "center") Arrangement.spacedBy(gap, Alignment.CenterVertically) else if (b.s("arrange") == "between") Arrangement.SpaceBetween else if (b.s("arrange") == "end") Arrangement.spacedBy(gap, Alignment.Bottom) else Arrangement.spacedBy(gap),
            if (b.s("align") == "center") Alignment.CenterHorizontally else Alignment.Start) {
            for (c in b.children) if (wanted(c)) Show(c, (if (c.has("weight")) Modifier.weight(c.f("weight", 1f).coerceAtLeast(.01f)) else Modifier).sized(c))
        }
        "row" -> Row((if (b.s("arrange") == "between" || b.s("arrange") == "center") m.fillMaxWidth() else m).dress(b), if (b.s("arrange") == "between") Arrangement.SpaceBetween else if (b.s("arrange") == "center") Arrangement.spacedBy(gap, Alignment.CenterHorizontally) else Arrangement.spacedBy(gap),
            if (b.s("align") == "top") Alignment.Top else if (b.s("align") == "bottom") Alignment.Bottom else Alignment.CenterVertically) {
            for (c in b.children) if (wanted(c)) Show(c, (if (c.has("weight")) Modifier.weight(c.f("weight", 1f).coerceAtLeast(.01f)) else Modifier).sized(c))
        }
        "box" -> Box(m.dress(b)) {
            for (c in b.children) if (wanted(c)) Show(c, Modifier.align(when (c.s("place")) { "top" -> Alignment.TopCenter; "bottom" -> Alignment.BottomCenter; "center" -> Alignment.Center; "left" -> Alignment.CenterStart; "right" -> Alignment.CenterEnd; "topright" -> Alignment.TopEnd; "bottomright" -> Alignment.BottomEnd; "bottomleft" -> Alignment.BottomStart; else -> Alignment.TopStart }).then(if (c.b("fill")) Modifier.fillMaxSize() else Modifier).sized(c))
        }
        "scroll" -> Scroll(b, m.dress(b))
        "space" -> Spacer(m)
        "slot" -> LocalSlot.current(m.dress(b))
        "picture" -> Dissolve(b, m)
        "cover" -> CoverBlock(b, m)
        "backdrop" -> Backdrop(b, m)
        "title" -> TitleBlock(b, m.inside(b))
        "lyrics" -> LyricsBlock(b, m)
        "time" -> TimeBlock(b, m.inside(b))
        "seek" -> SeekBlock(b, m.inside(b))
        "keys" -> KeysBlock(b, m)
        "buttons" -> ButtonsBlock(b, m)
        "chips" -> Chips(m.inside(b)) { for (e in b.items) fn(e.id)?.let { f -> Chip(e.label ?: if (e.id == "device") deviceName(app) else if (e.id == "speed") "" else f.label.ifEmpty { f.name }, icon = f.icon, on = f.on || f.hot, name = f.name, onClick = f.run) } }
        "device" -> { val a = app; Chip(deviceName(a), m.inside(b), deviceIcon(a), on = a.device == Device.PC && skin.family != "cover") { a.sheet = "device" } }
        "icon" -> fn(b.s("id"))?.let { f -> IconKey(f.icon, f.name, m.inside(b), on = f.on, size = b.f("size"), bare = b.b("bare"), onClick = f.run) }
        "volume" -> { val n = app.now; val x = acts; Slide(if (app.device == Device.PC) "PC volume" else "Volume", n.volume / 100f, "${n.volume}", m.inside(b), if (b.s("style") == "icon" || skin.family == "soft") "volume" else "") { x.volume((it * 100).roundToInt()) } }
        "slider" -> SoundSlider(b.s("what", "speed"), m.inside(b))
        "eq" -> Equalizer(b, m.inside(b))
        "presets" -> Presets(b, m.inside(b))
        "nav" -> if (!LocalAround.current.nav) Nav(b, m)
        "mini" -> if (!LocalAround.current.player) Mini(m)
        "heading" -> Head(b.s("text"), null, m.inside(b)) { for (e in b.items) fn(e.id)?.let { f -> IconKey(f.icon, f.name, onClick = f.run) } }
        "text" -> { val c = ink.named(b.s("color")) ?: ink.text; val t = fillIn(b.s("text"), app); if (b.s("font") == "body") Read(t, b.f("size", 15f), m.inside(b), c, b.i("lines", 1)) else Say(t, b.f("size", 20f), m.inside(b), c, b.i("lines", 1)) }
        "search" -> { val a = app; SearchLine(if (a.device == Device.PC) "Search the PC" else "Search your music", m.inside(b)) { a.go("search") } }
        "above" -> Above(b.s("mode", "song"), b.items, m.inside(b), b.f("size", 86f))
        "disc" -> Dial(b.s("mode", "song"), m.inside(b))
        "bars" -> Bars(m.inside(b), ink.named(b.s("color")) ?: ink.accent, b.i("count", 16))
        "mark" -> Mark(m.inside(b).size(b.f("size", 30f).dp), ink.named(b.s("color")) ?: ink.accent)
        "themes" -> Swatches(m.inside(b))
        "folders", "songs", "settings", "functions" -> { val list = rememberLists(b); Column(m.inside(b)) { list.short(this@Column) } }
    }
}

/** {title}, {artist}, {folder}, {device} and {bpm} in a design's own texts. */
private fun fillIn(t: String, a: AppState): String = filledIn(t) {
    when (it) { "title" -> a.now.song?.title; "artist" -> a.now.song?.artist; "folder" -> a.now.song?.folder?.substringAfterLast('/'); "device" -> deviceName(a); "bpm" -> if (a.now.bpm > 0) "${a.now.bpm}" else ""; else -> null }
}

@Composable
private fun Scroll(b: Block, m: Modifier) {
    val lists = b.children.map { c -> if (c.type in LISTS && wanted(c)) rememberLists(c) else null }
    val on = b.children.map { wanted(it) }
    LazyColumn(m.fillMaxWidth(), contentPadding = PaddingValues(top = b.f("top").dp, bottom = b.f("bottom", 14f).dp + if (b.b("under")) LocalEdges.current.bottom else 0.dp)) {
        b.children.forEachIndexed { i, c -> if (on[i]) { val l = lists[i]; if (l != null) with(l) { items(c.pad) } else item { Show(c, Modifier.sized(c)) } } }
    }
}

// ---------------------------------------------------------------- the song

/** Pixel's picture. It falls apart from the left as the song goes on, and a finger across it moves through the song. */
@Composable
private fun Dissolve(b: Block, m: Modifier) {
    val a = app; val x = acts; val n = a.now
    val c = cover(n.song)
    val t = ticking(8); val mv = moving()
    val held = rememberHeld()
    val idle = idleCover()
    val cols = Pixels.N
    Canvas(m.fillMaxWidth().clipToBounds().rub("Song position", { n.share(a.clock()) }, double = { x.like() }, move = { held.value = it }, done = { x.seek((it * n.lengthMs).toLong()); held.value = null })) {
        val sq = size.width / cols
        val rows = ceil(size.height / sq - .02f).toInt().coerceAtLeast(6)
        val top = size.height - rows * sq
        val beat = if (a.moving != "off" && n.playing) { mv.value; n.beat * if (a.moving == "soft") .4f else 1f } else 0f
        val px = (c ?: idle).pixels
        val still = b.has("dissolve") && !b.b("dissolve", true)
        Pixels.dissolve(rows, if (still) -1f else held.value ?: n.share(t.value), beat) { col, row, src, alpha -> drawRect(Color(px[src]), Offset(col * sq, top + row * sq), Size(sq + .6f, sq + .6f), alpha) }
    }
}

@Composable
private fun CoverBlock(b: Block, m: Modifier) {
    val a = app; val n = a.now
    val c = if (n.song == null) idleCover() else cover(n.song, true)
    if (a.showLyrics && b.b("lyrics", true)) {
        // On a card the words take exactly the place of the cover.
        if (b.s("style") == "card") BoxWithConstraints(m.inside(b), Alignment.Center) { Words(b, Modifier.size(minOf(maxWidth, maxHeight)), true, 4) } else LyricsBlock(b, m)
        return
    }
    BoxWithConstraints(m.inside(b), Alignment.Center) {
        val d = minOf(maxWidth, maxHeight)
        val shape = b.s("shape", "square")
        if (shape.startsWith("wave")) {
            val waves = shape.drop(4).toIntOrNull() ?: 12
            val mv = moving()
            Canvas(Modifier.size(d)) {
                val turn = (mv.value % 60_000) / 60_000f * 6.2832f
                val on = a.moving != "off" && n.playing
                val path = wavePath(size, waves, .045f + if (on) n.beat * .035f else 0f, turn, 1f)
                clipPath(path) { c?.let { if (it.art != null) fill(it.art) else fill(it.drawn, sharp = true) } }
            }
        } else Picture(c, Modifier.size(d).clip(if (shape == "circle") CircleShape else round(b.f("radius", skin.corner))), pixels = skin.family == "pixel")
    }
}

/** The cover over the whole screen, running out into the ground colour. */
@Composable
private fun Backdrop(b: Block, m: Modifier) {
    val a = app; val i = ink
    val c = if (a.now.song == null) idleCover() else cover(a.now.song, true)
    val mv = moving()
    val share = b.f("share", .62f)
    // The words stand on the cover, so it steps back while they are shown.
    val dark by animateFloatAsState(if (a.showLyrics) .7f else 0f)
    Canvas(m.fillMaxSize().clipToBounds()) {
        // It ends on a whole row of pixels and where the ground colour covers it already; Android shows a thin line there otherwise.
        val h = (size.height * share).roundToInt().toFloat(); val end = (h * .985f).roundToInt().toFloat()
        drawRect(i.ground)
        val zoom = if (a.moving != "off") { val t = (mv.value % 40_000) / 40_000f; 1.04f + .04f * sin(t * 6.2832f) + a.now.beat * .015f } else 1f
        c?.let { val to = androidx.compose.ui.geometry.Rect(0f, 0f, size.width, h); clipRect(0f, 0f, size.width, end) { if (it.art != null) fill(it.art, to, zoom = 1f / zoom) else fill(it.drawn, to, sharp = true) } }
        drawRect(Brush.verticalGradient(0f to i.ground.copy(alpha = .5f), .22f to Color.Transparent, .55f to Color.Transparent, .97f to i.ground, endY = h), size = Size(size.width, h))
        if (dark > 0) drawRect(i.ground, alpha = dark)
    }
}

/** The line being sung, what it means when translations are on, and what follows; null when the song has no words. */
@Composable
fun lyricLines(count: Int = 2): List<String>? {
    val n = app.now
    val l = n.lyrics
    val t = ticking(5)
    if (l != null && l.lines.isNotEmpty()) {
        val i = if (l.synced) l.at(n.position(t.value) + 120).coerceAtLeast(0) else (n.share(t.value) * l.lines.size).toInt().coerceIn(0, l.lines.size - 1)
        return l.lines.drop(i).take(count).flatMapIndexed { k, x -> if (k == 0 && x.translated.isNotEmpty()) listOf(x.text, x.translated) else listOf(x.text) }.take(count)
    }
    if (n.window.isNotEmpty()) return n.window.drop(n.windowAt.coerceIn(0, n.window.size - 1)).take(count)
    return null
}

@Composable
private fun TitleBlock(b: Block, m: Modifier) {
    val a = app; val n = a.now
    val max = b.f("size", 34f)
    val lines = b.i("lines", 1)
    val words = if (a.showLyrics && b.b("lyrics", false)) lyricLines() else null
    Column(m, if (b.s("arrange") == "center") Arrangement.Center else Arrangement.Top) {
        if (words != null) {
            Column(Modifier.tap("Show all lyrics") { a.go("lyrics") }) {
                for ((k, w) in words.withIndex()) Fit(w.ifEmpty { "..." }, max * .65f, max * .34f, color = if (k == 0) ink.text else ink.muted, lh = 1f)
            }
            return@Column
        }
        Fit(n.song?.title ?: if (a.device == Device.PC && !a.link.connected) "PC not reachable" else "Nothing playing", max, b.f("min", max * .5f), Modifier.fillMaxWidth(), lines = maxOf(lines, 2), lh = when (skin.family) { "soft" -> 1.1f; "pixel" -> .84f; else -> 1f },
            tight = b.f("tight"), tallest = (max * lines * 1.12f).dp)
        if (b.b("artist", true)) WithBadges(b.f("sub", 15f), Modifier.padding(top = b.f("subgap", 3f).dp)) {
            Read(n.song?.artist?.ifEmpty { n.song?.album } ?: if (a.needsMusic) "Allow tntron to read your music" else "Pick a folder to start", b.f("sub", 15f))
        }
    }
}

/** The artist, and what extensions show next to it as far as there is room. */
@Composable
fun WithBadges(size: Float, modifier: Modifier, artist: @Composable () -> Unit) = Layout({ artist(); Badges(size) }, modifier) { all, c ->
    var left = c.maxWidth
    val line = ArrayList<Placeable>()
    for (m in all) { if (line.isNotEmpty() && left < 76.dp.roundToPx()) break; val p = m.measure(Constraints(maxWidth = left)); line += p; left -= p.width }
    val h = line.maxOfOrNull { it.height } ?: 0
    layout(c.maxWidth, h) { var x = 0; for (p in line) { p.placeRelative(x, (h - p.height) / 2); x += p.width } }
}

/** A few words that extensions show next to the song. Some can be pressed. */
@Composable
private fun Badges(size: Float) {
    val a = app; val x = acts; if (a.device == Device.PC) return
    for (b in a.extBadges.take(2)) {
        val c = if (b.accent) ink.accent else ink.muted
        Row(Modifier.padding(start = 12.dp).widthIn(max = 150.dp).then(if (b.action.isEmpty()) Modifier else Modifier.tap(b.text.ifEmpty { "Extension" }) { x.extAction(b.ext, b.action, null) }), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
            if (b.icon.isNotEmpty()) Icon(b.icon, c, size = (size * 1.15f).dp)
            if (b.text.isNotEmpty()) { if (skin.family == "disc") Say(b.text, size, color = c, weight = skin.light) else Read(b.text, size, color = c) }
        }
    }
}

/** Large lines of the song's words; a tap opens all of them. */
@Composable
private fun LyricsBlock(b: Block, m: Modifier) = Words(b, m.inside(b), b.s("style") == "card", 2)

@Composable
private fun Words(b: Block, m: Modifier, card: Boolean, count: Int) {
    val a = app; val i = ink
    val words = lyricLines(count)
    val size = b.f("words", if (card) 30f else 43f)
    Column(m.then(if (card) Modifier.clip(round(b.f("radius", skin.corner))).background(i.accent) else Modifier).tap("Show all lyrics") { a.go("lyrics") }.padding(if (card) 20.dp else 4.dp), Arrangement.spacedBy(if (card) 12.dp else 16.dp, Alignment.CenterVertically)) {
        if (words == null) Say("No words for this song yet", size * .7f, color = if (card) i.onAccent else i.muted, lines = 3)
        else for ((k, w) in words.withIndex()) Fit(w.ifEmpty { "..." }, size, size * .55f, color = (if (card) i.onAccent else i.text).copy(alpha = if (k == 0) 1f else .58f), lines = if (card) 2 else 3, lh = 1.08f, tight = if (skin.family == "pixel" || skin.family == "disc") 0f else -.02f)
    }
}

@Composable
private fun TimeBlock(b: Block, m: Modifier) {
    val n = app.now
    val t = ticking(4)
    val size = b.f("size", 14f)
    Row(m.fillMaxWidth(), Arrangement.SpaceBetween) {
        val part = loopText(app)
        for ((k, w) in listOf(clock(n.position(t.value)), part, clock(n.lengthMs)).withIndex()) {
            if (w.isEmpty()) continue
            val c = if (k == 1) ink.accent else ink.text
            if (skin.family == "pixel" || skin.family == "disc") Say(w, size, color = c, lh = 1f) else Read(w, size, color = if (k == 1) c else ink.muted)
        }
    }
}

@Composable
private fun SeekBlock(b: Block, m: Modifier) {
    val a = app; val x = acts; val n = a.now; val i = ink
    val held = rememberHeld()
    val t = ticking(if (b.s("style") == "wave") 20 else 5)
    val mv = moving()
    val touch = m.fillMaxWidth().rub("Song position", { n.share(a.clock()) }, move = { held.value = it }, done = { x.seek((it * n.lengthMs).toLong()); held.value = null })
    val style = b.s("style").ifEmpty { when (skin.family) { "soft" -> "wave"; "pixel" -> "squares"; "disc" -> "ticks"; else -> "line" } }
    Canvas(touch.height(b.f("height", if (style == "wave") 36f else 26f).dp)) {
        val v = held.value ?: n.share(t.value)
        // A part that is being repeated is marked under the line.
        if (n.loopA >= 0 && n.lengthMs > 0) { val s = n.loopA / n.lengthMs.toFloat(); val e = (if (n.loopB > 0) n.loopB else n.position(t.value)) / n.lengthMs.toFloat(); drawRect(i.accent, Offset(s * size.width, size.height - 3.dp.toPx()), Size((e - s).coerceAtLeast(0f) * size.width, 3.dp.toPx()), .6f) }
        when (style) {
            "squares" -> squares(24, v, 0f, i.line, i.accent, 3.dp.toPx())
            "ticks" -> ticks(v, 0f, i.line, i.text)
            "wave" -> {
                val px = 1.dp.toPx(); val mid = size.height / 2; val x0 = v * size.width
                if (x0 + 10 * px < size.width) drawLine(i.line, Offset(x0 + 11 * px, mid), Offset(size.width - 2 * px, mid), 4 * px, StrokeCap.Round)
                val amp = (if (n.playing) 5.2f else 2.4f) * px * if (a.moving != "off") 1 + n.beat * .7f else 1f
                val shift = if (a.moving != "off") (mv.value % 1400) / 1400f * 6.2832f else 0f
                val end = x0 - 7 * px
                if (end > 2 * px) { val p = Path(); var c = 2 * px; p.moveTo(c, mid + amp * sin(c / (26 * px) * 6.2832f - shift)); while (c < end) { c = minOf(c + 2 * px, end); p.lineTo(c, mid + amp * sin(c / (26 * px) * 6.2832f - shift)) }; drawPath(p, i.accent, style = Stroke(4.5f * px, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
                drawRoundRect(i.accent, Offset((x0 - 2.5f * px).coerceIn(0f, size.width - 5 * px), mid - 15 * px), Size(5 * px, 30 * px), CornerRadius(2.5f * px))
            }
            else -> thin(v, 0f, i.line, i.accent)
        }
    }
}

@Composable
private fun KeysBlock(b: Block, m: Modifier) {
    val columns = b.i("columns", 4).coerceIn(1, 12)
    val fns = b.items.mapNotNull { e -> fn(e.id)?.let { e to it } }
    val rows = ArrayList<ArrayList<Pair<Block.Item, Fn>>>()
    var used = columns
    for (f in fns) { if (used + f.first.span > columns) { rows.add(ArrayList()); used = 0 }; rows.last().add(f); used += f.first.span }
    val gap = b.f("gap", skin.gap).dp
    Column(m.inside(b), Arrangement.spacedBy(gap)) {
        for (r in rows) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(gap)) {
            for ((e, f) in r) Key(f.icon, e.label ?: f.label, Modifier.weight(e.span.toFloat()), f.on, e.hot || f.hot, if (b.b("notes")) f.note else "", if (e.size > 0) e.size else b.f("tall"), px = if (e.hot && f.label.isEmpty()) 4.5f else 2.5f, name = f.name, onClick = f.run)
        }
    }
}

@Composable
private fun ButtonsBlock(b: Block, m: Modifier) {
    val i = ink
    when (b.s("style", "row")) {
        // Three soft shapes that push each other aside when pressed.
        "group" -> Row(m.inside(b).fillMaxWidth().height(b.f("size", 92f).dp), Arrangement.spacedBy(8.dp)) {
            for (e in b.items) fn(e.id)?.let { f ->
                val main = e.id == "play"
                val r by animateFloatAsState(if (main) (if (f.icon == "pause") 46f else 30f) else 28f)
                Box(Modifier.weight(if (main) 1.75f else 1f).fillMaxHeight().clip(RoundedCornerShape(r.dp)).background(if (main) i.accent else i.soft).tap(f.name, onClick = f.run), Alignment.Center) { Icon(f.icon, if (main) i.onAccent else i.onSoft, size = if (main) 40.dp else 32.dp) }
            }
        }
        "tray" -> Row(m.inside(b).fillMaxWidth().height(64.dp).clip(CircleShape).background(i.named(b.s("color")) ?: i.key).padding(horizontal = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            for (e in b.items) fn(e.id)?.let { f -> IconKey(f.icon, f.name, on = f.on, bare = true, onClick = f.run) }
        }
        // A round play button in the middle of smaller ones.
        "round" -> Row(m.inside(b).fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            for (e in b.items) fn(e.id)?.let { f ->
                if (e.id == "play") { val d = b.f("size", 68f); Box(Modifier.size(d.dp).clip(CircleShape).background(i.accent).tap(f.name, onClick = f.run), Alignment.Center) { Icon(f.icon, i.onAccent, size = (d * .44f).dp) } }
                else IconKey(f.icon, f.name, on = f.on, size = 46f, onClick = f.run)
            }
        }
        else -> Row(m.inside(b), Arrangement.spacedBy(b.f("gap", 8f).dp), Alignment.CenterVertically) { for (e in b.items) fn(e.id)?.let { f -> IconKey(f.icon, f.name, on = f.on, onClick = f.run) } }
    }
}

// ---------------------------------------------------------------- getting around

@Composable
private fun Nav(b: Block, m: Modifier) {
    val a = app; val i = ink; val s = skin; val e = LocalEdges.current
    val pages = if (b.items.isNotEmpty()) b.items.mapNotNull { a.layout?.page(it.id) } else a.layout?.pages?.filter { it.nav } ?: emptyList()
    val here = a.page.let { p -> if (pages.any { it.id == p }) p else if (a.layout?.page(p) == null) a.pages.lastOrNull { q -> pages.any { it.id == q } } ?: "" else "" }
    if (b.s("style") == "rail") {
        Column(m.fillMaxHeight().width(104.dp).background(i.key).padding(top = e.top + 26.dp, start = e.left), Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally) { for (p in pages) NavItem(p, p.id == here) { a.go(p.id) } }
        return
    }
    when (s.family) {
        "pixel" -> Row(m.fillMaxWidth().background(i.ground).padding(top = 3.dp, bottom = if (e.keys) e.bottom else 0.dp)) {
            val more = if (e.keys) 0.dp else e.bottom
            for (p in pages) Column(Modifier.weight(1f).height(62.dp + more).background(if (p.id == here) i.text else i.ground).tap(on = p.id == here) { a.go(p.id) }.padding(bottom = more / 2), Arrangement.spacedBy(7.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                val c = if (p.id == here) i.ground else i.muted
                Icon(p.icon, c); Say(p.label, 20f, color = c, lh = 1f)
            }
        }
        "disc" -> Row(m.fillMaxWidth().padding(start = 20.dp, end = 10.dp).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            for (p in pages) if (p.id != "set") Box(Modifier.fillMaxHeight().tap(on = p.id == here) { a.go(p.id) }.padding(end = 12.dp), Alignment.CenterStart) {
                Say(p.label, 26f, Modifier.drawBehind { if (p.id == here) drawRect(i.text, Offset(0f, size.height + 1.dp.toPx()), Size(size.width, 3.dp.toPx())) }, if (p.id == here) i.text else i.muted, weight = s.light)
            }
            Spacer(Modifier.weight(1f))
            pages.firstOrNull { it.id == "set" }?.let { p -> IconKey(p.icon, p.label, on = p.id == here, tint = if (p.id == here) i.ground else i.muted) { a.go(p.id) } }
        }
        "cover" -> Row(m.padding(bottom = e.bottom.coerceAtLeast(12.dp) + 4.dp).height(58.dp).clip(CircleShape).background(Color(mix(i.ground.toInt(), .72f, i.text.toInt())).copy(alpha = .94f)).padding(horizontal = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            for (p in pages) Box(Modifier.size(58.dp, 46.dp).clip(CircleShape).background(if (p.id == here) i.accent else Color.Transparent).tap(p.label, p.id == here) { a.go(p.id) }, Alignment.Center) { Icon(p.icon, if (p.id == here) i.onAccent else i.text, size = 23.dp) }
        }
        "soft" -> Row(m.fillMaxWidth().background(i.key).height(72.dp + e.bottom).padding(start = 10.dp, end = 10.dp, bottom = e.bottom), verticalAlignment = Alignment.CenterVertically) { for (p in pages) NavItem(p, p.id == here, Modifier.weight(1f)) { a.go(p.id) } }
        else -> Row(m.fillMaxWidth().height(58.dp + e.bottom).padding(bottom = e.bottom), verticalAlignment = Alignment.CenterVertically) {
            for (p in pages) Column(Modifier.weight(1f).fillMaxHeight().tap(on = p.id == here) { a.go(p.id) }, Arrangement.spacedBy(5.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                val c = if (p.id == here) i.accent else i.muted
                Icon(p.icon, c, size = 22.dp); Read(p.label, 12f, color = c)
            }
        }
    }
}

@Composable
private fun NavItem(p: PageSpec, on: Boolean, m: Modifier = Modifier, go: () -> Unit) {
    val i = ink
    Column(m.tap(on = on, onClick = go).padding(vertical = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(62.dp, 32.dp).clip(CircleShape).background(if (on) i.soft else Color.Transparent), Alignment.Center) { Icon(p.icon, if (on) i.onSoft else i.muted) }
        Read(p.label, 13f, color = if (on) i.text else i.muted, weight = FontWeight.SemiBold)
    }
}

/** The song that plays, small, above everything else. */
@Composable
fun Mini(m: Modifier = Modifier, last: Boolean = false) {
    val a = app; val x = acts; val i = ink; val s = skin; val n = a.now
    val song = n.song ?: return
    val c = cover(song)
    val e = if (last) LocalEdges.current.bottom else 0.dp
    val sub = if (a.device == Device.PC) "On ${a.link.label}" else song.artist
    val open = { a.go("now") }
    val play = if (n.playing) "pause" else "play"; val name = if (n.playing) "Pause" else "Play"
    when (s.family) {
        "pixel" -> Row(m.fillMaxWidth().background(i.line).padding(bottom = e).height(66.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).fillMaxHeight().tap(onClick = open), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Picture(c, Modifier.size(66.dp)); Column(Modifier.weight(1f)) { Say(song.title, 25f); Read(sub, 14f) } }
            IconKey(play, name) { x.toggle() }; IconKey("next", "Next song") { x.next() }; Spacer(Modifier.width(6.dp))
        }
        "disc" -> Box(m.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = e + 14.dp, top = 6.dp)) {
            Row(Modifier.fillMaxWidth().height(58.dp).clip(CircleShape).background(i.text), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).fillMaxHeight().tap(onClick = open).padding(start = 7.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) { Picture(c, Modifier.size(44.dp).clip(CircleShape)); Say(song.title, 27f, Modifier.weight(1f), i.ground) }
                IconKey(play, name, tint = i.ground, size = 48f) { x.toggle() }; IconKey("next", "Next song", tint = i.ground, size = 48f) { x.next() }; Spacer(Modifier.width(8.dp))
            }
        }
        "soft" -> Row(m.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = e + 10.dp).height(72.dp).clip(CircleShape).background(i.second).padding(start = 10.dp, end = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f).fillMaxHeight().tap(onClick = open), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Picture(c, Modifier.size(52.dp).clip(Waves(8, .06f))); Column(Modifier.weight(1f)) { Read(song.title, 17f, color = i.onSecond, weight = FontWeight.SemiBold); Read(sub, 14f, color = i.onSecond.copy(alpha = .86f)) } }
            Box(Modifier.size(48.dp).clip(CircleShape).background(i.onSecond).tap(name) { x.toggle() }, Alignment.Center) { Icon(play, i.second) }
            IconKey("next", "Next song", bare = true, tint = i.onSecond) { x.next() }
        }
        "cover" -> Row(m.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = e + 8.dp).height(58.dp).clip(CircleShape).background(i.accent).padding(start = 8.dp, end = 8.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f).fillMaxHeight().tap(onClick = open), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) { Picture(c, Modifier.size(43.dp).clip(CircleShape)); Column(Modifier.weight(1f)) { Say(song.title, 13.5f, color = i.onAccent); Read(sub, 13f, color = i.onAccent) } }
            IconKey(play, name, tint = i.onAccent, size = 44f) { x.toggle() }; IconKey("next", "Next song", tint = i.onAccent, size = 44f) { x.next() }
        }
        else -> Row(m.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = e + if (last) 8.dp else 0.dp).height(60.dp).clip(round(12f)).background(i.key).border(1.dp, i.line, round(12f)).padding(start = 9.dp, end = 6.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f).fillMaxHeight().tap(onClick = open), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) { Picture(c, Modifier.size(42.dp).clip(round(6f))); Column(Modifier.weight(1f)) { Say(song.title, 14.5f); Read(sub, 13f) } }
            IconKey(play, name) { x.toggle() }; IconKey("next", "Next song") { x.next() }
        }
    }
}

@Composable
private fun SearchLine(hint: String, m: Modifier, go: () -> Unit) {
    val s = skin; val i = ink
    Row(m.fillMaxWidth().padding(horizontal = if (s.family == "pixel") 0.dp else s.side.dp).height(when (s.family) { "pixel" -> 56.dp; "panels" -> 42.dp; else -> 54.dp }).clip(round(if (s.family == "pixel") 0f else 99f)).background(if (s.family == "panels") Color.Transparent else i.key).then(if (s.family == "panels") Modifier.border(1.dp, i.line, CircleShape) else Modifier).tap(onClick = go).padding(horizontal = if (s.family == "panels") 14.dp else 18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon("search", i.muted, size = if (s.family == "panels") 18.dp else 23.dp); if (s.family == "pixel" || s.family == "disc") Say(hint, 23f, color = i.muted) else Read(hint, if (s.family == "panels") 14f else 16f)
    }
}

// ---------------------------------------------------------------- sound

@Composable
fun SoundSlider(what: String, m: Modifier = Modifier) {
    val n = app.now; val x = acts; val s = n.sound
    when (what) {
        "pitch" -> Slide("Pitch", (s.pitch + 12) / 24, signed(s.pitch), m, if (skin.family == "soft") "lyrics" else "", .5f, 24) { x.sound(s.copy(pitch = (it * 24 - 12).roundToInt().toFloat())) }
        "spatial" -> Slide("8D turns", if (s.spatial) (s.spatialHz - .02f) / .38f else 0f, if (s.spatial) fmt("%.2f a second", s.spatialHz) else "Off", m, if (skin.family == "soft") "swap" else "") { x.sound(s.copy(spatial = it > .02f, spatialHz = ((.02f + it * .38f) * 100).roundToInt() / 100f)) }
        "volume" -> Slide("Volume", n.volume / 100f, "${n.volume}", m, if (skin.family == "soft") "volume" else "") { x.volume((it * 100).roundToInt()) }
        // From half to double speed in steps of 0.05; one is where the coloured part starts.
        else -> Slide("Speed", (s.speed - .5f) / 1.5f, fmt("%.2f", s.speed), m, if (skin.family == "soft") "speed" else "", if (skin.family == "pixel") 0f else 1 / 3f, 30) { x.sound(s.copy(speed = ((.5f + it * 1.5f) * 20).roundToInt() / 20f)) }
    }
}

@Composable
private fun Equalizer(b: Block, m: Modifier) {
    val n = app.now; val x = acts; val i = ink; val s = skin
    val names = listOf("Bass", "Mid", "Treble")
    val h = b.f("tall", 236f)
    Row(m.fillMaxWidth().padding(horizontal = if (s.family == "pixel") 0.dp else s.side.dp), Arrangement.spacedBy(if (s.family == "pixel") 3.dp else 12.dp)) {
        for (k in 0..2) {
            val db = n.sound.eq[k]
            val v = (db + 12) / 24f
            val touch = Modifier.rub(names[k], { v }, vertical = true, steps = 24, move = { x.sound(n.sound.withBand(k, (it * 24 - 12).roundToInt())) }, done = { x.sound(n.sound.withBand(k, (it * 24 - 12).roundToInt())) })
            Column(Modifier.weight(1f), Arrangement.spacedBy(if (s.family == "pixel") 0.dp else 8.dp), Alignment.CenterHorizontally) {
                if (s.family == "pixel") {
                    Say(signed(db), 26f, Modifier.padding(vertical = 5.dp), lh = 1f)
                    Canvas(touch.fillMaxWidth().height(h.dp)) { val g = 3.dp.toPx(); val r = 12; val sh = (size.height - g * (r - 1)) / r; for (j in 0 until r) drawRect(if (r - 1 - j < (v * r).roundToInt()) i.accent else i.key, Offset(0f, j * (sh + g)), Size(size.width, sh)) }
                    Say(names[k], 26f, Modifier.padding(vertical = 5.dp), lh = 1f)
                } else if (s.family == "soft") {
                    Box(touch.fillMaxWidth().height(h.dp).clip(RoundedCornerShape(26.dp)).drawBehind { drawRect(i.line); val y = size.height * (1 - v); drawRect(i.soft, Offset(0f, y), Size(size.width, size.height - y)); drawRoundRect(i.accent, Offset(0f, (y - 3.dp.toPx()).coerceIn(0f, size.height - 6.dp.toPx())), Size(size.width, 6.dp.toPx()), CornerRadius(3.dp.toPx())) }, Alignment.BottomCenter) { Say(signed(db), 24f, Modifier.padding(bottom = 14.dp), i.onSoft) }
                    Read(names[k], 15f, color = i.text, weight = FontWeight.SemiBold)
                } else if (s.family == "cover") {
                    Read(signed(db), 14f, color = i.text)
                    Canvas(touch.width(58.dp).height(h.dp).clip(RoundedCornerShape(20.dp))) { drawRect(i.line); val y = size.height * (1 - v); drawRect(i.accent, Offset(0f, y), Size(size.width, size.height - y)) }
                    Read(names[k], 14f, color = i.text)
                } else {
                    Read(signed(db), 14f)
                    Canvas(touch.width(44.dp).height(h.dp)) { val w = 9.dp.toPx(); val r = CornerRadius(w / 2); val cx = (size.width - w) / 2; drawRoundRect(i.line, Offset(cx, 0f), Size(w, size.height), r); val y = (size.height * (1 - v)).coerceIn(9.dp.toPx(), size.height - 9.dp.toPx()); drawRoundRect(i.accent, Offset(cx, y), Size(w, size.height - y), r); drawCircle(i.text, 9.dp.toPx(), Offset(size.width / 2, y)) }
                    Read(names[k], 14f, color = i.text)
                }
            }
        }
    }
}

@Composable
fun Presets(b: Block?, m: Modifier = Modifier) {
    val n = app.now; val x = acts
    val list = Sound.PRESETS
    if (skin.family == "pixel" && b?.s("style") != "chips") Keys(3, list.size, m) { k, w -> Key("", list[k].short, w, hot = n.sound.preset == list[k].name, height = b?.f("tall", 56f) ?: 56f) { x.sound(n.sound.withPreset(list[k].name)) } }
    else Chips(m) { for (p in list) Chip(p.short, icon = if (skin.family == "soft" && n.sound.preset == p.name) "check" else "", on = n.sound.preset == p.name) { x.sound(n.sound.withPreset(p.name)) } }
}

/** Every theme as a small dot on its own ground. */
@Composable
fun Swatches(m: Modifier = Modifier) {
    val a = app; val x = acts; val i = ink
    Column(m.fillMaxWidth().padding(horizontal = skin.side.dp), Arrangement.spacedBy(10.dp)) {
        for (r in a.themes.chunked(6)) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            for (t in r) {
                val on = a.colours == "theme:${t.slug}"
                Box(Modifier.size(44.dp).clip(round(if (skin.family == "pixel") 0f else 12f)).background(Color(t.base)).border(if (on) 2.5.dp else 1.dp, if (on) i.text else i.line, round(if (skin.family == "pixel") 0f else 12f)).tap(t.label, on) { x.colours("theme:${t.slug}") }, Alignment.Center) {
                    Box(Modifier.size(18.dp).clip(round(if (skin.family == "pixel") 0f else 99f)).background(Color(t.accent)))
                }
            }
            repeat(6 - r.size) { Spacer(Modifier.size(44.dp)) }
        }
    }
}
