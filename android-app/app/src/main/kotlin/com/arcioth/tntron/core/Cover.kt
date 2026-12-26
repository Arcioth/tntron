package com.arcioth.tntron.core

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A fixed random number for a square, so the same squares fall away every time. */
fun noise(x: Int, y: Int): Float {
    val n = sin(x * 127.1 + y * 311.7) * 43758.5453
    return (n - floor(n)).toFloat()
}

/** Turns cover art into pixel art and finds the colours that carry it. */
object Pixels {
    const val N = 24
    private const val COLOURS = 14

    /** Averages [src] ([w] x [h], 0xAARRGGBB) down to 24 x 24 squares in a handful of colours. */
    fun shrink(src: IntArray, w: Int, h: Int): IntArray {
        val side = min(w, h)
        val ox = (w - side) / 2; val oy = (h - side) / 2
        val small = IntArray(N * N)
        for (y in 0 until N) for (x in 0 until N) {
            val x0 = ox + x * side / N; val x1 = max(x0 + 1, ox + (x + 1) * side / N)
            val y0 = oy + y * side / N; val y1 = max(y0 + 1, oy + (y + 1) * side / N)
            var r = 0L; var g = 0L; var b = 0L; var n = 0
            // The middle of each square decides, which keeps edges sharp.
            val mx = (x1 - x0) / 5; val my = (y1 - y0) / 5
            for (sy in y0 + my until max(y0 + my + 1, y1 - my)) for (sx in x0 + mx until max(x0 + mx + 1, x1 - mx)) {
                val c = src[min(sy, h - 1) * w + min(sx, w - 1)]
                r += c.r; g += c.g; b += c.b; n++
            }
            small[y * N + x] = argb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        }
        return quantize(small)
    }

    /** Few colours, picked from the picture itself, are what makes it look drawn instead of blurred. */
    private fun quantize(px: IntArray): IntArray {
        // Start from colours that are far apart, then settle.
        val centres = ArrayList<FloatArray>()
        val lab = Array(px.size) { val o = oklch(px[it]); floatArrayOf(o[0].toFloat(), (o[1] * kotlin.math.cos(Math.toRadians(o[2]))).toFloat() * 1.4f, (o[1] * sin(Math.toRadians(o[2]))).toFloat() * 1.4f) }
        fun d(a: FloatArray, b: FloatArray): Float { val x = a[0] - b[0]; val y = a[1] - b[1]; val z = a[2] - b[2]; return x * x + y * y + z * z }
        centres.add(lab[N * N / 2 + N / 2].clone())
        val near = FloatArray(px.size) { d(lab[it], centres[0]) }
        while (centres.size < COLOURS) {
            var far = 0
            for (i in px.indices) if (near[i] > near[far]) far = i
            if (near[far] < .0009f) break
            centres.add(lab[far].clone())
            for (i in px.indices) near[i] = min(near[i], d(lab[i], centres.last()))
        }
        val owner = IntArray(px.size)
        repeat(6) {
            for (i in px.indices) { var best = 0; var bd = Float.MAX_VALUE; for (c in centres.indices) { val v = d(lab[i], centres[c]); if (v < bd) { bd = v; best = c } }; owner[i] = best }
            for (c in centres.indices) {
                val s = FloatArray(3); var n = 0
                for (i in px.indices) if (owner[i] == c) { for (k in 0..2) s[k] += lab[i][k]; n++ }
                if (n > 0) for (k in 0..2) centres[c][k] = s[k] / n
            }
        }
        val out = IntArray(centres.size) { c ->
            var r = 0; var g = 0; var b = 0; var n = 0
            for (i in px.indices) if (owner[i] == c) { r += px[i].r; g += px[i].g; b += px[i].b; n++ }
            if (n == 0) 0xFF000000.toInt() else argb(r / n, g / n, b / n)
        }
        return IntArray(px.size) { out[owner[it]] }
    }

    /** The colour people would name the picture by, a bright partner for it, and its darkest corner. */
    fun tint(px: IntArray): Tint {
        val count = HashMap<Int, Int>()
        for (c in px) count[c] = (count[c] ?: 0) + 1
        val all = count.keys.map { it to oklch(it) }
        fun size(c: Int) = (count[c] ?: 0) / px.size.toDouble()
        val strong = all.maxByOrNull { (c, o) -> o[1] * (.35 + min(size(c), .35)) * (1 - kotlin.math.abs(o[0] - .52)) }!!
        val bright = all.maxByOrNull { (c, o) -> (o[0] * .9 + o[1] * 2.2) * (.3 + min(size(c), .12) * 3) * if (hueGap(o[2], strong.second[2]) > 40 && o[1] > .06) 1.25 else 1.0 }!!
        val deep = all.minByOrNull { (c, o) -> o[0] - min(size(c), .2) * .5 }!!
        val s = strong.second; val b = bright.second; val d = deep.second
        return Tint(
            oklch(s[0].coerceIn(.38, .62), s[1], s[2]),
            oklch(b[0].coerceIn(.74, .92), b[1], b[2]),
            oklch(d[0].coerceIn(.13, .3), d[1].coerceAtMost(.12), d[2]),
        )
    }

    private fun hueGap(a: Double, b: Double): Double { val d = kotlin.math.abs(a - b) % 360; return if (d > 180) 360 - d else d }

    /** A cover for songs that have none: the play mark over a pattern that belongs to the name. */
    fun blank(name: String): IntArray {
        val seed = name.fold(7) { a, c -> a * 31 + c.code }
        val h = ((seed ushr 3) % 360).toDouble()
        return logo(oklch(.26, .07, h), oklch(.34, .09, h), oklch(.8, .14, h + 40), seed)
    }

    /** tntron's own mark in three colours, for when nothing plays. */
    fun logo(ground: Int, dim: Int, mark: Int, seed: Int = 7): IntArray {
        return IntArray(N * N) { i ->
            val x = i % N; val y = i / N
            // The mark's triangle, 10 wide and 12 high, falling apart to the left.
            val mx = x - 7; val my = y - 6
            val inside = mx in 0..10 && my in 0..11 && kotlin.math.abs(my - 5.5) <= 6 - mx * .56
            when {
                inside && noise(x + seed % 50, y) < (mx + 2) / 4f -> mark
                mx in -4..-1 && my in 0..11 && noise(x + seed % 50, y) < .3f + mx * .06f -> mark
                noise(x + seed % 97, y + seed % 31) > .72f -> dim
                else -> ground
            }
        }
    }

    /** Which squares of the picture are left when the song is at [pos] (0..1), for a picture [rows] high. */
    inline fun dissolve(rows: Int, pos: Float, beat: Float = 0f, put: (x: Int, y: Int, src: Int, alpha: Float) -> Unit) {
        val off = rows - N + if (rows < N) 3 else 0
        val fade = max(3, off + 1)
        for (y in 0 until rows) for (x in 0 until N) {
            val n = noise(x, y)
            val top = if (y < fade) TOP[min(2, y * 3 / fade)] else 1f
            val keep = min(1f, max(.05f, (x - pos * N + 4.5f) / 8f)) * top
            val src = (y - off).coerceIn(0, N - 1) * N + x
            if (n > keep || x + y == 0) {
                if (keep > .1f && n < keep + .13f + beat * .1f && x > 3) put(x - 1 - ((n * 97).toInt() % 4) - (beat * 2.2f * n).toInt(), y, src, .5f)
            } else put(x, y, src, if (keep < .35f) .75f else 1f)
        }
    }

    val TOP = floatArrayOf(.03f, .14f, .5f)
}
