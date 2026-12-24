package com.arcioth.tntron.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.arcioth.tntron.core.*
import kotlin.math.roundToInt

/** The colours outside of the app's own screens: the widget and the picture on top of a stream. */
fun paletteFor(a: AppState, tone: String, tint: Tint?, night: Boolean): Palette {
    val theme = (if (a.device == Device.PC) a.link.theme else null) ?: if (a.colours.startsWith("theme:")) a.themes.firstOrNull { "theme:" + it.slug == a.colours } ?: Themes.openify else null
    val own = if (theme != null) null else if (a.colours == "wallpaper") a.wallpaper else tint
    val light = when (a.mode) { "light" -> true; "dark" -> false; else -> !night }
    return Palettes.of(tone, theme, theme?.tint ?: own ?: Themes.openify.tint, light, tint)
}

/**
 * The pictures the home-screen widget is put together from. A home screen can only show pictures and plain text
 * for other apps, so everything with the design's own look is drawn here. Sizes are in dp.
 */
class WidgetArt(design: Design, val ink: Palette, private val screen: Density, private val measure: TextMeasurer) {
    private val skin = Skin(design.skin)
    /** Pixel's keys fill their field with colour; the other designs draw a round one into it. */
    val filled = skin.family == "pixel"

    private fun picture(w: Float, h: Float, draw: DrawScope.() -> Unit): ImageBitmap {
        val x = (w * screen.density).roundToInt().coerceAtLeast(1); val y = (h * screen.density).roundToInt().coerceAtLeast(1)
        val b = ImageBitmap(x, y)
        CanvasDrawScope().draw(screen, LayoutDirection.Ltr, Canvas(b), Size(x.toFloat(), y.toFloat()), draw)
        return b
    }

    /** One square of a picture, on whole screen dots so that no lines show between them. */
    private fun DrawScope.square(x: Int, y: Int, u: Float, c: Color, alpha: Float) { val l = (x * u).roundToInt(); val t = (y * u).roundToInt(); drawRect(c, Offset(l.toFloat(), t.toFloat()), Size(((x + 1) * u).roundToInt() - l.toFloat(), ((y + 1) * u).roundToInt() - t.toFloat()), alpha) }

    /** How much wider than high the cover is when there is room for all of it. */
    private val coverShape: Float get() = when (skin.family) { "pixel" -> 1.2f; "cover" -> 1.25f; else -> 1f }

    /** What goes where: [cover] is the width of the picture, 0 without one, and [room] is what the title gets. */
    class Plan(val tall: Boolean, val top: Boolean, val cover: Float, val room: Float)

    /** Words and keys come first, the picture takes what they leave. Where it would get too slim it moves to the top, or goes. */
    fun plan(w: Float, h: Float): Plan {
        val tall = h >= 116; val rest = if (tall) 150f else KEYS + 12f + 84f
        val c = minOf(h * coverShape, w - rest); val slim = c < h * .55f
        return when { tall && slim -> Plan(true, true, w, w - 20f); tall -> Plan(true, false, c, w - c - 24f); else -> (if (slim) 0f else c).let { Plan(false, false, it, w - it - 12f - KEYS) } }
    }

    /** The cover at the side, [w] wide. When that is less than the whole picture its sides are cut. */
    fun cover(c: Cover, w: Float, h: Float): ImageBitmap = picture(w, h) {
        val s = size.height; val cut = w < h * coverShape - .5f
        when (skin.family) {
            // The right side falls apart like the logo.
            "pixel" -> {
                val n = Pixels.N; val u = s / n; val loose = if (cut) 5 else 8; val free = if (cut) 3 else 5
                val m = (size.width / u - free).roundToInt().coerceIn(1, n); val from = (n - m) / 2
                for (y in 0 until n) for (x in 0 until m) {
                    val e = (x - (m - 1 - loose)).coerceAtLeast(0) / loose.toFloat(); val r = noise(x, y); val col = Color(c.pixels[y * n + from + x])
                    if (r < e * .82f) { val far = (noise(y, x) * e * (free + .4f)).roundToInt(); if (far > 0) square(x + far, y, u, col, (1 - e * .45f) * if (r < e * .3f) .45f else 1f) }
                    else square(x, y, u, col, 1f)
                }
            }
            "cover" -> { fill(c.art ?: c.drawn, Rect(Offset.Zero, size), c.art == null); drawRect(Brush.horizontalGradient(.45f to Color.Transparent, 1f to Color(ink.ground))) }
            else -> {
                // A disc slides out of the edge instead of losing its shape.
                val gap = s * .09f; val r = if (skin.family == "disc") s / 2 - gap else skin.coverCorner * density
                val box = if (skin.family == "disc") Rect(size.width - s + gap, gap, size.width - gap, s - gap) else Rect(gap, gap, if (cut) size.width else size.width - gap, s - gap)
                clipPath(Path().apply { addRoundRect(RoundRect(box, CornerRadius(r))) }) { fill(c.art ?: c.drawn, box, c.art == null) }
                if (skin.family == "disc") drawCircle(Color(ink.ground), s * .075f, box.center)
            }
        }
    }

