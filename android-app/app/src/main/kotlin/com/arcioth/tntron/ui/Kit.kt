package com.arcioth.tntron.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arcioth.tntron.core.Song
import com.arcioth.tntron.core.clock

// The parts every page is made of. Each one knows how it looks in every design family.

fun round(r: Float): Shape = if (r <= 0) RectangleShape else if (r >= 99) CircleShape else RoundedCornerShape(r.dp)

/** The top of a page: its name, a way back, and one or two buttons. */
@Composable
fun Head(title: String, back: (() -> Unit)? = null, modifier: Modifier = Modifier, end: @Composable RowScope.() -> Unit = {}) {
    val s = skin
    Row(modifier.fillMaxWidth().padding(start = if (back != null) (s.side - 8).dp else s.side.dp, end = (s.side - 8).dp, top = 4.dp, bottom = s.headGap.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) { IconKey("left", "Back", onClick = back); Spacer(Modifier.width(6.dp)) }
        Fit(title, if (back != null) s.head * .74f else s.head, 20f, Modifier.weight(1f), tight = if (s.family == "soft") -.03f else 0f)
        end()
    }
}

/** A button that is only an icon. */
@Composable
fun IconKey(icon: String, name: String, modifier: Modifier = Modifier, on: Boolean = false, hot: Boolean = false, size: Float = 0f, bare: Boolean = false, tint: Color? = null, onClick: () -> Unit) {
    val s = skin; val i = ink
    when (s.family) {
        "pixel" -> Box(modifier.size((if (size > 0) size else 46f).dp).then(if (hot) Modifier.background(i.accent) else Modifier).tap(name, on, onClick = onClick), Alignment.Center) {
            Icon(icon, tint ?: if (hot) i.onAccent else i.text)
            if (on) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(9.dp).background(i.accent))
        }
        "soft" -> {
            val r by animateFloatAsState(if (on) .33f else .5f)
            val d = if (size > 0) size else 48f
            Box(modifier.size(d.dp).clip(RoundedCornerShape((d * r).dp)).background(if (hot) i.accent else if (on) i.second else if (bare) Color.Transparent else i.key).tap(name, on, onClick = onClick), Alignment.Center) {
                Icon(icon, tint ?: if (hot) i.onAccent else if (on) i.onSecond else i.text, size = (d / 2).dp)
            }
        }
        else -> {
            val d = if (size > 0) size else 42f
            val fill = if (hot || (on && s.family == "disc")) i.text.takeIf { s.family == "disc" } ?: i.accent else Color.Transparent
            Box(modifier.size(d.dp).clip(CircleShape).background(fill).tap(name, on, onClick = onClick), Alignment.Center) {
                Icon(icon, tint ?: if (hot || (on && s.family == "disc")) (if (s.family == "disc") i.ground else i.onAccent) else if (on) i.accent else i.text, size = (d * .54f).dp)
            }
        }
    }
}

