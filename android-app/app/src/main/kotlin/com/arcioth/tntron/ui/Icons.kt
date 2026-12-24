package com.arcioth.tntron.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Icons on a 24 grid, filled and drawn with a line.
private val SOLID = mapOf(
    "play" to "M7 4v16l13-8z",
    "pause" to "M6 4h4.3v16H6zM13.7 4H18v16h-4.3z",
    "prev" to "M5.5 5H8v14H5.5zM19 5v14L9 12z",
    "next" to "M16 5h2.5v14H16zM5 5v14l10-7z",
    "star" to "M12 2.6l2.9 6.1 6.6.8-4.9 4.6 1.3 6.6L12 17.4l-5.9 3.3 1.3-6.6L2.5 9.5l6.6-.8z",
    "check" to "M9.5 18.5L3.5 12.5l2-2 4 4 9-9 2 2z",
    "folder" to "M3 6.5A1.5 1.5 0 0 1 4.5 5h5l2 2.5h8A1.5 1.5 0 0 1 21 9v9a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 18z",
)

private val LINE = mapOf(
    "shuffle" to "M3 7h3c4 0 6 10 10 10h5M18 14l3 3-3 3M3 17h3c1.4 0 2.5-1.2 3.5-2.8M13 9.2C14 7.9 15 7 16 7h5M18 4l3 3-3 3",
    "repeat" to "M4 11V9a3 3 0 0 1 3-3h13M17 3l3 3-3 3M20 13v2a3 3 0 0 1-3 3H4M7 21l-3-3 3-3",
    "star0" to "M12 3.5l2.6 5.6 6.1.7-4.5 4.2 1.2 6.1-5.4-3-5.4 3 1.2-6.1-4.5-4.2 6.1-.7z",
    "sliders" to "M5 4v6M5 14v6M3 12h4M12 4v2M12 10v10M10 8h4M19 4v8M19 16v4M17 14h4",
    "gear" to "M12 15.2a3.2 3.2 0 1 0 0-6.4 3.2 3.2 0 0 0 0 6.4zM12 3v2.5M12 18.5V21M3 12h2.5M18.5 12H21M5.6 5.6l1.8 1.8M16.6 16.6l1.8 1.8M5.6 18.4l1.8-1.8M16.6 7.4l1.8-1.8",
    "pc" to "M3 5h18v11H3zM8.5 20h7M12 16v4",
    "phone" to "M7 3h10v18H7zM11 18h2",
    "tablet" to "M3 5.5h18v13H3zM17.5 11v2",
    "queue" to "M4 6h16M4 11h16M4 16h9",
    "lyrics" to "M5 6h14M5 11h9M5 16h12",
    "plus" to "M12 5v14M5 12h14",
    "volume" to "M4 9.5v5h3.5L12 18.5v-13L7.5 9.5zM15.5 9a4 4 0 0 1 0 6M18 6.5a8 8 0 0 1 0 11",
    "bt" to "M7 8l10 8-5 4V4l5 4-10 8",
    "cast" to "M3 8V5h18v14h-7M3 12a7 7 0 0 1 7 7M3 16a3 3 0 0 1 3 3",
    "grid" to "M4 4h6.5v6.5H4zM13.5 4H20v6.5h-6.5zM4 13.5h6.5V20H4zM13.5 13.5H20V20h-6.5z",
    "timer" to "M12 21a8 8 0 1 0 0-16 8 8 0 0 0 0 16zM12 9v4l2.5 2M9.5 2.5h5",
    "search" to "M10.5 17a6.5 6.5 0 1 0 0-13 6.5 6.5 0 0 0 0 13zM15.5 15.5L20.5 20.5",
    "left" to "M15 5l-7 7 7 7",
    "right" to "M9 5l7 7-7 7",
    "down" to "M5 9l7 7 7-7",
    "minus" to "M5 12h14",
    "x" to "M6 6l12 12M18 6L6 18",
    "moon" to "M19.5 14.5A8 8 0 0 1 9.5 4.5a8 8 0 1 0 10 10z",
    "go" to "M5 12h14M13 6l6 6-6 6",
    "swap" to "M4 8h15M16 5l3 3-3 3M20 16H5M8 13l-3 3 3 3",
    "palette" to "M12 3.5a8.5 8.5 0 1 0 0 17c1.5 0 2-1 1.5-2.2-.6-1.5.3-2.8 1.9-2.8H18c1.5 0 2.5-1.2 2.5-3 0-5-3.8-9-8.5-9zM8 11h.1M11 7.5h.1M15.5 8h.1",
    "youtube" to "M5.5 5.5h13a2.5 2.5 0 0 1 2.5 2.5v8a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 16V8a2.5 2.5 0 0 1 2.5-2.5zM10 9v6l5-3z",
    "podcast" to "M12 14a3 3 0 0 0 3-3V6a3 3 0 0 0-6 0v5a3 3 0 0 0 3 3zM6 11a6 6 0 0 0 12 0M12 17v4M9 21h6",
    "stats" to "M5 20v-6M10 20V9M15 20v-8M20 20V4",
    "puzzle" to "M4 9h4.5a2 2 0 1 1 3.5 0H16v4a2 2 0 1 1 0 3.5V20H4z",
    "download" to "M12 4v11M7 11l5 5 5-5M5 20h14",
    "trash" to "M5 7h14M9 7V4.5h6V7M7 7l1 13h8l1-13",
    "wifi" to "M3 9.5a13 13 0 0 1 18 0M6.5 13a8 8 0 0 1 11 0M12 17.5h.1",
    "refresh" to "M19 12a7 7 0 1 1-2-5l2 2M19 4v5h-5",
    "sun" to "M12 16a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4",
    "fx" to "M3 8c3-5 6 5 9 0s6 5 9 0M3 16c3-5 6 5 9 0s6 5 9 0",
    "info" to "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 11v5M12 8h.1",
    "usb" to "M12 3v14M12 21a2 2 0 1 0 0-4 2 2 0 0 0 0 4zM9.5 5.5L12 3l2.5 2.5M12 13l-4-2.5V8M12 15l4-2.5V10",
    "file" to "M6 3h8l4 4v14H6zM14 3v4h4",
    "mark" to "M7 4h10v16l-5-4-5 4z",
    "dots" to "M5 12h.1M12 12h.1M19 12h.1",
    "speed" to "M4 17a9 9 0 1 1 16 0M12 14l4-5",
    "loop" to "M7 5H4v14h3M17 5h3v14h-3M9 9v6M15 9v6",
    "globe" to "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18",
    "note" to "M9 18V6l10-2v12M9 18a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0zM19 16a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0z",
    "key" to "M14 9.5a4.5 4.5 0 1 0-4.5 4.5A4.5 4.5 0 0 0 14 9.5zM12.8 12.8L20 20M16.5 16.5l2-2",
    "up" to "M5 15l7-7 7 7",
    "stop" to "M6 6h12v12H6z",
)

