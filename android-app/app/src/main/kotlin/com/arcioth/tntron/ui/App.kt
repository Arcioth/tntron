package com.arcioth.tntron.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.arcioth.tntron.core.*
import kotlinx.coroutines.delay

/** The colours of the moment: the PC's theme while controlling it, otherwise what was chosen on the phone. */
@Composable
fun paletteNow(a: AppState, skin: Skin, night: Boolean): Palette {
    val pcTheme = if (a.device == Device.PC) a.link.theme else null
    val theme = pcTheme ?: if (a.colours.startsWith("theme:")) a.themes.firstOrNull { "theme:" + it.slug == a.colours } ?: Themes.openify else null
    val tint = cover(a.now.song)?.tint
    val light = when (a.mode) { "light" -> true; "dark" -> false; else -> !night }
    val own = if (theme != null) null else if (a.colours == "wallpaper") a.wallpaper else tint
    return remember(skin.tone, theme, own, light, if (skin.tone == "stage") tint else null) { Palettes.of(skin.tone, theme, theme?.tint ?: own ?: Themes.openify.tint, light, tint) }
}

/** Whether some lines of a picture are so bright that Android's own signs on them have to be dark. */
internal fun bright(c: Cover, lines: IntRange = 0..2): Boolean { val n = Pixels.N; var sum = 0.0; for (y in lines) for (x in 0 until n) sum += luminance(c.pixels[y * n + x]); return sum / (n * lines.count()) > .36 }

/**
 * The whole app. The state is filled by the phone's side, the design says what it looks like.
 * [bars] hears whether the system's icons at the top and at the bottom have something bright behind them.
 */
@Composable
fun App(state: AppState, actions: Actions, edges: Edges = Edges(), night: Boolean = true, bars: (Boolean, Boolean) -> Unit = { _, _ -> }) {
    val design = state.design ?: return
    val skin = remember(design) { Skin(design.skin) }
    val saved = rememberSaveableStateHolder()
    CompositionLocalProvider(LocalApp provides state, LocalActs provides actions, LocalSkin provides skin, LocalEdges provides edges) {
        CompositionLocalProvider(LocalInk provides gliding(paletteNow(state, skin, night))) {
            BoxWithConstraints(Modifier.fillMaxSize().background(ink.ground)) {
                val wide = maxWidth >= 700.dp && maxWidth > maxHeight
                SideEffect { state.wide = wide; state.tablet = maxOf(maxWidth, maxHeight) >= 700.dp && minOf(maxWidth, maxHeight) >= 560.dp }
                val layout = if (wide) design.tablet else design.phone
                val bright = ink.p.light
                // Pixel leaves the ground free up there; only single squares fly past the clock.
                val behind = if (layout.page(state.page)?.edge == true && skin.family != "pixel") cover(state.now.song) else null
                // The Cover design darkens its picture there.
                val top = if (behind == null) bright else if (skin.tone == "stage") bright else bright(behind)
                val low = state.low?.bright ?: bright
                LaunchedEffect(top, low) { bars(top, low) }
                val page: @Composable (Modifier) -> Unit = { m ->
                    Box(m) {
                        val id = state.page
                        saved.SaveableStateProvider(design.slug + id) {
                            val p = layout.page(id)
                            if (p != null) Box(if (p.edge) Modifier.fillMaxSize() else Modifier.fillMaxSize().padding(top = edges.top)) { Show(p.body, Modifier.fillMaxSize()) } else FunctionPage(id)
                        }
                    }
                }
                val frame = layout.frame
                val around = remember(frame) { if (frame == null) Around() else Around(frame.holds("nav"), frame.holds("disc", "play")) }
                CompositionLocalProvider(LocalSlot provides { m -> CompositionLocalProvider(LocalAround provides around) { page(m) } }) {
                    if (frame != null) Show(frame, Modifier.fillMaxSize()) else page(Modifier.fillMaxSize())
                    Sheets(wide)
                    Toast()
                }
            }
        }
    }
}

