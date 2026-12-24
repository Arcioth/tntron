package com.arcioth.tntron.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

// The moving pictures of the PC's visualizer. Pixel draws them in squares.

private const val TAU = (2 * PI).toFloat()

/** What a picture moves with. [t] is in seconds. */
private class Beat(val bands: FloatArray, val beat: Float, val playing: Boolean, val t: Float, val accent: Color, val text: Color, val muted: Color) {
    private val heard = bands.any { it > .002f }
    fun at(i: Int, n: Int): Float {
        if (playing && heard) { val f = i / (n - 1f).coerceAtLeast(1f) * 15; val lo = floor(f).toInt().coerceIn(0, 15); val hi = minOf(lo + 1, 15); return .04f + (bands[lo] + (bands[hi] - bands[lo]) * (f - lo)) * .96f }
        val u = i / n.toFloat()
        return (.08f + ((sin(t * 2.3f + u * 6.5f) * .5f + .5f) * .55f + (cos(t * 3.8f - u * 11) * .5f + .5f) * .45f) * .65f) * if (playing) .72f else .16f
    }
    private fun part(a: Int, b: Int, idle: Float, rest: Float) = if (!playing || !heard) (if (playing) idle else rest) else { var s = 0f; for (k in a until b) s += bands[k]; s / (b - a) }
    val bass = part(0, 4, .35f, .08f); val mid = part(4, 10, .28f, .06f); val high = part(10, 16, .22f, .05f)
}

/** [mode] is one of bars, wave, circle, particles, snow, flame, runner, boulder and bicycle. */
@Composable
fun Scene(mode: String, modifier: Modifier) {
    val a = app; val i = ink; val squares = skin.family == "pixel"
    val now by moving()
    val scope = remember { CanvasDrawScope() }
    // Two pictures in turn, so that one is never drawn on while it is being shown.
    val small = remember { arrayOfNulls<ImageBitmap>(2) }; val turn = remember { intArrayOf(0) }
    Canvas(modifier) {
        val n = a.now
        val b = Beat(n.bands, n.beat, n.playing, now % 3_600_000 / 1000f, i.accent, i.text, i.muted)
        if (!squares) scene(mode, b)
        else {
            val px = 4.dp.toPx(); val w = (size.width / px).toInt().coerceAtLeast(1); val h = (size.height / px).toInt().coerceAtLeast(1)
            val k = turn[0]; turn[0] = 1 - k
            val img = small[k]?.takeIf { it.width == w && it.height == h } ?: ImageBitmap(w, h).also { small[k] = it }
            scope.draw(Density(density / px), layoutDirection, androidx.compose.ui.graphics.Canvas(img), Size(w.toFloat(), h.toFloat())) { drawRect(Color.Transparent, blendMode = BlendMode.Clear); scene(mode, b) }
            drawImage(img, dstOffset = IntOffset.Zero, dstSize = IntSize((w * px).toInt(), (h * px).toInt()), filterQuality = FilterQuality.None)
        }
    }
}

private fun DrawScope.scene(mode: String, b: Beat) = when (mode.trim().lowercase()) {
    "wave" -> wave(b); "circle" -> circle(b); "particles" -> particles(b); "snow" -> snow(b); "flame" -> flame(b); "runner" -> runner(b); "boulder" -> boulder(b); "bicycle" -> bicycle(b); else -> bars(b)
}

private fun DrawScope.d(v: Float) = v * density
private fun DrawScope.line(c: Color, a: Offset, b: Offset, w: Float) = drawLine(c, a, b, d(w).coerceAtLeast(1f))
private fun DrawScope.curve(c: Color, w: Float, n: Int, at: (Float, Int) -> Offset) { val p = Path(); for (k in 0..n) { val o = at(k / n.toFloat(), k); if (k == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y) }; drawPath(p, c, style = Stroke(d(w).coerceAtLeast(1f))) }

private fun DrawScope.bars(b: Beat) {
    val n = 24; val step = size.width / n; val w = step * .66f; val floor = size.height - d(16f); val tall = floor - d(16f)
    for (k in 0 until n) {
        val e = b.at(k, n); val h = (e * tall).coerceAtLeast(d(4f)); val x = k * step + (step - w) / 2; val c = lerp(b.accent, b.text, k / (n - 1f) * .35f)
        drawRoundRect(c, Offset(x, floor - h), Size(w, h), CornerRadius(d(3f)), alpha = .55f + .45f * e.coerceAtMost(1f))
        drawRect(c, Offset(x, floor + d(4f)), Size(w, minOf(h * .18f, d(12f))), alpha = .16f * e.coerceAtMost(1f))
        drawRect(b.text, Offset(x, (floor - h - d(6f) - d(3f) * b.beat).coerceAtLeast(0f)), Size(w, d(2.5f).coerceAtLeast(1f)), alpha = .7f + .3f * e.coerceAtMost(1f))
    }
}