// The same icons as pixel art, one string per row.
private val BITS = mapOf(
    "play" to "##_________|####_______|######_____|########___|##########_|###########|##########_|########___|######_____|####_______|##_________",
    "pause" to "###___###|###___###|###___###|###___###|###___###|###___###|###___###|###___###|###___###|###___###|###___###",
    "prev" to "##_______##|##_____####|##___######|##_########|###########|##_########|##___######|##_____####|##_______##",
    "next" to "##_______##|####_____##|######___##|########_##|###########|########_##|######___##|####_____##|##_______##",
    "star" to "_____#_____|____###____|____###____|###########|_#########_|__#######__|___#####___|__#######__|__###_###__|_##_____##_",
    "star0" to "_____#_____|____#_#____|____#_#____|#####_#####|_#_______#_|__#_____#__|___#___#___|__#__#__#__|__#_#_#_#__|_##_____##_",
    "shuffle" to "_________#__|###____####_|___#__#__#__|____##______|____##______|___#__#__#__|###____####_|_________#__",
    "repeat" to "________#___|__#########_|_#______#___|_#__________|__________#_|___#______#_|_#########__|___#________",
    "folder" to "#####_______|############|############|############|############|############|############|############|############",
    "sliders" to "_#___#___#_|_#___#___#_|_#__###__#_|_#__###__#_|_#___#___#_|###__#___#_|###__#__###|_#___#__###|_#___#___#_|_#___#___#_",
    "gear" to "____###____|_##_###_##_|_#########_|__##___##__|###_____###|###_____###|###_____###|__##___##__|_#########_|_##_###_##_|____###____",
    "pc" to "############|#__________#|#__________#|#__________#|#__________#|############|_____##_____|___######___",
    "tablet" to "############|#__________#|#__________#|#________#_#|#________#_#|#__________#|#__________#|############",
    "phone" to "#######|#_____#|#_____#|#_____#|#_____#|#_____#|#_____#|#_____#|#__#__#|#######",
    "queue" to "##########|__________|##########|__________|##########|__________|######____",
    "lyrics" to "##########|__________|######____|__________|#########_|__________|#####_____",
    "check" to "_________##|________###|_______###_|##____###__|###__###___|_######____|__####_____|___##______",
    "plus" to "____##____|____##____|____##____|____##____|##########|##########|____##____|____##____|____##____|____##____",
    "volume" to "____#______|___##___#__|__###__#_#_|#####____#_|#####____#_|#####____#_|__###__#_#_|___##___#__|____#______",
    "bt" to "___##__|___#_#_|#__#__#|_#_#_#_|__###__|__###__|_#_#_#_|#__#__#|___#_#_|___##__",
    "cast" to "############|#__________#|___________#|##_________#|__#________#|#__#_______#|_#_#___#####",
    "grid" to "####_####|####_####|####_####|####_####|_________|####_####|####_####|####_####|####_####",
    "timer" to "___###___|____#____|__#####__|_#__#__#_|#___#___#|#___###_#|#_______#|_#_____#_|__#####__",
    "search" to "__####____|_#____#___|#______#__|#______#__|_#____#___|__####_#__|_______##_|________##",
    "moon" to "___####__|_####____|####_____|####_____|####_____|#####___#|_########|__######_",
    "go" to "______##____|_______##___|########_##_|########_###|########_##_|_______##___|______##____",
    "minus" to "__________|__________|##########|##########|__________|__________",
    "swap" to "_______#__|########__|_______#__|__________|__#_______|__########|__#_______",
    "palette" to "__#####__|_#_____#_|#_#_#___#|#_____#_#|#_#___###|#____#___|_#___#___|__###____",
    "youtube" to "_##########_|############|####_#######|####__######|####___#####|####__######|####_#######|############|_##########_",
    "podcast" to "___###___|__#####__|__#####__|__#####__|#_#####_#|#_#####_#|#__###__#|_#_____#_|__#####__|____#____|__#####__",
    "stats" to "_______##|_______##|____##_##|____##_##|____##_##|_##_##_##|_##_##_##|_##_##_##|_##_##_##",
    "puzzle" to "___##______|__####_____|__####_____|#########__|#########__|###########|###########|#########__|#########__|#########__",
    "download" to "____##____|____##____|____##____|_########_|__######__|___####___|____##____|__________|##########",
    "trash" to "___###___|#########|_________|_#######_|_#_#_#_#_|_#_#_#_#_|_#_#_#_#_|_#_#_#_#_|_#######_",
    "wifi" to "___#####___|_##_____##_|#_________#|___#####___|__#_____#__|_____#_____|____###____|_____#_____",
    "refresh" to "___####_#|__#____##|_#____###|_#_______|_#_____#_|_______#_|###____#_|##____#__|#_####___",
    "sun" to "_____#_____|_#_______#_|____###____|___#####___|__#######__|#_#######_#|__#######__|___#####___|____###____|_#_______#_|_____#_____",
    "fx" to "#___##____##|___###__####|#____#_#####|__##__######|#___#_######|___##__#####|_#___#__####|##____#___##",
    "info" to "_##_|_##_|____|###_|_##_|_##_|_##_|_##_|####",
    "usb" to "___#___|__###__|___#___|_#_#___|_#_#_#_|_#_#_#_|__##_#_|___##__|___#___|__###__",
    "mark" to "#########|#_______#|#_______#|#_______#|#_______#|#_______#|#_______#|#___#___#|#__###__#|#_##_##_#|###___###|##_____##",
    "file" to "######___|#____##__|#____###_|#______#_|#______#_|#______#_|#______#_|#______#_|########_",
    "dots" to "##__##__##|##__##__##",
    "speed" to "___#####___|_##_____##_|_#____#__#_|#____#____#|#___##____#|#___##____#|_#########_",
    "loop" to "###____###|#________#|#_##__##_#|#_##__##_#|#_##__##_#|#________#|###____###",
    "globe" to "___#####___|__#_#_#_#__|_#__#_#__#_|###########|#___#_#___#|#___#_#___#|###########|_#__#_#__#_|__#_#_#_#__|___#####___",
    "note" to "__#######|__#######|__#_____#|__#_____#|__#_____#|__#_____#|###___###|###___###|###___###",
    "key" to "_###________|#___#_______|#___########|#___#___#_#_|_###____#_#_",
    "x" to "##____##|###__###|_######_|__####__|__####__|_######_|###__###|##____##",
    "left" to "____##|___##_|__##__|_##___|##____|_##___|__##__|___##_|____##",
    "right" to "##____|_##___|__##__|___##_|____##|___##_|__##__|_##___|##____",
    "down" to "#_______#|##_____##|_##___##_|__##_##__|___###___|____#____",
    "up" to "____#____|___###___|__##_##__|_##___##_|##_____##|#_______#",
    "stop" to "########|########|########|########|########|########|########|########",
)

