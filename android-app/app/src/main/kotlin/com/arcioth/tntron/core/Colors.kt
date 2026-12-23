package com.arcioth.tntron.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Colours are plain 0xAARRGGBB numbers here, so this file works without Android. */
fun rgb(hex: String, fallback: Int = 0xFF000000.toInt()): Int {
    val h = hex.trim().removePrefix("#")
    val v = h.toLongOrNull(16) ?: return fallback
    return when (h.length) {
        3 -> { val r = (v shr 8 and 15).toInt(); val g = (v shr 4 and 15).toInt(); val b = (v and 15).toInt(); argb(r * 17, g * 17, b * 17) }
        6 -> (0xFF000000 or v).toInt()
        8 -> v.toInt()
        else -> fallback
    }
}

fun argb(r: Int, g: Int, b: Int, a: Int = 255): Int = (a shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
val Int.r: Int get() = this shr 16 and 255
val Int.g: Int get() = this shr 8 and 255
val Int.b: Int get() = this and 255

/** [p] parts of [a] and the rest of [b]. */
fun mix(a: Int, p: Float, b: Int): Int = argb(
    Math.round(a.r * p + b.r * (1 - p)), Math.round(a.g * p + b.g * (1 - p)), Math.round(a.b * p + b.b * (1 - p)))

private fun lin(c: Int): Double { val v = c / 255.0; return if (v <= .04045) v / 12.92 else ((v + .055) / 1.055).pow(2.4) }
private fun gam(v: Double): Int { val c = if (v <= .0031308) v * 12.92 else 1.055 * v.pow(1 / 2.4) - .055; return Math.round(c * 255).toInt() }

fun luminance(c: Int): Double = .2126 * lin(c.r) + .7152 * lin(c.g) + .0722 * lin(c.b)

fun contrast(a: Int, b: Int): Double {
    val x = luminance(a); val y = luminance(b)
    return (maxOf(x, y) + .05) / (minOf(x, y) + .05)
}

/** Black or white, whichever reads better on [c]. */
fun ink(c: Int): Int = if (contrast(c, 0xFF000000.toInt()) >= contrast(c, 0xFFFFFFFF.toInt())) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()

/** Moves [c] towards black or white until it can be read on [on]. */
fun readable(c: Int, on: Int, want: Double = 4.5): Int {
    val to = ink(on)
    var p = 1f
    while (p > 0 && contrast(mix(c, p, to), on) < want) p -= .05f
    return mix(c, p.coerceAtLeast(0f), to)
}

/** Lightness, colourfulness and hue in OKLCH. */
fun oklch(c: Int): DoubleArray {
    val r = lin(c.r); val g = lin(c.g); val b = lin(c.b)
    val l = cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b)
    val m = cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b)
    val s = cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b)
    val x = 1.9779984951 * l - 2.4285922050 * m + .4505937099 * s
    val y = .0259040371 * l + .7827717662 * m - .8086757660 * s
    return doubleArrayOf(.2104542553 * l + .7936177850 * m - .0040720468 * s, kotlin.math.hypot(x, y), Math.toDegrees(atan2(y, x)))
}

/** An OKLCH colour as RGB; colourfulness gives way when the screen cannot show it. */
fun oklch(l: Double, c: Double, h: Double): Int {
    var chroma = c
    while (true) {
        val a = chroma * cos(Math.toRadians(h)); val b = chroma * sin(Math.toRadians(h))
        val x = (l + .3963377774 * a + .2158037573 * b).pow(3)
        val y = (l - .1055613458 * a - .0638541728 * b).pow(3)
        val z = (l - .0894841775 * a - 1.2914855480 * b).pow(3)
        val r = 4.0767416621 * x - 3.3077115913 * y + .2309699292 * z
        val g = -1.2684380046 * x + 2.6097574011 * y - .3413193965 * z
        val bl = -.0041960863 * x - .7034186147 * y + 1.7076147010 * z
        if (chroma <= 0 || listOf(r, g, bl).all { it > -.002 && it < 1.002 }) return argb(gam(r.coerceIn(0.0, 1.0)), gam(g.coerceIn(0.0, 1.0)), gam(bl.coerceIn(0.0, 1.0)))
        chroma -= .004
    }
}