private fun DrawScope.wave(b: Beat) {
    for (layer in 2 downTo 0) curve(if (layer == 0) b.accent else b.text.copy(alpha = if (layer == 1) .52f else .26f), if (layer == 0) 2.8f + b.beat * 1.4f else 1.4f, 64) { u, k ->
        Offset(u * size.width, size.height * .5f + sin(u * TAU * (2.5f + layer * 1.1f) + b.t * 3.2f + layer) * size.height * .42f * floatArrayOf(1f, .8f, .55f)[layer] * sin(u * PI.toFloat()) * (.18f + b.at(k, 65) * .95f))
    }
}

private fun DrawScope.circle(b: Beat) {
    val r = size.minDimension * .23f; val m = center; val n = 48
    if (b.playing && b.beat > .05f) drawCircle(b.accent, r * (1.2f + (1 - b.beat) * .9f), m, b.beat * .45f, Stroke(d(1.6f).coerceAtLeast(1f)))
    drawCircle(b.accent, r * (.48f + b.bass * .42f + b.beat * .16f), m, .25f + b.bass * .35f)
    drawCircle(b.accent, r, m, .65f, Stroke(d(2f).coerceAtLeast(1f)))
    for (k in 0 until n) {
        val e = b.at(if (k < n / 2) k else n - 1 - k, n / 2); val a = k / n.toFloat() * TAU + b.t * .35f; val r1 = r * 1.05f + e * r * 1.05f
        val end = Offset(m.x + cos(a) * r1, m.y + sin(a) * r1)
        line(lerp(b.accent, b.text, e * .5f).copy(alpha = (.5f + .5f * e).coerceAtMost(1f)), Offset(m.x + cos(a) * r * 1.05f, m.y + sin(a) * r * 1.05f), end, 2.6f)
        drawCircle(b.text, d(1.8f), end, (.4f + e * .6f).coerceAtMost(1f))
    }
}

private fun DrawScope.particles(b: Beat) {
    val n = 36; val t = b.t * .7f
    val at = List(n) { k ->
        val x = (sin(k * .37f + t * (.3f + k % 5 * .11f)) * .42f + .5f) * size.width; val y = (cos(k * .71f + t * (.25f + k % 4 * .13f)) * .4f + .5f) * size.height
        val dx = x - center.x; val dy = y - center.y; val far = hypot(dx, dy).coerceAtLeast(1f); val push = d(14f) * b.beat * b.at(k, n)
        Offset(x + dx / far * push, y + dy / far * push)
    }
    for (k in 0 until n) { val o = at[(k + 1) % n]; val far = (at[k] - o).getDistance(); if (far < d(125f)) line(b.accent.copy(alpha = ((1 - far / d(125f)) * (.28f + b.mid * .35f)).coerceIn(0f, 1f)), at[k], o, 1.1f) }
    for (k in 0 until n) { val e = b.at(k, n); drawCircle(if (k % 3 == 0) b.text else b.accent, d(2 + e * 6.5f), at[k], (.42f + .58f * e).coerceAtMost(1f)) }
}

private fun DrawScope.snow(b: Beat) {
    for (k in 0 until 48) {
        val e = b.at(k, 48); val y = (d(k * 31.7f) + d(b.t * (18 + k % 4 * 10) * 1.6f)) % (size.height + d(8f)) - d(4f)
        val x = (d(k * 73.1f) % size.width + sin(b.t * 1.1f + k * .9f) * d(8 + b.mid * 16)).mod(size.width)
        drawCircle(if (k % 5 == 0) b.accent else b.text, d(1.6f + k % 4 * .8f + e * 2.2f + b.high), Offset(x, y), (.65f + e * .35f).coerceAtMost(1f))
    }
}

private fun DrawScope.flame(b: Beat) {
    val n = 16; val floor = size.height; val w = size.width / n * 1.15f
    fun Path.bend(from: Offset, by: Offset, to: Offset) = cubicTo(from.x + (by.x - from.x) * 2 / 3, from.y + (by.y - from.y) * 2 / 3, to.x + (by.x - to.x) * 2 / 3, to.y + (by.y - to.y) * 2 / 3, to.x, to.y)
    fun tongue(c: Color, x: Float, w: Float, h: Float, sway: Float) {
        val left = Offset(x - w / 2, floor); val tip = Offset(x + sway, floor - h); val right = Offset(x + w / 2, floor)
        drawPath(Path().apply { moveTo(left.x, left.y); bend(left, Offset(x - w / 4 + sway / 2, floor - h * .62f), tip); bend(tip, Offset(x + w / 4 + sway / 2, floor - h * .56f), right); close() }, c)
    }
    for (k in 0 until n) {
        val e = b.at(k, n).coerceAtMost(1f); val u = (k + .5f) / n; val x = u * size.width
        val h = (d(26f) + (e + b.beat * .25f) * (size.height - d(46f))) * (1 - abs((u - .5f) * 1.5f).coerceAtMost(.72f)); val sway = sin(b.t * 4.2f + k * .8f) * d(6 + b.mid * 10)
        tongue((if (k % 3 == 0) Color(0xFFEF4444) else Color(0xFFF97316)).copy(alpha = .38f + .58f * e), x, w, h, sway)
        tongue(Color(0xFFFDE047).copy(alpha = .22f + .45f * e), x, w * .45f, h * .52f, sway * .6f)
    }
}