@Composable
private fun BoxScope.Toast() {
    val a = app; val i = ink
    var text by remember { mutableStateOf("") }
    LaunchedEffect(a.toast) { if (a.toast.isNotEmpty()) { text = a.toast; delay(3200); a.toast = "" } }
    AnimatedVisibility(a.toast.isNotEmpty(), Modifier.align(Alignment.TopCenter).padding(top = LocalEdges.current.top + 10.dp, start = 16.dp, end = 16.dp), enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
        Box(Modifier.clip(round(if (skin.family == "pixel") 0f else 22f)).background(i.text).padding(18.dp, 12.dp)) { if (skin.family == "pixel" || skin.family == "disc") Say(text, if (skin.family == "pixel") 21f else 25f, color = i.ground, lines = 3) else Read(text, 15f, color = i.ground, lines = 3) }
    }
}

/** What comes up from the bottom: where to play, the sleep timer, what to do with a song, the code for a PC. */
@Composable
private fun BoxScope.Sheets(wide: Boolean) {
    val a = app; val s = skin; val i = ink
    LaunchedEffect(a.link.askCode) { if (a.link.askCode != null) a.sheet = "code" else if (a.sheet == "code") a.sheet = "" }
    // The disc shows this one itself.
    val inDisc = a.sheet == "device" && (a.layout?.page(a.page)?.body?.holds("disc") == true || a.layout?.frame?.holds("disc") == true)
    val show = a.sheet.isNotEmpty() && !inDisc
    var kind by remember { mutableStateOf("") }
    if (show) kind = a.sheet
    AnimatedVisibility(show, Modifier.matchParentSize(), enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = s.scrim)).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close") { a.sheet = "" })
    }
    AnimatedVisibility(show, Modifier.align(Alignment.BottomCenter), enter = slideInVertically(tween(230)) { it }, exit = slideOutVertically(tween(180)) { it }) {
        val r = when (s.family) { "pixel" -> 0f; "soft" -> 32f; "disc" -> 0f; else -> 20f }
        Column((if (wide) Modifier.width(480.dp) else Modifier.fillMaxWidth()).clip(RoundedCornerShape(topStart = r.dp, topEnd = r.dp)).background(if (s.family == "panels") i.p.let { Color(mix(it.key, .8f, it.ground)) } else i.ground)
            .clickable(remember { MutableInteractionSource() }, null) {}.padding(top = if (s.family == "pixel" || s.family == "disc") 18.dp else 10.dp, bottom = LocalEdges.current.bottom + if (s.family == "pixel") 0.dp else 16.dp)) {
            if (s.family != "pixel" && s.family != "disc") Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp).size(36.dp, 4.dp).clip(round(99f)).background(i.muted.copy(alpha = .5f)))
            when (kind) { "device" -> DeviceSheet(); "sleep" -> SleepSheet(); "song" -> SongSheet(); "code" -> CodeSheet() }
        }
    }
}

@Composable
private fun SheetTitle(text: String) = Fit(text, when (skin.family) { "pixel" -> 34f; "disc" -> 48f; "soft" -> 25f; else -> 19f }, 16f, Modifier.padding(start = (skin.side + if (skin.family == "soft") 4 else 0).dp, end = skin.side.dp, bottom = 14.dp), lines = 2)

@Composable
private fun DeviceSheet() {
    val a = app; val x = acts; val pc = a.device == Device.PC; val l = a.link; val n = a.now; val s = skin
    SheetTitle("Where should it play?")
    val pcNote = if (l.connected) "Linked over ${l.via}" else if (l.known) "Not reachable right now" else "On your Wi-Fi, by Bluetooth or USB"
    val here = { x.use(Device.PHONE) }
    val there: () -> Unit = { if (l.known) x.use(Device.PC) else a.go("link") }
    if (s.family == "pixel") Keys(2, 2) { k, w -> if (k == 0) Key(if (a.tablet) "tablet" else "phone", phoneName(a), w, hot = !pc, height = 142f, px = 5f, onClick = here) else Key("pc", if (l.known) l.label else "Find a PC", w, hot = pc, height = 142f, px = 5f, onClick = there) }
    else {
        Line(phoneName(a), if (pc) "Paused, keeps its place" else "Playing here", icon = if (a.tablet) "tablet" else "phone", on = !pc, last = false, end = { if (!pc) Icon("check", if (s.grouped) ink.onSecond else ink.accent, Modifier.padding(end = 10.dp)) }, onClick = here)
        Line(if (l.known) l.label else "Find a PC", pcNote, icon = "pc", on = pc, first = false, end = { if (pc) Icon("check", if (s.grouped) ink.onSecond else ink.accent, Modifier.padding(end = 10.dp)) }, onClick = there)
    }
    Spacer(Modifier.height(if (s.family == "pixel") 14.dp else 12.dp))
    Slide(if (pc) "PC volume" else "Volume", n.volume / 100f, "${n.volume}", icon = if (s.family == "soft") "volume" else "") { x.volume(Math.round(it * 100)) }
    Spacer(Modifier.height(if (s.family == "pixel") 18.dp else 12.dp))
    val ids = if (l.connected) listOf("handoff", if (pc) "outputs" else "link", "stream") else listOf("link", "stream")
    Keys(ids.size, ids.size) { k, w -> fn(ids[k])?.let { f -> Key(f.icon, f.label, w, f.on, name = f.name, small = ids.size > 2) { f.run(); if (ids[k] == "handoff") a.sheet = "" } } }
}