/** Three colours that carry a picture or a theme: strong, bright and deep. */
data class Tint(val strong: Int, val bright: Int, val deep: Int)

/** A theme with the PC's fields, so themes and .tnt files work on both. */
data class Theme(
    val slug: String, val label: String, val light: Boolean,
    val base: Int, val sidebar: Int, val surface: Int, val card: Int, val cardHover: Int,
    val text: Int, val muted: Int, val accent: Int, val onAccent: Int, val from: String = "",
) {
    val tint: Tint get() = Tint(if (light) accent else mix(accent, .62f, 0xFF000000.toInt()), accent, base)
}

object Themes {
    private fun t(slug: String, label: String, light: Boolean, vararg c: String) =
        Theme(slug, label, light, rgb(c[0]), rgb(c[1]), rgb(c[2]), rgb(c[3]), rgb(c[4]), rgb(c[5]), rgb(c[6]), rgb(c[7]), rgb(c[8]))

    /** The PC's twelve built-in themes. */
    val builtin = listOf(
        t("openify", "Openify", false, "#000000", "#121212", "#121212", "#181818", "#282828", "#ffffff", "#b3b3b3", "#1db954", "#000000"),
        t("dark", "Pure Dark", false, "#0a0a0a", "#141414", "#141414", "#1a1a1a", "#262626", "#ffffff", "#888888", "#ffffff", "#000000"),
        t("light", "Daylight", true, "#f4f4f6", "#ffffff", "#f9f9fb", "#eaecef", "#dfe2e6", "#18181b", "#52525b", "#18181b", "#ffffff"),
        t("blue", "Deep Blue", false, "#050a14", "#0b1528", "#0f1d36", "#172a4f", "#1f396b", "#f0f7ff", "#94a3b8", "#3b82f6", "#ffffff"),
        t("purple", "Amethyst", false, "#0d0714", "#180d26", "#211233", "#2d1a45", "#3b2259", "#faf5ff", "#a78bfa", "#a855f7", "#ffffff"),
        t("red", "Crimson", false, "#140505", "#240a0a", "#2e0e0e", "#421515", "#571d1d", "#fff5f5", "#f87171", "#ef4444", "#ffffff"),
        t("gold", "Gilded", false, "#120e02", "#1f1804", "#292006", "#3a2d09", "#4d3c0e", "#fefce8", "#facc15", "#eab308", "#000000"),
        t("cyberpunk", "Cyberpunk", false, "#080412", "#120926", "#180c33", "#24124d", "#311869", "#00f0ff", "#c026d3", "#ff007f", "#ffffff"),
        t("terminal", "Terminal", false, "#000500", "#001000", "#001400", "#002200", "#003300", "#00ff00", "#00aa00", "#00ff00", "#000000"),
        t("pharoh", "Pharoh", false, "#1a1409", "#261d0d", "#332712", "#473619", "#5c4621", "#fae8b4", "#c2a661", "#d4af37", "#000000"),
        t("turk", "Crimson Moon", false, "#140304", "#240608", "#30090c", "#471015", "#5e161d", "#ffffff", "#fca5a5", "#e30a17", "#ffffff"),
        t("clouds", "Clouds", true, "#e8f1f8", "#ffffff", "#f2f7fc", "#d9e8f5", "#c6dcf0", "#1e3a5f", "#5a7c9e", "#38bdf8", "#000000"),
    )
    val openify: Theme get() = builtin[0]
}

/** Every colour a design paints with. */
data class Palette(
    val ground: Int, val text: Int, val muted: Int, val line: Int, val key: Int, val accent: Int, val onAccent: Int,
    val soft: Int, val onSoft: Int, val second: Int, val onSecond: Int, val light: Boolean,
) {
    fun named(name: String): Int? = when (name) {
        "ground" -> ground; "text" -> text; "muted" -> muted; "line" -> line; "key" -> key; "accent" -> accent; "on_accent" -> onAccent
        "soft" -> soft; "on_soft" -> onSoft; "second" -> second; "on_second" -> onSecond; "none" -> 0
        else -> if (name.startsWith("#")) rgb(name) else null
    }
}

