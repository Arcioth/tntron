package com.arcioth.tntron.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.arcioth.tntron.core.Palette
import com.arcioth.tntron.core.SkinSpec
import kotlinx.coroutines.delay

/** The typefaces of the designs. The app sets them once at start. */
object Fonts {
    var pixel: FontFamily = FontFamily.Monospace
    var text: FontFamily = FontFamily.SansSerif
    var round: FontFamily = FontFamily.SansSerif
    var narrow: FontFamily = FontFamily.SansSerif
    var wide: FontFamily = FontFamily.SansSerif

    fun named(name: String): FontFamily? = when (name) {
        "pixel" -> pixel; "text" -> text; "round" -> round; "narrow" -> narrow; "wide" -> wide; "mono" -> FontFamily.Monospace; else -> null
    }
}

/** How a design looks, apart from where things go. A design's `skin` table can replace each of these numbers. */
class Skin(spec: SkinSpec) {
    val family = spec.family
    private val v = spec.values
    private fun n(k: String, d: Float) = (v[k] as? Number)?.toFloat() ?: d
    private fun <T> by(pixel: T, disc: T, soft: T, panels: T, cover: T): T = when (family) { "disc" -> disc; "soft" -> soft; "panels" -> panels; "cover" -> cover; else -> pixel }

    val tone: String = spec.tone.ifEmpty { by("plain", "poster", "tonal", "plain", "stage") }
    val pixelIcons = (v["icons"] as? String)?.let { it == "pixel" } ?: (family == "pixel")
    val display: FontFamily = Fonts.named(v["display"] as? String ?: "") ?: by(Fonts.pixel, Fonts.narrow, Fonts.round, Fonts.text, Fonts.wide)
    val body: FontFamily = Fonts.named(v["body"] as? String ?: "") ?: by(Fonts.text, Fonts.narrow, Fonts.round, Fonts.text, Fonts.text)
    val heavy: FontWeight = by(FontWeight.Normal, FontWeight.ExtraBold, FontWeight.Bold, FontWeight.SemiBold, FontWeight.ExtraBold)
    val light: FontWeight = by(FontWeight.Normal, FontWeight.Bold, FontWeight.Normal, FontWeight.Normal, FontWeight.Normal)

    /** Name of a page, at its top. */
    val head = n("head", by(58f, 62f, 46f, 27f, 32f))
    val headGap = by(10f, 8f, 14f, 14f, 14f)
    /** Space left and right of a page. */
    val side = n("side", by(16f, 20f, 16f, 16f, 20f))
    val row = n("row", by(84f, 74f, 66f, 58f, 64f))
    val song = n("song", by(66f, 66f, 62f, 56f, 60f))
    val rowTitle = by(27f, 34f, 16f, 15f, 15f)
    val rowSub = by(14f, 22f, 14f, 13f, 13f)
    val label = by(20f, 26f, 15f, 14f, 13.5f)
    val gap = n("gap", by(3f, 8f, 8f, 8f, 8f))
    val line = by(3f, 0f, 0f, 1f, 1f)
    /** Rows sit together in a rounded card. */
    val grouped = by(false, false, true, false, false)
    val corner = n("corner", by(0f, 99f, 24f, 10f, 16f))
    val coverCorner = by(0f, 99f, 14f, 6f, 10f)
    val shrinks = by(false, true, true, true, true)
    val scrim = by(.5f, .6f, .45f, .62f, .55f)
}

/** The palette as Compose colours. */
@Immutable
class Ink(val p: Palette) {
    val ground = Color(p.ground); val text = Color(p.text); val muted = Color(p.muted); val line = Color(p.line); val key = Color(p.key)
    val accent = Color(p.accent); val onAccent = Color(p.onAccent); val soft = Color(p.soft); val onSoft = Color(p.onSoft); val second = Color(p.second); val onSecond = Color(p.onSecond)
    fun named(name: String): Color? = if (name.isEmpty()) null else p.named(name)?.let { Color(it) }
}