/** A big key with an icon and a word: Pixel's keys, Android's tiles, the cards of Panels and Cover. */
@Composable
fun Key(icon: String, label: String, modifier: Modifier = Modifier, on: Boolean = false, hot: Boolean = false, note: String = "", height: Float = 0f, px: Float = 2.5f, enabled: Boolean = true, name: String? = null, small: Boolean = false, onClick: () -> Unit) {
    val s = skin; val i = ink
    // Three or more side by side: the word goes under the icon.
    if (small && icon.isNotEmpty() && (s.family == "soft" || s.family == "disc")) {
        val lit = on || hot; val disc = s.family == "disc"
        val c = if (!lit) i.text else if (disc) i.ground else i.onAccent
        Column(modifier.height(76.dp).clip(RoundedCornerShape(if (lit) 20.dp else 28.dp)).background(if (!lit) i.key else if (disc) i.text else i.accent).tap(name, on, enabled, onClick = onClick), Arrangement.spacedBy(if (disc) 5.dp else 7.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Icon(icon, c)
            if (disc) Say(label, 23f, color = c, lh = 1f) else Read(label, 14f, color = c, weight = FontWeight.SemiBold)
        }
        return
    }
    when (s.family) {
        "pixel" -> Box(modifier.height((if (height > 0) height else 88f).dp).background(if (hot) i.accent else i.key).tap(name ?: label.ifEmpty { null }, on, enabled, onClick = onClick), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (icon.isNotEmpty()) Icon(icon, if (hot) i.onAccent else i.text, px = px)
                if (label.isNotEmpty()) Say(label, s.label, Modifier.padding(horizontal = 4.dp), if (hot) i.onAccent else i.text, lh = 1f, align = TextAlign.Center)
            }
            if (on && !hot) Box(Modifier.align(Alignment.TopEnd).padding(9.dp).size(11.dp).background(i.accent))
        }
        "disc" -> Row(modifier.height((if (height > 0) height.coerceAtMost(60f) else 54f).dp).clip(CircleShape).background(if (hot || on) i.text else i.key).tap(name, on, enabled, onClick = onClick).padding(start = 18.dp, end = 20.dp),
            Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            if (icon.isNotEmpty()) Icon(icon, if (hot || on) i.ground else i.text)
            if (label.isNotEmpty()) Say(label, s.label, Modifier, if (hot || on) i.ground else i.text)
        }
        "soft" -> {
            val r by animateFloatAsState(if (on || hot) 24f else 39f)
            Row(modifier.height((if (height > 0) height else 78f).dp).clip(RoundedCornerShape(r.dp)).background(if (on || hot) i.accent else i.key).tap(name, on, enabled, onClick = onClick).padding(start = if (icon.isEmpty()) 10.dp else 17.dp, end = 10.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                val c = if (on || hot) i.onAccent else i.text
                if (icon.isNotEmpty()) Icon(icon, c)
                Column(Modifier.weight(1f), horizontalAlignment = if (icon.isEmpty() && note.isEmpty()) Alignment.CenterHorizontally else Alignment.Start) {
                    Say(label, 16f, Modifier, c, weight = FontWeight.SemiBold)
                    if (note.isNotEmpty()) Read(note, 13.5f, Modifier, c.copy(alpha = .86f))
                }
            }
        }
        else -> Column(modifier.heightIn(min = (if (height > 0) height else 74f).dp).clip(round(s.corner)).background(if (hot) i.accent else i.key).tap(name, on, enabled, onClick = onClick).padding(13.dp, 12.dp),
            if (icon.isEmpty()) Arrangement.Center else Arrangement.spacedBy(8.dp)) {
            if (icon.isNotEmpty()) Icon(icon, if (hot) i.onAccent else i.accent, size = 21.dp)
            Column(Modifier.fillMaxWidth(), horizontalAlignment = if (icon.isEmpty() && note.isEmpty()) Alignment.CenterHorizontally else Alignment.Start) {
                Say(label, s.label, Modifier, if (hot) i.onAccent else i.text)
                if (note.isNotEmpty()) Read(note, 12.5f, Modifier.padding(top = 2.dp), if (hot) i.onAccent else i.muted)
            }
        }
    }
}

/** Keys side by side in [columns]; the last row fills up. */
@Composable
fun Keys(columns: Int, count: Int, modifier: Modifier = Modifier, key: @Composable (Int, Modifier) -> Unit) {
    val s = skin
    val side = if (s.family == "pixel") 0f else s.side
    Column(modifier.fillMaxWidth().padding(horizontal = side.dp), Arrangement.spacedBy(s.gap.dp)) {
        for (r in 0 until count step columns) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(s.gap.dp)) {
            for (c in r until minOf(count, r + columns)) key(c, Modifier.weight(1f))
        }
    }
}