/** Names that PC extensions use for icons that are called something else here. */
private val ALIAS = mapOf(
    "music" to "note", "music-note" to "note", "headphones" to "note", "album" to "note", "disc" to "note", "microphone" to "podcast", "mic" to "podcast", "rss" to "podcast",
    "chart" to "stats", "activity" to "stats", "bar-chart" to "stats", "analytics" to "stats", "visualizer" to "stats", "equalizer" to "sliders", "settings" to "gear", "cog" to "gear", "tool" to "gear",
    "clock" to "timer", "sleep" to "moon", "heart" to "star", "favorite" to "star", "list" to "queue", "playlist" to "queue", "library" to "folder", "home" to "grid", "dashboard" to "grid", "layout" to "grid",
    "speaker" to "volume", "audio" to "volume", "spatial" to "swap", "bluetooth" to "bt", "android" to "phone", "bell" to "info", "notification" to "info", "text" to "lyrics", "facts" to "info", "bulb" to "info",
    "sparkle" to "fx", "bookmark" to "mark", "flag" to "mark", "bars" to "stats", "layers" to "palette", "keyboard" to "key", "mute" to "volume", "magic" to "fx", "wave" to "fx", "theme" to "palette", "brush" to "palette", "search" to "search", "trash" to "trash", "delete" to "trash", "sync" to "refresh", "rescan" to "refresh",
    "video" to "youtube", "yt" to "youtube", "tv" to "cast", "gauge" to "speed", "fast" to "speed", "monitor" to "pc", "desktop" to "pc", "eye" to "search", "skip" to "next", "close" to "x",
)

