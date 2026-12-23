package com.arcioth.tntron.core

/** Which player the screens control right now. */
enum class Device { PHONE, PC }

enum class Repeat {
    OFF, ALL, ONE;

    fun next(): Repeat = when (this) { OFF -> ALL; ALL -> ONE; ONE -> OFF }
}

/** Where a song's sound comes from. */
enum class Source { PHONE, PC, YOUTUBE, PODCAST }

/** One song. [id] is what plays it: a content address on the phone, a file path on the PC, a web address online. */
data class Song(
    val id: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val folder: String = "",
    val durationMs: Long = 0,
    val source: Source = Source.PHONE,
    /** Web address of a picture, for songs that do not carry one themselves. */
    val art: String = "",
)

/** Every folder with music in it is a playlist. PC folders list their songs only once they are opened. */
data class Folder(
    val id: String,
    val name: String,
    val songs: List<Song> = emptyList(),
    val count: Int = songs.size,
    val source: Source = Source.PHONE,
    /** Lends the folder its picture while its songs are not known yet. */
    val face: Song? = null,
)

data class LyricLine(val ms: Long, val text: String, val translated: String = "")

data class Lyrics(val lines: List<LyricLine>, val synced: Boolean, val from: String = "") {
    /** Index of the line being sung at [ms], or -1 before the first one. */
    fun at(ms: Long): Int {
        if (!synced) return -1
        var lo = 0
        var hi = lines.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].ms <= ms) { found = mid; lo = mid + 1 } else hi = mid - 1
        }
        return found
    }
}

/** The PC's sound settings, one to one. */
data class Sound(
    val preset: String = "Flat",
    val bass: Int = 0,
    val mid: Int = 0,
    val treble: Int = 0,
    val spatial: Boolean = false,
    val spatialHz: Float = .08f,
    val speed: Float = 1f,
    val pitch: Float = 0f,
    /** Pitch follows the speed, like a record player. */
    val linkPitch: Boolean = false,
) {
    val eq: List<Int> get() = listOf(bass, mid, treble)

    fun withBand(band: Int, db: Int): Sound {
        val v = db.coerceIn(-12, 12)
        return when (band) { 0 -> copy(bass = v, preset = "Custom"); 1 -> copy(mid = v, preset = "Custom"); else -> copy(treble = v, preset = "Custom") }
    }

    fun withPreset(name: String): Sound {
        val p = PRESETS.firstOrNull { it.name == name } ?: return this
        return copy(preset = p.name, bass = p.bass, mid = p.mid, treble = p.treble, spatial = p.spatial, spatialHz = if (p.spatial) .08f else spatialHz)
    }

    data class Preset(val name: String, val short: String, val bass: Int, val mid: Int, val treble: Int, val spatial: Boolean = false)

    companion object {
        val PRESETS = listOf(
            Preset("Flat", "Flat", 0, 0, 0),
            Preset("Bass Boost", "Bass Boost", 6, 0, 1),
            Preset("Vocal", "Vocal", -1, 4, 2),
            Preset("Warm", "Warm", 3, 1, -2),
            Preset("Rock", "Rock", 5, -1, 4),
            Preset("8D Spatial", "8D", 2, 0, 1, true),
        )
        /** Speed and pitch pairs from the PC's speed studio. */
        val SPEEDS = listOf("Nightcore" to (1.25f to 3f), "Slowed" to (.85f to -2f), "Vaporwave" to (.75f to -4f), "Normal" to (1f to 0f))
    }
}

/** Numbers look the same in every language of the phone, also where they are read again later. */
fun fmt(pattern: String, vararg values: Any): String = String.format(java.util.Locale.ROOT, pattern, *values)

fun clock(ms: Long): String {
    val s = (ms.coerceAtLeast(0) + 200) / 1000
    return if (s >= 3600) fmt("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else fmt("%d:%02d", s / 60, s % 60)
}

/** +6, 0, −2: with a real minus sign. */
fun signed(n: Int): String = if (n > 0) "+$n" else if (n < 0) "\u2212${-n}" else "0"

fun signed(n: Float): String {
    val r = Math.round(n * 10)
    return if (r % 10 == 0) signed(r / 10) else (if (r > 0) "+" else "\u2212") + fmt("%d.%d", Math.abs(r) / 10, Math.abs(r) % 10)
}

fun songs(n: Int): String = if (n == 1) "1 song" else "$n songs"