/** One line of a list. */
@Composable
fun Line(
    title: String, note: String = "", modifier: Modifier = Modifier, icon: String = "", cover: Cover? = null, picture: Boolean = false, value: String = "", on: Boolean = false, height: Float = 0f,
    first: Boolean = true, last: Boolean = true, lines: Int = 1, hold: (() -> Unit)? = null, end: (@Composable RowScope.() -> Unit)? = null, onClick: (() -> Unit)? = null,
) {
    val s = skin; val i = ink
    val h = if (height > 0) height else if (picture || cover != null) s.song else s.row
    val card = when {
        s.grouped -> { val a = if (first) s.corner else 6f; val b = if (last) s.corner else 6f; RoundedCornerShape(a.dp, a.dp, b.dp, b.dp) }
        s.family == "pixel" || s.family == "disc" -> RectangleShape
        else -> round(s.corner)
    }
    val back = when {
        s.grouped -> if (on) i.second else i.key
        s.family == "pixel" -> if (on) i.key else Color.Transparent
        s.family == "disc" -> Color.Transparent
        else -> if (on) i.soft else Color.Transparent
    }
    val outer = if (s.grouped || s.family == "panels" || s.family == "cover") Modifier.padding(horizontal = (if (s.grouped) s.side else s.side - 8).dp) else Modifier
    val main = if (on && s.grouped) i.onSecond else if (on && s.family != "pixel" && s.family != "disc") i.onSoft else i.text
    val sub = if (on && s.grouped) i.onSecond else i.muted
    val fade = s.family == "disc" && !on && picture
    val sep = i.key; val w = s.line
    Row(
        modifier.fillMaxWidth().then(outer).then(if (s.grouped) Modifier.padding(bottom = if (last) 0.dp else 3.dp) else Modifier)
            .drawBehind { if (w > 0 && !(picture && s.family != "pixel")) drawRect(sep, Offset(0f, 0f), Size(size.width, w.dp.toPx())) }
            .then(if (s.family == "pixel") Modifier.padding(top = s.line.dp) else Modifier)
            .clip(card).background(back).then(if (onClick != null) Modifier.tap(null, on.takeIf { it }, hold = hold, onClick = onClick) else Modifier)
            .heightIn(min = (h - if (s.family == "pixel") s.line else 0f).dp)
            .padding(start = if (picture && s.family == "pixel") 0.dp else (if (s.family == "pixel" || s.family == "disc") s.side else if (s.grouped) 12f else 8f).dp, end = (if (end != null) 6f else if (s.family == "pixel" || s.family == "disc") s.side else 12f).dp),
        Arrangement.spacedBy(if (s.family == "panels") 11.dp else 13.dp), Alignment.CenterVertically,
    ) {
        if (picture || cover != null) {
            val d = when (s.family) { "pixel" -> h - s.line; "disc" -> 48f; "soft" -> 44f; "panels" -> 42f; else -> 46f }
            Picture(cover, Modifier.size(d.dp).clip(round(s.coverCorner)))
        } else if (icon.isNotEmpty()) when (s.family) {
            "pixel" -> Box(Modifier.width(34.dp)) { Icon(icon, i.text) }
            "soft" -> Box(Modifier.size(44.dp).clip(CircleShape).background(i.soft), Alignment.Center) { Icon(icon, i.onSoft) }
            "disc" -> Icon(icon, i.text, size = 28.dp)
            else -> Box(Modifier.width(30.dp), Alignment.Center) { Icon(icon, i.accent, size = 22.dp) }
        }
        val wide = value.isNotEmpty() && s.family == "pixel" && note.isEmpty()
        Column(Modifier.weight(1f).padding(vertical = 7.dp), Arrangement.spacedBy(if (s.family == "pixel") 3.dp else 0.dp)) {
            val size = if (picture && s.family == "pixel") 25f else if (picture && s.family == "disc") 31f else s.rowTitle
            Say(title, size, Modifier, if (fade) main.copy(alpha = .8f) else main, lines, weight = if (s.family == "pixel" || s.family == "disc") s.heavy else FontWeight.SemiBold)
            if (note.isNotEmpty()) Read(note, if (picture && s.family == "disc") 21f else s.rowSub, Modifier, sub, lines = if (picture) 1 else 2, lh = if (s.family == "disc") 1.05f else 1.25f)
        }
        if (value.isNotEmpty()) {
            val m = if (wide) Modifier.widthIn(max = 170.dp) else Modifier
            if (s.family == "pixel" && picture) Say(value, 20f, m, i.muted) else Read(value, if (s.family == "disc") 24f else 14f, m, sub)
        }
        end?.invoke(this)
    }
}