class Bits(val w: Int, val h: Int, val runs: IntArray)

private val bits = HashMap<String, Bits?>()
private val paths = HashMap<String, Path?>()

private fun known(name: String): String = if (name in SOLID || name in LINE) name else ALIAS[name.lowercase()] ?: ALIAS.entries.firstOrNull { name.lowercase().contains(it.key) }?.value ?: "puzzle"

fun iconName(name: String): String = known(name)

/** Pixel rows as runs of x, y, length. */
fun bits(name: String): Bits? = bits.getOrPut(name) {
    val rows = (BITS[name] ?: return@getOrPut null).split("|")
    val runs = ArrayList<Int>()
    rows.forEachIndexed { y, r -> var x = 0; while (x < r.length) { if (r[x] == '#') { val s = x; while (x < r.length && r[x] == '#') x++; runs.add(s); runs.add(y); runs.add(x - s) } else x++ } }
    Bits(rows[0].length, rows.size, runs.toIntArray())
}

fun DrawScope.drawBits(b: Bits, color: Color, px: Float, at: Offset = Offset.Zero) {
    for (i in b.runs.indices step 3) drawRect(color, Offset(at.x + b.runs[i] * px, at.y + b.runs[i + 1] * px), Size(b.runs[i + 2] * px + .5f, px + .5f))
}

fun DrawScope.drawGlyph(name: String, color: Color, size: Float, at: Offset = Offset.Zero, weight: Float = 2.2f, soft: Boolean = false) {
    val solid = SOLID[name]
    val path = paths.getOrPut(name) { (solid ?: LINE[name])?.let { PathParser().parsePathString(it).toPath() } } ?: return
    val k = size / 24f
    translate(at.x, at.y) {
        scale(k, k, Offset.Zero) {
            if (solid != null) { drawPath(path, color); if (soft) drawPath(path, color, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
            else drawPath(path, color, style = Stroke(weight, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** An icon in the design's own drawing style. [size] is its box for line icons; pixel icons use [px] for each square. */
@Composable
fun Icon(name: String, color: Color, modifier: Modifier = Modifier, size: Dp = 24.dp, px: Float = 2f) {
    val skin = LocalSkin.current
    val n = known(name)
    val b = if (skin.pixelIcons) bits(n) else null
    if (b != null) Canvas(modifier.size((b.w * px).dp, (b.h * px).dp)) { drawBits(b, color, px.dp.toPx()) }
    else Canvas(modifier.size(size)) { drawGlyph(n, color, this.size.width, soft = skin.family == "soft") }
}