private fun DrawScope.runner(b: Beat) {
    val ground = size.height * .8f; val t = b.t * (3.6f + b.bass * .6f)
    curve(b.accent.copy(alpha = .8f), 2.2f, 40) { u, k -> Offset(u * size.width, ground - d(b.at(k, 41) * 18) + sin(u * 10 + t * .7f) * d(3f)) }
    val up = abs(sin(t * 2)) * d(5f) + b.beat * d(12f); val step = sin(t) * d(20f)
    val hip = Offset(size.width * .48f + sin(t * .22f) * d(28f), ground - d(34f) - up); val neck = hip + Offset(d(8f), -d(26f))
    drawCircle(b.accent, d(7.5f + b.beat * 1.5f), neck + Offset(d(4f), -d(12f)))
    line(b.text, hip, neck, 3.2f)
    line(b.text, hip, Offset(hip.x + step, ground - up * .35f), 3.2f); line(b.text, hip, Offset(hip.x - step, ground - up * .55f), 3.2f)
    line(b.text, neck, neck + Offset(-step * .8f, d(14f)), 3.2f); line(b.text, neck, neck + Offset(step * .8f, d(10f)), 3.2f)
}

private fun DrawScope.boulder(b: Beat) {
    val from = Offset(d(12f), size.height * .92f); val to = Offset(size.width - d(12f), size.height * .42f)
    line(b.muted.copy(alpha = .7f), from, to, 3f)
    // Up the hill, and down again as in the old story.
    val u = (b.t * .14f) % 1.3f; val at = .15f + .6f * if (u < 1) u else 1 - (u - 1) / .3f
    val slope = from + (to - from) * at; val r = d(22 + b.bass * 10 + b.beat * 4); val rock = slope + Offset(d(12f), -r - d(4f))
    drawCircle(b.accent, r, rock, .88f); drawCircle(b.text, r, rock, 1f, Stroke(d(2f).coerceAtLeast(1f)))
    line(b.ground(), rock, rock + Offset(cos(at * 22) * r * .6f, sin(at * 22) * r * .6f), 2.4f)
    val feet = slope + Offset(-d(24f), d(6f)); val chest = feet + Offset(d(12f), -d(26f)); val step = if (u < 1) sin(b.t * 7) * d(6f) else 0f
    drawCircle(b.text, d(6.5f), chest + Offset(d(5f), -d(9f)))
    line(b.text, chest, feet + Offset(step, 0f), 3f); line(b.text, chest, feet + Offset(-step, d(2f)), 3f); line(b.text, chest, Offset(rock.x - r * .8f, rock.y + d(4f)), 3f)
}
private fun Beat.ground() = Color.Black.copy(alpha = .35f)

private fun DrawScope.bicycle(b: Beat) {
    val ground = size.height * .8f; val t = b.t * (3 + b.bass * .4f)
    curve(b.muted.copy(alpha = .75f), 2.2f, 48) { u, k -> Offset(u * size.width, ground + sin(u * 8 + t * .8f) * d(4f) - d(b.at(k, 49) * 10)) }
    val r = d(24f); val y = ground - r - b.beat * d(6f); val x = center.x
    val rear = Offset(x - d(42f), y); val front = Offset(x + d(42f), y); val crank = Offset(x - d(8f), y); val seat = Offset(x - d(24f), y - d(28f)); val stem = Offset(x + d(28f), y - d(30f))
    for (w in listOf(rear, front)) {
        for (k in 0..1) { val a = t * 1.4f + k * TAU / 4; val o = Offset(cos(a) * r, sin(a) * r); line(b.accent.copy(alpha = .55f), w + o, w - o, 1.3f) }
        drawCircle(b.accent, r, w, 1f, Stroke(d(2.8f).coerceAtLeast(1f)))
    }
    for ((p, q) in listOf(rear to crank, rear to seat, crank to seat, crank to stem, seat to stem, front to stem)) line(b.text, p, q, 2.6f)
    line(b.text, seat + Offset(-d(8f), -d(3f)), seat + Offset(d(7f), -d(3f)), 3.4f); line(b.text, stem, stem + Offset(d(3f), -d(9f)), 2.6f); line(b.text, stem + Offset(-d(3f), -d(9f)), stem + Offset(d(9f), -d(9f)), 2.6f)
}
