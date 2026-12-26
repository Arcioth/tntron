package com.arcioth.tntron.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arcioth.tntron.core.*
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** One entry of a wheel: its name, what stands under it, and what opening it does. */
class Spoke(val name: String, val note: String = "", val value: String = "", val icon: String = "", val folder: Folder? = null, val open: () -> Unit)

/** What the disc is for right now. The words above it and the disc itself share this. */
fun spokes(mode: String, a: AppState, x: Actions): List<Spoke> = when (mode) {
    "folders" -> a.library.map { f -> Spoke(f.name, songs(f.count), folder = f) { a.go("folder:" + f.id) } }
    "settings" -> (functions(a) + settings(a)).mapNotNull { id -> fn(id, a, x)?.let { f -> Spoke(f.title, f.note, icon = f.icon, open = f.run) } }
    "device" -> buildList {
        add(Spoke(phoneName(a), if (a.device == Device.PHONE) "Playing here" else "Paused, keeps its place", icon = if (a.tablet) "tablet" else "phone") { x.use(Device.PHONE) })
        if (a.link.known) add(Spoke(a.link.label, if (a.link.connected) "Linked over ${a.link.via}" else "Not reachable", icon = "pc") { x.use(Device.PC) })
        else add(Spoke("Find a PC", "On your Wi-Fi, by Bluetooth or USB", icon = "pc") { a.go("link") })
    }
    "sound" -> { val s = a.now.sound; listOf(Spoke("Bass", value = signed(s.bass)) {}, Spoke("Mid", value = signed(s.mid)) {}, Spoke("Treble", value = signed(s.treble)) {}, Spoke("Speed", value = fmt("%.2f", s.speed)) {}, Spoke("Pitch", value = signed(s.pitch)) {}, Spoke("8D", value = if (s.spatial) fmt("%.2f", s.spatialHz) else "off") {}) }
    else -> emptyList()
}

private fun level(band: Int, s: Sound): Float = when (band) { 0, 1, 2 -> (s.eq[band] + 12) / 24f; 3 -> (s.speed - .5f) / 1.5f; 4 -> (s.pitch + 12) / 24f; else -> if (s.spatial) ((s.spatialHz - .02f) / .38f * .95f + .05f) else 0f }
private fun setLevel(band: Int, v: Float, s: Sound): Sound = when (band) {
    0, 1, 2 -> s.withBand(band, (v * 24 - 12).roundToInt()); 3 -> s.copy(speed = ((.5f + v * 1.5f) * 20).roundToInt() / 20f); 4 -> s.copy(pitch = (v * 24 - 12).roundToInt().toFloat())
    else -> if (v < .05f) s.copy(spatial = false) else s.copy(spatial = true, spatialHz = ((.02f + (v - .05f) / .95f * .38f) * 100).roundToInt() / 100f)
}

/** `auto` follows the page: on a tablet the disc stays while the pages change. */
fun wheelMode(a: AppState, mode: String) = when {
    a.sheet == "device" -> "device"
    mode != "auto" -> mode
    a.page == "lib" || a.page.startsWith("folder:") -> "folders"
    a.page == "sound" || a.page == "presets" -> "sound"
    a.page == "set" -> "settings"
    else -> "song"
}
fun wheelAt(a: AppState, mode: String, n: Int): Int = if (n == 0) 0 else if (mode == "device") (a.at[mode] ?: if (a.device == Device.PC) 1 else 0).coerceIn(0, n - 1) else (a.at[mode] ?: 0).mod(n)

