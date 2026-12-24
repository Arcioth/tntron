package com.arcioth.tntron.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.arcioth.tntron.core.Block
import com.arcioth.tntron.core.fmt

// What extensions put on the screen, in the look of the active design. The same Lua draws wide pages on the PC.

/** One line of an extension's list: a key with a name on it, maybe with a second small key behind it. */
private class Entry(val main: Block, val end: Block?)

private fun entry(w: Block): Entry? {
    fun plain(b: Block) = b.type == "button" && !b.b("accent")
    if (plain(w) && w.s("label").length > 14) return Entry(w, null)
    val c = if (w.type == "row") w.children else return null
    return if (c.size in 1..2 && c.all { it.type == "button" } && c[0].s("label").length > 18 && c.getOrNull(1)?.let { it.s("icon").isNotEmpty() && it.s("label").length <= 10 } != false) Entry(c[0], c.getOrNull(1)) else null
}

/** All widgets of a page or a panel. Keys with long names that follow each other become a list. */
fun LazyListScope.widgets(ext: String, list: List<Block>) {
    val seen = HashMap<String, Int>()
    val lines = list.map(::entry)
    list.forEachIndexed { k, w ->
        val id = w.type + ":" + w.s("id"); val nth = seen.merge(id, 1, Int::plus)
        val e = lines[k]
        val before = lines.getOrNull(k - 1) != null; val after = lines.getOrNull(k + 1) != null
        item("$ext/$id/$nth") { if (e != null && (before || after || e.end != null)) EntryLine(ext, e, !before, !after) else Widget(ext, w) }
    }
}

@Composable
private fun EntryLine(ext: String, e: Entry, first: Boolean, last: Boolean) {
    val x = acts; val w = e.main
    Line(w.s("label"), icon = w.s("icon"), on = w.b("active"), first = first, last = last, height = 58f, lines = 2,
        end = e.end?.let { b -> { IconKey(iconName(b.s("icon")), b.s("label"), bare = true) { x.extAction(ext, b.s("id"), null) } } }) { x.extAction(ext, w.s("id"), null) }
}