@Composable
private fun SleepSheet() {
    val a = app; val x = acts; val n = a.now
    SheetTitle(if (n.sleepUntil > 0) "Stops in ${sleepText(a)}" else "Stop playing after")
    val list = listOf(10, 15, 30, 45, 60, 90)
    Keys(3, list.size) { k, w -> Key("", "${list[k]} min", w, height = if (skin.family == "pixel") 66f else 54f) { x.sleep(list[k]); a.sheet = "" } }
    Spacer(Modifier.height(skin.gap.dp))
    Keys(2, 2) { k, w -> if (k == 0) Key("", "End of song", w, height = if (skin.family == "pixel") 66f else 54f) { x.sleep(-1); a.sheet = "" } else Key("", "Off", w, height = if (skin.family == "pixel") 66f else 54f, hot = n.sleepUntil <= 0) { x.sleep(0); a.sheet = "" } }
}

@Composable
private fun SongSheet() {
    val a = app; val x = acts; val s = a.sheetSong ?: return
    val done: (() -> Unit) -> () -> Unit = { f -> { f(); a.sheet = "" } }
    SheetTitle(s.title)
    val rows = buildList<Triple<String, String, () -> Unit>> {
        add(Triple("next", "Play next", done { x.playNext(s) }))
        add(Triple("queue", "Add to the end", done { x.enqueue(s) }))
        if (s.source == Source.PHONE || a.device == Device.PC) add(Triple(if (a.isLiked(s)) "star" else "star0", if (a.isLiked(s)) "Remove from favourites" else "Add to favourites", done { x.likeSong(s) }))
        if (s.source == Source.PC && a.link.canStream) add(Triple("phone", "Play on ${phoneName(a).lowercase()}", done { x.playHere(s, listOf(s)) }))
        if (s.source == Source.YOUTUBE) add(Triple("download", "Save on ${phoneName(a).lowercase()}", done { x.youtubeDownload(s) }))
        val f = a.library.firstOrNull { it.id == s.folder }
        if (f != null && a.page != "folder:" + f.id) add(Triple("folder", "Open ${f.name}") { a.go("folder:" + f.id) })
    }
    rows.forEachIndexed { k, r -> Line(r.second, icon = r.first, first = k == 0, last = k == rows.lastIndex, height = 62f, onClick = r.third) }
}

@Composable
private fun CodeSheet() {
    val a = app; val x = acts; val p = a.link.askCode
    var code by remember(p) { mutableStateOf("") }
    SheetTitle("Type the code from your PC")
    Note("${p?.name?.ifEmpty { null } ?: "The PC"} shows six digits. You only need them once.")
    Spacer(Modifier.height(6.dp))
    Field(code, "000000", icon = "key", number = true, done = { if (code.length == 6) x.code(code) }) { v -> code = v.filter { it.isDigit() }.take(6); if (code.length == 6) x.code(code) }
    if (a.link.codeError.isNotEmpty()) Note(a.link.codeError, color = ink.text)
    Spacer(Modifier.height(12.dp))
    Big("Link", enabled = code.length == 6) { x.code(code) }
}