/** A song in a list. A long press opens what else can be done with it. */
@Composable
fun SongLine(song: Song, on: Boolean, modifier: Modifier = Modifier, first: Boolean = true, last: Boolean = true, note: String? = null, end: (@Composable RowScope.() -> Unit)? = null, onClick: () -> Unit) {
    val a = app
    Line(song.title, note ?: song.artist, modifier, cover = cover(song), picture = true, value = if (end == null && song.durationMs > 0) clock(song.durationMs) else "", on = on, first = first, last = last,
        hold = { a.sheetSong = song; a.sheet = "song" }, end = end, onClick = onClick)
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, value: String = "") {
    val s = skin
    Row(modifier.fillMaxWidth().padding(start = (s.side + if (s.grouped) 6 else 0).dp, end = s.side.dp, top = if (s.family == "pixel") 16.dp else 20.dp, bottom = 8.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
        Say(text, when (s.family) { "pixel" -> 24f; "disc" -> 28f; else -> 15f }, Modifier.weight(1f, false), if (s.family == "soft") ink.accent else ink.text)
        if (value.isNotEmpty()) Say(value, when (s.family) { "pixel" -> 24f; "disc" -> 28f; else -> 15f }, color = ink.muted)
    }
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier, color: Color = ink.muted) =
    Read(text, when (skin.family) { "disc" -> 23f; "pixel" -> 15.5f; else -> 14.5f }, modifier.padding(horizontal = (skin.side + if (skin.grouped) 6 else 0).dp, vertical = 6.dp), color, lines = 12, lh = 1.4f)

@Composable
fun Toggle(on: Boolean, name: String, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val s = skin; val i = ink
    val p by animateFloatAsState(if (on) 1f else 0f)
    val m = Modifier.padding(horizontal = 6.dp)
    if (s.family == "pixel") Row(m.tap(name, on, enabled, Role.Switch) { onChange(!on) }.background(i.line).padding(3.dp)) {
        Box(Modifier.size(22.dp).background(if (on) i.line else i.muted)); Box(Modifier.size(22.dp).background(if (on) i.accent else i.line))
    }
    else Canvas(m.size(if (s.family == "disc") 58.dp else 50.dp, 30.dp).clip(CircleShape).tap(name, on, enabled, Role.Switch) { onChange(!on) }) {
        val r = size.height / 2
        drawRoundRect(androidx.compose.ui.graphics.lerp(i.line, i.accent, p), cornerRadius = CornerRadius(r))
        drawCircle(androidx.compose.ui.graphics.lerp(if (s.family == "disc") i.text else i.muted, i.onAccent, p), r * (.55f + .2f * p), Offset(r + (size.width - 2 * r) * p, r))
    }
}

@Composable
fun Chip(text: String, modifier: Modifier = Modifier, icon: String = "", on: Boolean = false, name: String? = null, onClick: () -> Unit) {
    val s = skin; val i = ink
    val h = when (s.family) { "pixel" -> 46f; "disc" -> 46f; "soft" -> 40f; else -> 36f }
    val r = when (s.family) { "pixel" -> 0f; "soft" -> if (on) 20f else 12f; else -> 99f }
    val fill = when (s.family) { "disc" -> if (on) i.text else i.key; "soft" -> if (on) i.second else i.key; "panels" -> if (on) i.accent else Color.Transparent; else -> if (on) i.accent else i.key }
    val c = when (s.family) { "disc" -> if (on) i.ground else i.text; "soft" -> if (on) i.onSecond else i.text; else -> if (on) i.onAccent else i.text }
    Row(modifier.height(h.dp).clip(round(r)).background(fill).then(if (s.family == "panels" && !on) Modifier.border(1.dp, i.line, CircleShape) else Modifier).tap(name, on, onClick = onClick).padding(horizontal = 14.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (icon.isNotEmpty()) Icon(icon, c, size = 19.dp)
        if (s.family == "pixel" || s.family == "disc") Say(text, if (s.family == "disc") 24f else 20f, color = c) else Read(text, 14f, color = c, weight = FontWeight.SemiBold)
    }
}

/** Chips that wrap onto the next line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Chips(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    FlowRow(modifier.fillMaxWidth().padding(horizontal = skin.side.dp), Arrangement.spacedBy(skin.gap.dp), Arrangement.spacedBy(skin.gap.dp)) { content() }

/** The one thing a page is for. */
@Composable
fun Big(text: String, modifier: Modifier = Modifier, icon: String = "", enabled: Boolean = true, quiet: Boolean = false, onClick: () -> Unit) {
    val s = skin; val i = ink
    val back = if (!enabled || quiet) i.key else if (s.family == "disc") i.text else i.accent
    val c = if (!enabled) i.muted else if (quiet) i.text else if (s.family == "disc") i.ground else i.onAccent
    Row(modifier.fillMaxWidth().padding(horizontal = if (s.family == "pixel") 0.dp else s.side.dp).height(if (s.family == "pixel") 68.dp else 56.dp).clip(round(if (s.family == "panels") 99f else s.corner)).background(back).tap(enabled = enabled, onClick = onClick),
        Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (icon.isNotEmpty()) Icon(icon, c)
        Say(text, when (s.family) { "pixel" -> 27f; "disc" -> 30f; else -> 17f }, color = c)
    }
}

/** The icons of fields that look for something; the keyboard shows a magnifier there and a tick everywhere else. */
private val LOOKS = setOf("search", "youtube", "podcast")

/** A line to type in. */
@Composable
fun Field(value: String, hint: String, modifier: Modifier = Modifier, icon: String = "search", number: Boolean = false, secret: Boolean = false, done: (() -> Unit)? = null, onChange: (String) -> Unit) {
    val s = skin; val i = ink
    val focus = LocalFocusManager.current
    val h = when (s.family) { "pixel" -> 62f; "disc" -> 58f; "panels" -> 44f; else -> 54f }
    val size = when (s.family) { "pixel" -> 26f; "disc" -> 32f; else -> 16f }
    val style = type(size, if (s.family == "pixel" || s.family == "disc") s.display else s.body, color = i.text)
    BasicTextField(
        value, onChange, modifier.fillMaxWidth().padding(horizontal = if (s.family == "pixel") 0.dp else s.side.dp), textStyle = style, singleLine = true, cursorBrush = SolidColor(i.accent),
        visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else if (secret) KeyboardType.Password else KeyboardType.Text, imeAction = if (icon in LOOKS) ImeAction.Search else ImeAction.Done),
        keyboardActions = KeyboardActions(onAny = { focus.clearFocus(); done?.invoke() }),
        decorationBox = { inner ->
            Row(Modifier.fillMaxWidth().height(h.dp).clip(round(if (s.family == "disc") 0f else if (s.family == "pixel") 0f else 99f))
                .then(when (s.family) {
                    "disc" -> Modifier.drawBehind { drawRect(i.text, Offset(0f, this.size.height - 3.dp.toPx()), Size(this.size.width, 3.dp.toPx())) }
                    "panels" -> Modifier.background(i.ground.copy(alpha = .4f)).border(1.dp, i.line, CircleShape)
                    else -> Modifier.background(i.key)
                }).padding(start = if (s.family == "disc") 0.dp else 18.dp, end = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                if (icon.isNotEmpty()) Icon(icon, i.muted, size = 22.dp)
                Box(Modifier.weight(1f), Alignment.CenterStart) {
                    if (value.isEmpty()) androidx.compose.foundation.text.BasicText(hint, style = style.copy(color = i.muted), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    inner()
                }
                if (value.isNotEmpty()) IconKey("x", "Clear", size = 38f, bare = true) { onChange("") }
            }
        },
    )
}

/** A value from 0 to 1 that a finger can set. [zero] is where the coloured part starts. */
@Composable
fun Slide(label: String, value: Float, shown: String, modifier: Modifier = Modifier, icon: String = "", zero: Float = 0f, steps: Int = 0, onChange: (Float) -> Unit) {
    val s = skin; val i = ink
    val held = rememberHeld()
    val v = (held.value ?: value).coerceIn(0f, 1f)
    val touch = Modifier.rub(label, { value }, steps = steps, move = { held.value = it; onChange(it) }, done = { held.value = null; onChange(it) })
    when (s.family) {
        "soft" -> Row(modifier.fillMaxWidth().padding(horizontal = s.side.dp).height(56.dp).clip(RoundedCornerShape(18.dp)).then(touch).drawBehind {
            drawRect(i.line)
            val x = size.width * v; val z = size.width * zero
            val a = minOf(x, z); val b = maxOf(x, z)
            drawRect(i.soft, Offset(a, 0f), Size(b - a, size.height))
            drawRoundRect(i.accent, Offset((x - 5.dp.toPx()).coerceIn(0f, size.width - 5.dp.toPx()), 0f), Size(5.dp.toPx(), size.height), CornerRadius(3.dp.toPx()))
        }.padding(horizontal = 18.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
            if (icon.isNotEmpty()) Icon(icon, i.text)
            Read(label, 16f, Modifier.weight(1f), i.text, weight = FontWeight.SemiBold); Read(shown, 16f, color = i.text, weight = FontWeight.SemiBold)
        }
        else -> Column(modifier.fillMaxWidth().padding(horizontal = s.side.dp)) {
            if (label.isNotEmpty() && !(icon.isNotEmpty() && s.family != "pixel" && s.family != "disc")) Row(Modifier.fillMaxWidth().padding(bottom = if (s.family == "pixel") 7.dp else 2.dp), Arrangement.SpaceBetween) {
                if (s.family == "pixel" || s.family == "disc") { Say(label, if (s.family == "disc") 26f else 23f); Say(shown, if (s.family == "disc") 26f else 23f) }
                else { Read(label, 13.5f, color = i.text); Read(shown, 13.5f) }
            }
            when (s.family) {
                "pixel" -> Canvas(touch.fillMaxWidth().height(22.dp)) { squares(20, v, zero, i.line, i.accent, 3.dp.toPx()) }
                "disc" -> Canvas(touch.fillMaxWidth().height(34.dp)) { ticks(v, zero, i.line, i.text) }
                else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (icon.isNotEmpty()) Icon(icon, i.text, size = 20.dp)
                    Canvas(touch.weight(1f).height(26.dp)) { thin(v, zero, i.line, i.accent) }
                    if (icon.isNotEmpty()) Read(shown, 14f, Modifier.widthIn(min = 24.dp), i.text)
                }
            }
        }
    }
}

fun DrawScope.squares(n: Int, v: Float, zero: Float, off: Color, on: Color, gap: Float) {
    val w = (size.width - gap * (n - 1)) / n
    val a = Math.round(minOf(v, zero) * n); val b = Math.round(maxOf(v, zero) * n)
    for (k in 0 until n) drawRect(if (k in a until b) on else off, Offset(k * (w + gap), 0f), Size(w, size.height))
    if (zero > 0 && a == b) drawRect(on, Offset((a * (w + gap) - gap).coerceIn(0f, size.width - gap), 0f), Size(gap, size.height))
}

fun DrawScope.ticks(v: Float, zero: Float, off: Color, on: Color) {
    val n = 60; val w = 3.dp.toPx(); val step = (size.width - w) / n
    for (k in 0..n) drawRect(if (k in Math.round(minOf(v, zero) * n)..Math.round(maxOf(v, zero) * n)) on else off, Offset(k * step, size.height * .24f), Size(w, size.height * .52f))
    drawRect(on, Offset(v * (size.width - w) - w * .6f, 0f), Size(w * 2.3f, size.height))
}

fun DrawScope.thin(v: Float, zero: Float, off: Color, on: Color, knob: Color = on) {
    val h = 5.dp.toPx(); val y = (size.height - h) / 2; val r = CornerRadius(h / 2)
    drawRoundRect(off, Offset(0f, y), Size(size.width, h), r)
    val a = minOf(v, zero) * size.width; val b = maxOf(v, zero) * size.width
    drawRoundRect(on, Offset(a, y), Size(b - a, h), r)
    drawCircle(knob, 7.dp.toPx(), Offset((v * size.width).coerceIn(7.dp.toPx(), size.width - 7.dp.toPx()), size.height / 2))
}