/** [inside] is for things in a row, a grid or a card: those have the distance to the edge already. */
@Composable
fun Widget(ext: String, w: Block, m: Modifier = Modifier, inside: Boolean = false) {
    val x = acts; val i = ink; val s = skin; val pixel = s.family == "pixel"
    val side = if (inside) m else m.padding(horizontal = s.side.dp, vertical = 5.dp)
    when (w.type) {
        "heading" -> if (inside) Say(w.s("text"), when (s.family) { "pixel" -> 24f; "disc" -> 28f; else -> 16f }, m, lines = 2) else Label(w.s("text"), m)
        "text" -> Read(w.s("text"), if (s.family == "disc") 23f else 15f, side, if (w.b("muted")) i.muted else i.text, lines = 30, lh = 1.4f)
        "badge" -> Row(side) {
            Row(Modifier.clip(round(if (pixel) 0f else 99f)).background(if (w.b("accent")) i.accent else i.key).padding(12.dp, 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                if (w.s("icon").isNotEmpty()) Icon(w.s("icon"), if (w.b("accent")) i.onAccent else i.text, size = 16.dp)
                Read(w.s("text"), 14f, color = if (w.b("accent")) i.onAccent else i.text)
            }
        }
        "row" -> Beside(ext, w.children, m)
        "grid" -> Cards(ext, w.children, w.i("columns", 2), m)
        "button" -> Word(ext, w, if (inside) m else m.fillMaxWidth().padding(horizontal = if (pixel) 0.dp else s.side.dp, vertical = 4.dp))
        "toggle" -> { val on = w.b("value"); Line(w.s("label"), height = 60f, lines = 3, end = { Toggle(on, w.s("label")) { x.extAction(ext, w.s("id"), it) } }) { x.extAction(ext, w.s("id"), !on) } }
        "slider" -> {
            val lo = w.f("min"); val hi = w.f("max", 1f); val step = w.f("step", 1f).coerceAtLeast(.0001f); val span = (hi - lo).coerceAtLeast(.0001f)
            val v = w.f("value"); val unit = w.s("unit")
            val shown = (if (step >= 1) "${Math.round(v)}" else fmt("%.2f", v)) + if (unit.isEmpty()) "" else " $unit"
            Slide(w.s("label"), (v - lo) / span, shown, m.padding(vertical = 7.dp), if (s.family == "soft") "sliders" else "", steps = (span / step).let { if (it <= 200) Math.round(it) else 0 }) { x.extAction(ext, w.s("id"), (lo + Math.round(it * span / step) * step).toDouble()) }
        }
        "progress" -> Column(side) {
            if (w.s("label").isNotEmpty()) Read(w.s("label"), 14f, Modifier.padding(bottom = 6.dp), i.text)
            Row(Modifier.fillMaxWidth().height(if (pixel) 14.dp else 8.dp).clip(round(if (pixel) 0f else 99f)).background(i.line)) { Box(Modifier.fillMaxHeight().fillMaxWidth((w.f("value") / w.f("max", 1f).coerceAtLeast(.0001f)).coerceIn(0f, 1f)).background(i.accent)) }
        }
        "input" -> Input(ext, w, m)
        "visualizer" -> Scene(w.s("mode", "bars"), side.fillMaxWidth().height(if (inside) 100.dp else 190.dp))
        "card" -> Card(ext, w, if (inside || !pixel) side else m.padding(vertical = 4.dp))
    }
}

@Composable
private fun Card(ext: String, w: Block, m: Modifier) {
    val x = acts; val i = ink; val s = skin; val shape = round(s.corner.coerceAtMost(24f)); val on = w.b("active")
    val c = if (on) i.onSoft else i.text; val quiet = if (on) i.onSoft.copy(alpha = .8f) else i.muted
    Column(m.fillMaxWidth().clip(shape).background(if (on) i.soft else i.key).then(if (w.b("accent")) Modifier.border(2.dp, i.accent, shape) else Modifier).then(if (w.s("id").isNotEmpty()) Modifier.tap { x.extAction(ext, w.s("id"), null) } else Modifier).padding(15.dp), Arrangement.spacedBy(4.dp)) {
        if (w.s("eyebrow").isNotEmpty()) Read(w.s("eyebrow"), 12.5f, color = quiet)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            if (w.s("icon").isNotEmpty()) Icon(w.s("icon"), if (on) c else i.accent, size = 20.dp, px = 2f)
            Say(w.s("title"), if (s.family == "pixel") 25f else if (s.family == "disc") 31f else 16.5f, Modifier.weight(1f), c, 2)
            if (w.s("badge").isNotEmpty()) Read(w.s("badge"), 13f, color = if (on) c else i.accent)
        }
        if (w.s("subtitle").isNotEmpty()) Read(w.s("subtitle"), 14f, color = quiet, lines = 4)
        for (ch in w.children) Widget(ext, ch, Modifier.fillMaxWidth(), true)
    }
}