val LocalSkin = staticCompositionLocalOf<Skin> { error("no skin") }
val LocalInk = compositionLocalOf<Ink> { error("no colours") }
val LocalApp = staticCompositionLocalOf<AppState> { error("no state") }
val LocalActs = staticCompositionLocalOf<Actions> { error("no actions") }
/** Parts of the screen that belong to the system: status bar, gesture bar, cut-outs. */
data class Edges(val top: Dp = 0.dp, val bottom: Dp = 0.dp, val left: Dp = 0.dp, val right: Dp = 0.dp) {
    /** Android has its three keys at the bottom, which need a calm ground, and not just the thin line for swiping. */
    val keys get() = bottom >= 30.dp
}
val LocalEdges = compositionLocalOf { Edges() }

val skin: Skin @Composable @ReadOnlyComposable get() = LocalSkin.current
val ink: Ink @Composable @ReadOnlyComposable get() = LocalInk.current
val app: AppState @Composable @ReadOnlyComposable get() = LocalApp.current
val acts: Actions @Composable @ReadOnlyComposable get() = LocalActs.current

/** Colours glide when the song or theme changes. */
@Composable
fun gliding(p: Palette): Ink {
    @Composable fun c(v: Int): Int { val a by animateColorAsState(Color(v), tween(450)); return a.toInt() }
    return Ink(Palette(c(p.ground), c(p.text), c(p.muted), c(p.line), c(p.key), c(p.accent), c(p.onAccent), c(p.soft), c(p.onSoft), c(p.second), c(p.onSecond), p.light))
}

fun Color.toInt(): Int = (Math.round(alpha * 255) shl 24) or (Math.round(red * 255) shl 16) or (Math.round(green * 255) shl 8) or Math.round(blue * 255)

/** The moment right now, refreshed while the shown player is running. */
@Composable
fun ticking(perSecond: Int): State<Long> {
    val a = app
    return produceState(a.clock(), a.now.playing, a.now, perSecond) {
        value = a.clock()
        while (a.now.playing) { delay(1000L / perSecond); value = a.clock() }
    }
}

/** Frame time in milliseconds for things that move with the music; stands still while paused or switched off. */
@Composable
fun moving(on: Boolean = app.now.playing && app.moving != "off"): State<Long> {
    val a = app
    return produceState(a.clock(), on) {
        val gap = if (a.moving == "soft") 40L else 16L
        var last = 0L
        while (on) withFrameMillis { if (it - last >= gap) { value = a.clock(); last = it } }
    }
}

private val TRIM = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

@Composable
fun type(size: Float, font: FontFamily = skin.display, weight: FontWeight = if (font === skin.display) skin.heavy else skin.light, color: Color = Color.Unspecified, lh: Float = 1.12f, align: TextAlign = TextAlign.Start, tight: Float = 0f) =
    TextStyle(color = color, fontSize = size.sp, fontFamily = font, fontWeight = weight, lineHeight = lh.em, lineHeightStyle = TRIM, textAlign = align, letterSpacing = tight.em)

/** Gives text exactly its line height, also where the system would make a tight line taller. */
private data class Exact(val size: Float, val lh: Float) : LayoutModifier {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val line = size.sp.toPx() * lh
        // Android leaves lines out as soon as the text is a little too high, so it must not hear of a limit that the lines themselves keep.
        val p = measurable.measure(if (constraints.hasBoundedHeight) constraints.copy(minHeight = 0, maxHeight = constraints.maxHeight + size.sp.roundToPx() / 2) else constraints)
        val h = Math.round(line * (1 + Math.round((p[LastBaseline] - p[FirstBaseline]) / line)))
        return layout(p.width, h) { p.place(0, (h - p.height) / 2) }
    }
    private fun IntrinsicMeasureScope.high(natural: Int): Int { val line = size.sp.toPx() * lh; return Math.round(line * Math.round(natural / line).coerceAtLeast(1)) }
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = high(measurable.maxIntrinsicHeight(width))
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = high(measurable.minIntrinsicHeight(width))
}
private fun Modifier.exact(size: Float, lh: Float) = this then Exact(size, lh)