object Palettes {
    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    /** How a design turns three colours into a screen: `plain`, `poster`, `tonal` or `stage`. */
    fun of(tone: String, theme: Theme?, tint: Tint, light: Boolean, cover: Tint? = null): Palette = when (tone) {
        "poster" -> poster(tint, theme?.light ?: light, theme)
        "tonal" -> tonal(tint, theme?.light ?: light)
        "stage" -> plain(theme, tint, theme?.light ?: light).let { p ->
            if (cover == null || p.light) p else {
                val g = oklch(cover.deep).let { c -> oklch(c[0].coerceIn(.1, .22), c[1].coerceAtMost(.09), c[2]) }
                p.copy(ground = g, text = WHITE, muted = readable(mix(WHITE, .72f, g), g), line = mix(WHITE, .2f, g), key = mix(WHITE, .11f, g))
            }
        }
        else -> plain(theme, tint, light)
    }

    private fun plain(theme: Theme?, t: Tint, light: Boolean): Palette {
        val p = when {
            theme != null -> {
                val on = if (contrast(theme.onAccent, theme.accent) >= 3) theme.onAccent else ink(theme.accent)
                Palette(theme.base, theme.text, readable(theme.muted, theme.card), theme.cardHover, theme.card, theme.accent, on, 0, 0, 0, 0, theme.light)
            }
            light -> { val a = readable(t.strong, 0xFFF4F6F1.toInt(), 3.0); Palette(0xFFF4F6F1.toInt(), 0xFF0B100C.toInt(), 0xFF4A554C.toInt(), 0xFFC3CBBF.toInt(), 0xFFDDE3D8.toInt(), a, ink(a), 0, 0, 0, 0, true) }
            else -> { val a = readable(t.bright, BLACK, 4.0); Palette(BLACK, WHITE, 0xFFAEB8B0.toInt(), 0xFF323833.toInt(), 0xFF1B1F1C.toInt(), a, if (contrast(t.deep, a) >= 4.5) t.deep else ink(a), 0, 0, 0, 0, false) }
        }
        val soft = mix(p.accent, .22f, p.key)
        return p.copy(soft = soft, onSoft = readable(p.accent, soft), second = p.key, onSecond = p.text)
    }

    /** One flat colour and one strong one, like a printed poster. */
    private fun poster(t: Tint, light: Boolean, theme: Theme?): Palette {
        var g = if (theme != null) theme.base else if (light) t.bright else t.deep
        if (theme == null && !light) g = oklch(g).let { oklch(it[0].coerceAtMost(.24), it[1], it[2]) }
        val ink = if (theme != null) (if (theme.light) theme.text else theme.accent) else if (light) t.deep else t.bright
        val x = readable(ink, g, 6.0)
        return Palette(g, x, readable(mix(x, .76f, g), g), mix(x, .27f, g), mix(x, .13f, g), x, g, mix(x, .2f, g), x, mix(x, .13f, g), x, luminance(g) > .3)
    }

    /** Soft tones of one hue, with a second hue for what is switched on. */
    private fun tonal(t: Tint, light: Boolean): Palette {
        val a = oklch(t.strong); val b = oklch(t.bright)
        val k = (a[1].coerceAtLeast(b[1]) / .12).coerceIn(0.0, 1.0)   // a grey cover gets a grey screen
        fun p(l: Double, c: Double) = oklch(l, c * k, if (a[1] > .03) a[2] else b[2])
        fun q(l: Double, c: Double) = oklch(l, c * k, b[2])
        return if (light) Palette(p(.972, .014), p(.23, .035), p(.43, .04), p(.875, .042), p(.93, .027), p(.47, .14), WHITE, p(.87, .065), p(.3, .09), q(.89, .095), q(.32, .08), true)
        else Palette(p(.17, .02), p(.94, .012), p(.79, .03), p(.33, .04), p(.24, .028), p(.83, .1), p(.25, .08), p(.37, .06), p(.93, .04), q(.44, .09), q(.95, .06), false)
    }
}