/** A line to type in, with its key behind it. */
@Composable
private fun Input(ext: String, w: Block, m: Modifier) {
    val x = acts; val s = skin; val id = w.s("id"); val value = w.s("value")
    var t by remember(id) { mutableStateOf(value) }
    // The answer to an earlier letter must not take back what was typed since.
    val typed = remember(id) { HashSet<String>() }
    LaunchedEffect(value) { if (value != t && value !in typed) t = value }
    val submit = w.s("submit_action").ifEmpty { id }
    val done = { typed.clear(); x.extAction(ext, submit, t) }
    Column(m.padding(vertical = 6.dp)) {
        if (w.s("label").isNotEmpty()) Read(w.s("label"), 14f, Modifier.padding(start = s.side.dp, end = s.side.dp, bottom = 7.dp), ink.text)
        Row(horizontalArrangement = Arrangement.spacedBy(if (s.family == "pixel") s.gap.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(t, w.s("placeholder"), Modifier.weight(1f), icon = "", done = done) { t = it; typed.add(it); x.extAction(ext, id, it) }
            if (w.s("submit_label").isNotEmpty()) Word("", w.s("submit_label"), false, true, if (s.family == "pixel") Modifier else Modifier.padding(end = s.side.dp), if (s.family == "pixel") 62f else 0f, done)
        }
    }
}

@Composable
private fun Word(ext: String, w: Block, m: Modifier) { val x = acts; Word(w.s("icon"), w.s("label"), w.b("active"), w.b("accent"), m) { x.extAction(ext, w.s("id"), null) } }

/** A key as wide as the word on it. */
@Composable
private fun Word(icon: String, label: String, on: Boolean, hot: Boolean, modifier: Modifier = Modifier, height: Float = 0f, onClick: () -> Unit) {
    val s = skin; val i = ink; val pixel = s.family == "pixel"; val disc = s.family == "disc"
    val lit = hot || (on && !pixel)
    val c = if (!lit) i.text else if (disc) i.ground else i.onAccent
    val shape = when (s.family) { "pixel" -> RectangleShape; "disc" -> CircleShape; "soft" -> RoundedCornerShape(if (lit) 17.dp else 26.dp); else -> round(minOf(s.corner, 14f)) }
    val h = if (height > 0) height else when (s.family) { "panels", "cover" -> 46f; else -> 52f }
    Box(modifier.height(h.dp).clip(shape).background(if (!lit) i.key else if (disc) i.text else i.accent).tap(if (label.isEmpty()) icon else null, on.takeIf { it }, onClick = onClick), Alignment.Center) {
        Row(Modifier.padding(horizontal = 14.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            if (icon.isNotEmpty()) Icon(icon, c, size = 20.dp, px = 2f)
            if (label.isNotEmpty()) { if (pixel || disc) Say(label, if (disc) 25f else 21f, Modifier.weight(1f, false), c, lh = 1f) else Read(label, 14.5f, Modifier.weight(1f, false), c, weight = FontWeight.SemiBold) }
        }
        if (on && !lit) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(8.dp).background(i.accent))
    }
}

private val SMALL = setOf("button", "badge", "heading", "text")

/** Things side by side. What needs a line of its own gets one. */
@Composable
private fun Beside(ext: String, list: List<Block>, m: Modifier) = Column(m.fillMaxWidth()) {
    var from = 0
    while (from < list.size) {
        var to = from
        while (to < list.size && list[to].type in SMALL) to++
        if (to > from) Flow(ext, list.subList(from, to)) else Widget(ext, list[to++])
        from = to
    }
}

/** Where the lines begin when things of these widths wrap at [room]. */
internal fun wrap(widths: IntArray, gap: Int, room: Int): List<IntRange> {
    val out = ArrayList<IntRange>(); var from = 0; var sum = 0
    for (k in widths.indices) {
        if (k > from && sum + gap + widths[k] > room) { out.add(from until k); from = k; sum = 0 }
        sum += widths[k] + if (k > from) gap else 0
    }
    if (widths.isNotEmpty()) out.add(from..widths.lastIndex)
    return out
}

/** The same number of lines, but none of them much shorter than the others. */
internal fun balanced(widths: IntArray, gap: Int, room: Int): List<IntRange> {
    val lines = wrap(widths, gap, room); if (lines.size < 2) return lines
    var lo = widths.max(); var hi = room
    while (lo < hi) { val mid = (lo + hi) / 2; if (wrap(widths, gap, mid).size <= lines.size) hi = mid else lo = mid + 1 }
    return wrap(widths, gap, lo)
}

/** Keys and words one after the other. What does not fit goes into the next line, and keys fill their line to the end. */
@Composable
private fun Flow(ext: String, list: List<Block>) {
    val s = skin; val pixel = s.family == "pixel"
    val key = list.map { it.type == "button" }; val word = list.map { it.type == "heading" || it.type == "text" }
    val around = if (pixel) Modifier.padding(vertical = (s.gap / 2).dp) else Modifier.padding(horizontal = s.side.dp, vertical = (s.gap / 2).dp)
    Layout({
        list.forEachIndexed { k, w -> Box(if (pixel && !key[k]) Modifier.padding(start = s.side.dp, end = if (word[k] || word.any { it }) s.side.dp else 0.dp) else Modifier, propagateMinConstraints = true) { Widget(ext, w, inside = true) } }
    }, around.fillMaxWidth()) { all, c ->
        val gap = (if (pixel && key.none { it }) 0f else s.gap).dp.roundToPx(); val room = c.maxWidth
        val want = IntArray(all.size) { all[it].maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(room) }
        // A long name next to a short key: the name is cut, the key stays beside it.
        val rest = want.sum() + gap * (want.size - 1)
        if (rest > room && want.size in 2..3) { val long = want.indices.maxBy { want[it] }; val others = rest - want[long]; if (key[long] && others <= room * .42f) want[long] = room - others }
        // A heading that does not fit beside all of its keys stands above them.
        val total = want.sum() + gap * (want.size - 1)
        val lines = if (key.all { it }) balanced(want, gap, room)
            else if (word[0] && want.size > 2 && total > room) { val more = want.copyOfRange(1, want.size); listOf(0..0) + (if (key.drop(1).all { it }) balanced(more, gap, room) else wrap(more, gap, room)).map { it.first + 1..it.last + 1 } }
            else wrap(want, gap, room)
        val put = ArrayList<Triple<androidx.compose.ui.layout.Placeable, Int, Int>>(); var y = 0
        lines.forEachIndexed { n, r ->
            val free = room - r.sumOf { want[it] } - gap * (r.last - r.first)
            val grow = r.filter { word[it] }.ifEmpty { r.filter { key[it] } }
            var x = 0; var left = free
            val line = r.map { k ->
                val more = if (k !in grow) 0 else if (k == grow.last()) left else free / grow.size; left -= more
                val p = all[k].measure(Constraints(minWidth = if (k in grow) want[k] + more else 0, maxWidth = want[k] + more)); val at = x
                x += want[k] + more + gap; p to at
            }
            val h = line.maxOf { it.first.height }
            for ((p, at) in line) put.add(Triple(p, at, y + (h - p.height) / 2))
            y += h + if (n < lines.lastIndex) maxOf(gap, if (pixel && key.none { it }) 8.dp.roundToPx() else 0) else 0
        }
        layout(room, y) { for ((p, x, at) in put) p.place(x, at) }
    }
}

/** Cards in columns, as many as there is room for. The last row fills up, and cards in a row are equally high. */
@Composable
private fun Cards(ext: String, list: List<Block>, columns: Int, m: Modifier) {
    val s = skin
    Layout({ for (w in list) Box(propagateMinConstraints = true) { Widget(ext, w, inside = true) } }, m.fillMaxWidth().padding(horizontal = if (s.family == "pixel") 0.dp else s.side.dp, vertical = 4.dp)) { all, c ->
        val gap = s.gap.dp.roundToPx(); val room = c.maxWidth
        val n = columns.coerceIn(1, ((room + gap) / (150.dp.roundToPx() + gap)).coerceAtLeast(1))
        val put = ArrayList<Triple<androidx.compose.ui.layout.Placeable, Int, Int>>(); var y = 0
        for (r in all.chunked(n)) {
            val w = (room - gap * (r.size - 1)) / r.size
            val h = r.maxOf { it.maxIntrinsicHeight(w) }
            val line = r.map { it.measure(Constraints(minWidth = w, maxWidth = w, minHeight = h)) }
            line.forEachIndexed { k, p -> put.add(Triple(p, k * (w + gap), y)) }
            y += line.maxOf { it.height } + gap
        }
        layout(room, (y - gap).coerceAtLeast(0)) { for ((p, x, at) in put) p.place(x, at) }
    }
}