/** Text in the design's display face. */
@Composable
fun Say(text: String, size: Float, modifier: Modifier = Modifier, color: Color = ink.text, lines: Int = 1, lh: Float = 1.05f, align: TextAlign = TextAlign.Start, tight: Float = 0f, weight: FontWeight = skin.heavy) =
    BasicText(text, modifier.exact(size, lh), type(size, skin.display, weight, color, lh, align, tight), overflow = TextOverflow.Ellipsis, maxLines = lines, softWrap = lines > 1)

/** Text in the design's reading face. */
@Composable
fun Read(text: String, size0: Float = skin.rowSub, modifier: Modifier = Modifier, color: Color = ink.muted, lines: Int = 1, lh: Float = 1.3f, align: TextAlign = TextAlign.Start, weight: FontWeight = skin.light) {
    // The narrow face of the disc has to be larger to be read as easily.
    val size = if (skin.family == "disc" && size0 < 20f) size0 * 1.5f else size0
    BasicText(text, modifier.exact(size, lh), type(size, skin.body, weight, color, lh, align), overflow = TextOverflow.Ellipsis, maxLines = lines, softWrap = lines > 1)
}

/** As big as fits into [lines] lines, between [min] and [max]. What comes after a line break can have another colour, [rest]. */
@Composable
fun Fit(text: String, max: Float, min: Float, modifier: Modifier = Modifier, color: Color = ink.text, lines: Int = 1, lh: Float = 1f, tight: Float = 0f, align: TextAlign = TextAlign.Start, tallest: Dp = Dp.Unspecified, rest: Color = color) {
    BoxWithConstraints(modifier) {
        val measure = rememberTextMeasurer()
        val style = type(max, lh = lh, tight = tight, align = align)
        val width = constraints.maxWidth
        val px = with(LocalDensity.current) { 1.sp.toPx() }
        val tall = minOf(with(LocalDensity.current) { if (tallest == Dp.Unspecified) Float.MAX_VALUE else tallest.toPx() }, if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() else Float.MAX_VALUE)
        val size = remember(text, width, tall, max, min, lines, style.fontFamily) {
            var s = max
            val words = text.split(' ', '\n')
            while (s > min) {
                val st = style.copy(fontSize = s.sp)
                val r = measure.measure(text, st, TextOverflow.Clip, lines > 1, lines, Constraints(maxWidth = width))
                // A word must never be broken in half.
                if (!r.hasVisualOverflow && r.lineCount * lh * s * px <= tall && (lines == 1 || words.maxOf { measure.measure(it, st, maxLines = 1).size.width } <= width)) break
                s -= if (s > 50) 4 else 2
            }
            s.coerceAtLeast(min)
        }
        val left = (tall / (size * lh * px) + .02f).toInt().coerceIn(1, lines)
        val shown = remember(text, rest) { buildAnnotatedString { append(text); val end = text.indexOf('\n'); if (rest != color && end >= 0) addStyle(SpanStyle(rest), end, text.length) } }
        BasicText(shown, Modifier.exact(size, lh), style.copy(fontSize = size.sp, color = color), overflow = TextOverflow.Ellipsis, maxLines = left, softWrap = left > 1)
    }
}

/** Makes something a button. [name] is what a screen reader says when there is no text on it. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.tap(name: String? = null, on: Boolean? = null, enabled: Boolean = true, role: Role = Role.Button, hold: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, if (pressed) snap() else tween(180))
    val shrinks = skin.shrinks
    val color = ink.text
    (if (shrinks) Modifier.graphicsLayer { val s = 1 - press * .035f; scaleX = s; scaleY = s } else Modifier)
        .semantics { name?.let { contentDescription = it }; on?.let { if (role == Role.Switch) toggleableState = ToggleableState(it) else selected = it } }
        .combinedClickable(source, null, enabled, role = role, onLongClick = hold, onClick = onClick)
        .drawWithContent {
            drawContent()
            if (press > 0) drawRect(color, alpha = press * .16f)
            if (focused) drawRect(color, style = Stroke(6.dp.toPx()))
        }
}
