package com.arcioth.tntron.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Density
import com.arcioth.tntron.core.Pixels
import com.arcioth.tntron.core.Song
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** 24 x 24 colours as a tiny picture that is drawn big without smoothing. */
fun pixelBitmap(px: IntArray, n: Int = Pixels.N): ImageBitmap {
    val b = ImageBitmap(n, n)
    val c = Canvas(b)
    val p = Paint().apply { isAntiAlias = false }
    for (i in px.indices) { p.color = Color(px[i]); val x = (i % n).toFloat(); val y = (i / n).toFloat(); c.drawRect(Rect(x, y, x + 1, y + 1), p) }
    return b
}

fun coverOf(key: String, art: ImageBitmap?, pixels: IntArray) = Cover(key, art, pixels, Pixels.tint(pixels), pixelBitmap(pixels))

/** The art of a song; a drawn stand-in until it is loaded. */
@Composable
fun cover(song: Song?, big: Boolean = false): Cover? {
    if (song == null) return null
    val covers = app.covers
    val shown = remember { mutableStateOf<Cover?>(null) }
    val ready = covers.ready(song, big)
    LaunchedEffect(song.id, song.art, big) { shown.value = covers.ready(song, big) ?: covers.load(song, big) }
    return ready ?: shown.value
}

/** tntron's mark in the colours of the theme, where a cover would be if something played. */
@Composable
fun idleCover(): Cover { val i = ink; return remember(i) { coverOf("", null, Pixels.logo(i.key.toArgb(), i.line.toArgb(), i.accent.toArgb())) } }

fun DrawScope.fill(img: ImageBitmap, to: Rect = Rect(Offset.Zero, size), sharp: Boolean = false, alpha: Float = 1f, zoom: Float = 1f) {
    // Crop to the middle, like every cover.
    val k = max(to.width / img.width, to.height / img.height) * zoom
    val w = min(img.width.toFloat(), to.width / k); val h = min(img.height.toFloat(), to.height / k)
    drawImage(img, IntOffset(((img.width - w) / 2).roundToInt(), ((img.height - h) / 2).roundToInt()), IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)),
        IntOffset(to.left.roundToInt(), to.top.roundToInt()), IntSize(to.width.roundToInt(), to.height.roundToInt()), alpha, filterQuality = if (sharp) FilterQuality.None else FilterQuality.Medium)
}

/** A cover in the design's own way of showing pictures. */
@Composable
fun Picture(cover: Cover?, modifier: Modifier, pixels: Boolean = skin.family == "pixel", empty: Color = ink.line) {
    Canvas(modifier) {
        val c = cover
        if (c == null) drawRect(empty)
        else if (pixels || c.art == null) fill(c.drawn, sharp = true) else fill(c.art)
    }
}

/** A soft outline with [n] waves around it. */
class Waves(private val n: Int, private val depth: Float, private val turn: Float = 0f) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Generic(wavePath(size, n, depth, turn))
}