    /** The cover across the top of a small square widget. */
    fun top(c: Cover, w: Float, h: Float): ImageBitmap = picture(w, h) {
        if (skin.family == "pixel") {
            val n = Pixels.N; val u = size.width / n; val rows = (size.height / u).toInt() + 1; val from = ((n - rows) / 2).coerceAtLeast(0); val loose = 5
            for (y in 0 until rows.coerceAtMost(n)) for (x in 0 until n) {
                val e = (y - (rows - 1 - loose)).coerceAtLeast(0) / loose.toFloat(); val r = noise(x, y)
                square(x, y, u, Color(c.pixels[(from + y) * n + x]), if (r < e * .7f) .25f * (1 - e) else 1f)
            }
        } else { fill(c.art ?: c.drawn, sharp = c.art == null); drawRect(Brush.verticalGradient(.5f to Color.Transparent, 1f to Color(ink.ground))) }
    }

    /** The title in the design's letters, at most [w] wide. */
    fun title(text: String, w: Float, tall: Boolean): ImageBitmap {
        val big = when (skin.family) { "pixel" -> 34f; "disc" -> 36f; "soft" -> 22f; "panels" -> 19f; else -> 20f } * if (tall) 1f else .8f
        val lines = if (tall) 2 else 1
        var style = TextStyle(Color(ink.text), big.sp, skin.heavy, fontFamily = skin.display, lineHeight = 1.02.em)
        // A long title gets a little smaller before it is cut.
        var t = measure.measure(text, style, TextOverflow.Ellipsis, true, lines, Constraints(maxWidth = (w * screen.density).roundToInt().coerceAtLeast(1)))
        if (t.hasVisualOverflow || t.isLineEllipsized(t.lineCount - 1)) { style = style.copy(fontSize = (big * .8f).sp); t = measure.measure(text, style, TextOverflow.Ellipsis, true, lines, Constraints(maxWidth = (w * screen.density).roundToInt().coerceAtLeast(1))) }
        return picture(t.size.width / screen.density + 1, t.size.height / screen.density) { drawText(t) }
    }

    private fun DrawScope.glyph(name: String, color: Color, dp: Float) {
        val b = if (skin.pixelIcons) bits(name) else null
        if (b != null) { val px = (dp / 9f).roundToInt() * density; drawBits(b, color, px, Offset((size.width - b.w * px) / 2, (size.height - b.h * px) / 2)) }
        else { val g = dp * density; drawGlyph(name, color, g, Offset((size.width - g) / 2, (size.height - g) / 2), soft = skin.family == "soft") }
    }

    /** A key of [side] dp, drawn onto the colour that [field] gives. */
    fun key(name: String, hot: Boolean, side: Float): ImageBitmap = picture(side, side) {
        val r = size.minDimension / 2
        when (skin.family) {
            "pixel" -> glyph(name, Color(if (hot) ink.onAccent else ink.text), 27f)
            "disc" -> { if (hot) drawCircle(Color(ink.text), r * .86f); glyph(name, Color(if (hot) ink.ground else ink.text), 26f) }
            "soft" -> { drawPath(Path().apply { val g = r * .12f; addRoundRect(RoundRect(g, g, size.width - g, size.height - g, CornerRadius(if (hot) r * .62f else r))) }, Color(if (hot) ink.accent else ink.key)); glyph(name, Color(if (hot) ink.onAccent else ink.text), 26f) }
            else -> { if (hot) drawCircle(Color(if (skin.family == "cover") ink.text else ink.accent), r * .8f); glyph(name, Color(if (!hot) ink.text else if (skin.family == "cover") ink.ground else ink.onAccent), 24f) }
        }
    }

    fun field(hot: Boolean): Int = if (!filled) 0 else if (hot) ink.accent else ink.key

    companion object {
        /** Both keys in one row with the title, and the room around them. */
        const val KEYS = 48f * 2 + 8f
    }
}