/** One below the other, without those at the end that would be cut off. */
@Composable
private fun WholeLines(modifier: Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { all, c ->
    val lines = all.map { it.measure(Constraints(maxWidth = c.maxWidth)) }
    var h = 0
    val fit = lines.takeWhile { h += it.height; h <= c.maxHeight }.ifEmpty { lines.take(1) }
    layout(c.maxWidth, fit.sumOf { it.height }.coerceIn(c.minHeight, c.maxHeight)) { var y = 0; for (l in fit) { l.placeRelative(0, y); y += l.height } }
}

/** The lines above the disc: the song, or four entries of a list that goes round like a wheel. */
@Composable
fun Above(mode0: String, buttons: List<Block.Item>, modifier: Modifier = Modifier, size: Float = 86f) {
    val a = app; val x = acts; val i = ink
    val mode = wheelMode(a, mode0)
    if (mode == "song") {
        val n = a.now
        Column(modifier) {
            val words = if (a.showLyrics) lyricLines() else null
            if (words != null) {
                Say(n.song?.title ?: "", 27f, color = i.muted, weight = skin.light)
                Fit(words.joinToString("\n") { it.ifEmpty { "\u266A" } }, size * .6f, 26f, Modifier.weight(1f, false).padding(top = 4.dp), lines = 5, lh = .92f, tallest = 170.dp, rest = i.muted)
            } else {
                Fit(n.song?.title ?: "Nothing playing", size, 34f, Modifier.weight(1f, false), lines = 3, lh = .86f, tight = -.008f, tallest = (size * 1.8f).dp)
                WithBadges(27f, Modifier.padding(top = 9.dp)) { Say(if (n.song != null) n.song!!.artist else "Pick a folder", 27f, color = i.muted, weight = skin.light) }
            }
            Spacer(Modifier.weight(.01f))
            Row(Modifier.offset(x = (-9).dp), Arrangement.spacedBy(8.dp)) { buttons.forEach { b -> fn(b.id)?.let { f -> IconKey(f.icon, f.name, on = f.on && b.id != "like", onClick = f.run) } } }
        }
        return
    }
    val list = spokes(mode, a, x)
    val n = list.size
    val at = wheelAt(a, mode, n)
    WholeLines(modifier) {
        if (mode == "device") Say("Where should it play?", 27f, color = i.muted, weight = skin.light)
        if (n == 0) { Say(if (a.device == Device.PC) "Nothing found on the PC" else "No music yet", 52f, lines = 2, lh = .92f); return@WholeLines }
        val shown = if (n < 4) list.indices.toList() else listOf(-1, 0, 1, 2).map { (at + it).mod(n) }
        for (j in shown) {
            val s = list[j]
            val pick: () -> Unit = { if (j == at && mode != "sound" && mode != "device") s.open() else { a.at[mode] = j; if (mode == "device") s.open() } }
            val text = if (s.value.isEmpty()) s.name else "${s.name} ${s.value}"
            Column(Modifier.tap(on = j == at, onClick = pick)) {
                if (j == at) {
                    Fit(text, size, 40f, Modifier.padding(top = 2.dp), tight = -.008f, lh = .9f)
                    if (s.note.isNotEmpty()) Say(s.note, 25f, Modifier.padding(bottom = 4.dp), i.muted, weight = skin.light)
                } else Say(text, 40f, color = i.muted.copy(alpha = .66f), weight = skin.light, lh = 1f)
            }
        }
    }
}

private const val CX = 180f
private const val CY = 274f
private fun ring(deg: Float, r: Float, k: Float): Offset { val t = deg * PI / 180; return Offset(((CX + r * sin(t)) * k).toFloat(), ((CY - r * cos(t)) * k).toFloat()) }

/** The disc: turn it to move through the song, the folders, the sound or the settings. */
@Composable
fun Dial(mode0: String, modifier: Modifier = Modifier) {
    val a = app; val x = acts; val i = ink; val n = a.now
    val mode = wheelMode(a, mode0)
    val list = spokes(mode, a, x)
    val at = wheelAt(a, mode, list.size)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val turn = remember { Animatable(0f) }
    var held by remember(mode, at) { mutableStateOf<Float?>(null) }
    val t = ticking(12); val mv = moving()
    val pcVolume = mode == "device" && a.device == Device.PC

    fun value(): Float = when (mode) { "song" -> n.share(a.clock()); "sound" -> level(at, n.sound); "device" -> n.volume / 100f; else -> 0f }
    fun step(d: Int) {
        if (mode == "sound") x.sound(setLevel(at, value() + d * when (at) { 3 -> .05f / 1.5f; 5 -> .06f; else -> 1 / 24f }, n.sound))
        else if (list.isNotEmpty()) a.at[mode] = (at + d).mod(list.size)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    val shown = when (mode) { "folders" -> cover(list.getOrNull(at)?.folder?.let { a.face(it) }, true); else -> cover(n.song, true) }

    // Android's own keys lie on the disc.
    val e = LocalEdges.current
    val low = when {
        // Dark keys would get lost between the rings.
        mode == "sound" -> ink.p.light
        mode == "settings" || shown == null -> luminance(i.text.toInt()) > .3
        else -> bright(shown, Pixels.N * 78 / 100..Pixels.N * 90 / 100)
    }
    DisposableEffect(low) { val me = Low(low); a.low = me; onDispose { if (a.low === me) a.low = null } }

    BoxWithConstraints(modifier.semantics { contentDescription = when (mode) { "song" -> "Disc, turn to move through the song"; "sound" -> "Disc, turn to change ${list[at].name}"; else -> "Disc, turn to go through the list" } }) {
        val u = min(maxWidth.value / 360f, maxHeight.value / 458f)
        val k: Dp = u.dp
        val ox = (maxWidth - k * 360f) / 2
        Canvas(Modifier.fillMaxSize().pointerInput(mode, at) {
            val mid = Offset(size.width / 2f, CY * u * density)
            fun angle(o: Offset) = (atan2(o.x - mid.x, mid.y - o.y) * 180 / PI).toFloat()
            awaitEachGesture {
                val down = awaitFirstDown()
                val start = awaitTouchSlopOrCancellation(down.id) { c, _ -> c.consume() } ?: return@awaitEachGesture
                var last = angle(start.position); var total = 0f; var from = value(); var ticks = 0
                drag(start.id) { c ->
                    val now = angle(c.position)
                    total += ((now - last + 540) % 360) - 180; last = now
                    c.consume()
                    scope.launch { turn.snapTo(total) }
                    if (mode == "song" || mode == "sound" || pcVolume) {
                        val v = (from + total / 90).coerceIn(0f, 1f)
                        val s = (v * if (mode == "sound" && at < 3 || at == 4 && mode == "sound") 24 else 60).roundToInt()
                        if (s != ticks) { ticks = s; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); if (mode == "sound") x.sound(setLevel(at, v, n.sound)); if (pcVolume) x.volume((v * 100).roundToInt()) }
                        held = v
                    } else if (list.isNotEmpty()) {
                        val s = (total / 24).roundToInt()
                        if (s != ticks) { step(s - ticks); ticks = s }
                    }
                }
                if (mode == "song") held?.let { x.seek((it * n.lengthMs).toLong()) }
                held = null
                scope.launch { turn.animateTo(0f, spring(.6f, 90f)) }
            }
        }) {
            val p = u * density
            translate2(ox.toPx()) {
                val beat = if (a.moving != "off" && n.playing) { mv.value; n.beat } else 0f
                val r = 236 * p
                val mid = Offset(CX * p, CY * p)
                if (beat > 0) drawCircle(i.text, r + beat * 9 * p, mid, alpha = .22f)
                val circle = Path().apply { addOval(Rect(mid, r)) }
                clipPath(circle) {
                    rotate(turn.value, mid) {
                        val box = Rect(mid.x - r, mid.y - r, mid.x + r, mid.y + r)
                        drawRect(i.text, box.topLeft, box.size)
                        when (mode) {
                            "sound" -> for (b in 0..4) {
                                val v = level(b, n.sound); val w = (4 + v * 26) * p
                                drawCircle(i.ground, r - (14 + b * 38) * p - w / 2, mid, alpha = if (b == at) 1f else .4f, style = Stroke(w))
                            }
                            "settings" -> drawGlyph2(list.getOrNull(at)?.icon ?: "gear", i.ground.copy(alpha = .17f), 330 * p, Offset(mid.x - 165 * p, mid.y - 165 * p))
                            else -> shown?.let { c -> if (c.art != null) fill(c.art, box) else fill(c.drawn, box, sharp = true) }
                        }
                    }
                }
                when (mode) {
                    "folders", "settings" -> {
                        val songs = list.getOrNull(at)?.folder?.let { a.songsOf(it) }
                        val count = if (mode == "folders") list.getOrNull(at)?.folder?.count ?: 0 else list.size
                        val on = if (mode == "folders") songs?.indexOfFirst { it.id == n.song?.id } ?: -1 else at
                        if (count in 1..40) for (s in 0 until count) {
                            val gap = min(.12f, count * .008f + .03f)
                            drawArc(if (s == on) i.text else i.line, -135 + 90f * (s + gap) / count, 90f * (1 - 2 * gap) / count, false, Offset(mid.x - 257 * p, mid.y - 257 * p), Size(514 * p, 514 * p), style = Stroke(18 * p))
                        } else if (count > 40) for (s in 0..60) drawLine(if (on >= 0 && s == on * 60 / count) i.text else i.line, ring(-45 + 90f * s / 60, 248f, p), ring(-45 + 90f * s / 60, 266f, p), 3 * p)
                    }
                    else -> {
                        val v = held ?: if (mode == "song") n.share(t.value) else value()
                        val zero = if (mode == "sound" && at != 5) (if (at == 3) 1 / 3f else .5f) else 0f
                        val from = (min(v, zero) * 60).roundToInt(); val to = (max(v, zero) * 60).roundToInt()
                        for (s in 0..60) drawLine(if (s in from..to) i.text else i.line, ring(-45 + 90f * s / 60, 248f, p), ring(-45 + 90f * s / 60, 266f, p), 3 * p)
                        drawLine(i.text, ring(-45 + 90 * v, 240f, p), ring(-45 + 90 * v, 275f, p), 7 * p, StrokeCap.Butt)
                        // The part that is being repeated.
                        if (mode == "song" && n.loopA >= 0 && n.lengthMs > 0) { val a0 = n.loopA / n.lengthMs.toFloat(); val b0 = max(a0, if (n.loopB > 0) n.loopB / n.lengthMs.toFloat() else v); drawArc(i.text, -135 + 90 * a0, 90 * (b0 - a0), false, Offset(mid.x - 273 * p, mid.y - 273 * p), Size(546 * p, 546 * p), style = Stroke(4 * p)) }
                    }
                }
            }
        }
        val l: String; val r: String
        when (mode) {
            "song" -> { l = clock(held?.let { (it * n.lengthMs).toLong() } ?: n.position(t.value)); r = clock(n.lengthMs) }
            "sound" -> { l = when (at) { 3 -> "0.5"; 5 -> "Off"; else -> "\u221212" }; r = when (at) { 3 -> "2.0"; 5 -> "Fast"; else -> "+12" } }
            "device" -> { l = if (a.device == Device.PC) "PC volume" else "Volume"; r = "${n.volume}" }
            else -> { l = ""; r = "" }
        }
        if (l.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), Arrangement.SpaceBetween) { Say(l, 26f, weight = skin.light); Say(r, 26f, weight = skin.light) }

        @Composable fun knob(cx: Float, cy: Float, d: Float, icon: String, name: String, text: String = "", go: () -> Unit) =
            Box(Modifier.offset(ox + k * (cx - d / 2), k * (cy - d / 2)).size(k * d).clip(CircleShape).background(i.ground).tap(name, onClick = go), Alignment.Center) {
                if (text.isNotEmpty()) Fit(text, 56f * u, 18f, Modifier.padding(horizontal = 8.dp)) else Icon(icon, i.text, size = k * (d * .44f))
            }
        when (mode) {
            "song", "device" -> { knob(63f, 274f, 62f, "prev", "Previous song") { x.prev() }; knob(297f, 274f, 62f, "next", "Next song") { x.next() }; knob(180f, 274f, 104f, if (n.playing) "pause" else "play", if (n.playing) "Pause" else "Play") { x.toggle() } }
            "sound" -> { knob(63f, 274f, 62f, "minus", "Less") { step(-1) }; knob(297f, 274f, 62f, "plus", "More") { step(1) }; knob(180f, 274f, 104f, "", list[at].name, list[at].value) { x.sound(setLevel(at, if (at == 5) (if (n.sound.spatial) 0f else .2f) else if (at == 3) 1 / 3f else .5f, n.sound)) } }
            else -> {
                knob(63f, 274f, 62f, "left", "Previous") { step(-1) }; knob(297f, 274f, 62f, "right", "Next") { step(1) }
                val e = list.getOrNull(at)
                if (e != null) knob(180f, 274f, 104f, if (mode == "folders") "play" else "go", (if (mode == "folders") "Play " else "Open ") + e.name) { val f = e.folder; if (f != null) { x.openFolder(f); x.playFolder(f) } else e.open() }
            }
        }
        // The pill at the bottom: where it plays, the sound preset, or the way back to the song.
        Box(Modifier.offset(ox, minOf(k * 388f, maxHeight - e.bottom - 56.dp).takeIf { e.keys } ?: (k * 388f)).width(k * 360f), Alignment.TopCenter) {
            val inv = mode == "device" || mode == "song" && a.device == Device.PC
            val go: () -> Unit = when (mode) { "song" -> { { a.sheet = "device" } }; "device" -> { { a.sheet = "" } }; "sound" -> { { a.go("presets") } }; else -> { { a.go("now") } } }
            Row(Modifier.height(48.dp).clip(CircleShape).background(if (inv) i.text else i.ground).tap(onClick = go).padding(start = 15.dp, end = 20.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                val c = if (inv) i.ground else i.text
                when (mode) {
                    "song" -> { Icon(deviceIcon(a), c); Say(deviceName(a), 25f, color = c) }
                    "device" -> { Icon("check", c); Say("Done", 25f, color = c) }
                    "sound" -> { Icon("sliders", c); Say(n.sound.preset, 25f, color = c) }
                    else -> { Picture(cover(n.song), Modifier.offset(x = (-7).dp).size(34.dp).clip(CircleShape)); Say(n.song?.title ?: "Nothing playing", 25f, Modifier.widthIn(max = 210.dp), c) }
                }
            }
        }
    }
}

private inline fun androidx.compose.ui.graphics.drawscope.DrawScope.translate2(x: Float, block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    drawContext.transform.translate(x, 0f); block(); drawContext.transform.translate(-x, 0f)
}
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGlyph2(name: String, color: Color, size: Float, at: Offset) = drawGlyph(iconName(name), color, size, at, 1.7f)