fun wavePath(size: Size, n: Int, depth: Float, turn: Float = 0f, grow: Float = 1f, at: Offset = Offset.Zero): Path {
    val path = Path()
    val steps = max(120, n * 14)
    for (i in 0 until steps) {
        val a = i * 2 * PI / steps
        val r = .5 / (1 + depth) * (1 + depth * cos(n * (a - turn))) * grow
        val x = at.x + size.width * (.5 + r * sin(a)).toFloat(); val y = at.y + size.height * (.5 - r * cos(a)).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

/** tntron's mark on an 18 x 16 grid; the squares on the left drift off with the music. */
private val MARK = floatArrayOf(1f, 3f, .25f, 2f, 6f, .35f, 1f, 10f, .25f, 2f, 13f, .3f, 3f, 2f, .4f, 3f, 5f, .45f, 3f, 8f, .35f, 3f, 11f, .45f, 3f, 14f, .35f,
    4f, 1f, .5f, 4f, 3f, .6f, 4f, 4f, .55f, 4f, 6f, .65f, 4f, 7f, .5f, 4f, 9f, .6f, 4f, 10f, .65f, 4f, 12f, .55f, 4f, 14f, .5f)

fun DrawScope.drawMark(color: Color, beat: Float = 0f) {
    val u = min(size.width / 18, size.height / 16)
    for (i in MARK.indices step 3) drawRect(color, Offset((MARK[i] - beat * (5 - MARK[i]) * .35f) * u, MARK[i + 1] * u), Size(u, u), MARK[i + 2])
    for (y in 1..14) drawRect(color, Offset(5 * u, y * u), Size(u, u), if (y % 3 == 0) .74f else .84f)
    drawRect(color, Offset(6 * u, 2 * u), Size(u, 12 * u), .93f)
    val w = intArrayOf(1, 3, 5, 7, 9, 10, 10, 9, 7, 5, 3, 1)
    for (y in 0..11) drawRect(color, Offset(7 * u, (y + 2) * u), Size(w[y] * u, u + .5f))
}

@Composable
fun Mark(modifier: Modifier, color: Color = ink.accent) {
    val a = app
    Canvas(modifier) { drawMark(color, if (a.moving != "off") a.now.beat else 0f) }
}

/**
 * Lets a finger set a value from 0 to 1. The value is handed to [move] while dragging and to [done] at the end,
 * so a song is only searched once.
 */
fun Modifier.rub(name: String, value: () -> Float, vertical: Boolean = false, steps: Int = 0, double: (() -> Unit)? = null, move: (Float) -> Unit = {}, done: (Float) -> Unit): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val now by rememberUpdatedState(move); val end by rememberUpdatedState(done); val twice by rememberUpdatedState(double)
    var lastTap by remember { mutableStateOf(0L) }
    this.semantics {
        contentDescription = name
        progressBarRangeInfo = ProgressBarRangeInfo(value().coerceIn(0f, 1f), 0f..1f, if (steps > 0) steps - 1 else 0)
        setProgress { end(it.coerceIn(0f, 1f)); true }
    }.pointerInput(vertical, steps) {
        fun at(o: Offset): Float {
            val v = (if (vertical) 1 - o.y / size.height else o.x / size.width).coerceIn(0f, 1f)
            return if (steps > 0) (v * steps).roundToInt() / steps.toFloat() else v
        }
        awaitEachGesture {
            val down = awaitFirstDown()
            var v = at(down.position)
            var moved = false
            val take: (androidx.compose.ui.input.pointer.PointerInputChange) -> Unit = {
                val n = at(it.position)
                if (n != v || !moved) { if (steps > 0 && moved) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); v = n; now(n) }
                moved = true
                it.consume()
            }
            val slop = if (vertical) awaitVerticalTouchSlopOrCancellation(down.id) { c, _ -> take(c) } else awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> take(c) }
            if (slop != null) {
                if (vertical) verticalDrag(slop.id) { take(it) } else horizontalDrag(slop.id) { take(it) }
                end(v)
            } else if (!moved && currentEvent.changes.all { !it.pressed && !it.isConsumed }) {
                val t = currentEvent.changes.first().uptimeMillis
                val d = twice
                if (d == null) end(at(down.position)) else if (t - lastTap < 320) { lastTap = 0; d() } else lastTap = t
            }
        }
    }
}

/** What [rub] shows while the finger is down, and the real value otherwise. */
class Held { var value by mutableStateOf<Float?>(null) }
@Composable fun rememberHeld() = remember { Held() }

/** 16 bars that move with the music. */
@Composable
fun Bars(modifier: Modifier, color: Color, count: Int = 16) {
    val a = app
    moving()
    Spacer(modifier.drawBehind {
        val w = size.width / count
        for (i in 0 until count) {
            val v = a.now.bands.getOrElse(i * a.now.bands.size / count) { 0f }.coerceIn(.04f, 1f)
            drawRect(color, Offset(i * w + w * .15f, size.height * (1 - v)), Size(w * .7f, size.height * v))
        }
    })
}
