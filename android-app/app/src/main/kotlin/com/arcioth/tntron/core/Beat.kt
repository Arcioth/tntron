package com.arcioth.tntron.core

import kotlin.math.*

/**
 * Listens to the music and finds what moves with it: 16 bars, the beat and the tempo.
 * Same bands and maths as the PC, which reads the whole file first; here it happens while the song plays.
 */
class Beat {
    /** What was heard at one moment of the song. */
    class Frame(val timeUs: Long, val bands: FloatArray, val beat: Float)

    private val ring = arrayOfNulls<Frame>(RING)
    @Volatile private var head = 0
    @Volatile var bpm = 0
        private set

    private var rate = 44_100
    private var channels = 2
    private val win = FloatArray(WINDOW)
    private val hann = FloatArray(WINDOW) { .5f * (1 - cos(2 * PI * it / (WINDOW - 1)).toFloat()) }
    private val coeff = FloatArray(BANDS) { (2 * cos(2 * PI * FREQS[it] / RATE)).toFloat() }
    private var filled = 0
    private var sum = 0f; private var got = 0; private var due = 0.0
    private var low = 0f
    private var top = .6f; private var topFlux = .4f
    private val flux = FloatArray(FPS * 24); private var fluxAt = 0; private var fluxN = 0

    fun start(rate: Int, channels: Int) { this.rate = rate; this.channels = channels; clear() }

    /** After a jump: nothing heard before belongs to what comes now. */
    fun clear() { filled = 0; sum = 0f; got = 0; due = 0.0; low = 0f; for (i in ring.indices) ring[i] = null }

    /** For a new song. */
    fun forget() { clear(); fluxN = 0; fluxAt = 0; bpm = 0; top = .6f; topFlux = .4f }

    /** Takes [frames] frames; [sample] gives the value of one of them, [timeUs] is when the first one is heard. */
    inline fun feed(timeUs: Long, frames: Int, sample: (Int) -> Float) { for (i in 0 until frames) push(sample(i), timeUs, i) }

    fun push(v: Float, timeUs: Long, i: Int) {
        // Average down to 8000 samples a second.
        sum += v; got++; due += RATE.toDouble() / rate
        if (due < 1) return
        due -= 1
        win[filled++] = sum / got; sum = 0f; got = 0
        if (filled == WINDOW) {
            look(timeUs + i * 1_000_000L / rate - WINDOW * 500_000L / RATE)
            // Half of the window stays, which gives 50 looks a second.
            System.arraycopy(win, WINDOW / 2, win, 0, WINDOW / 2); filled = WINDOW / 2
        }
    }

    private fun look(timeUs: Long) {
        val bands = FloatArray(BANDS); var lows = 0f; var most = 0f
        for (b in 0 until BANDS) {
            var s1 = 0f; var s2 = 0f; val c = coeff[b]
            for (n in 0 until WINDOW) { val s0 = win[n] * hann[n] + c * s1 - s2; s2 = s1; s1 = s0 }
            val m = ln(1 + sqrt((s1 * s1 + s2 * s2 - c * s1 * s2).coerceAtLeast(0f)) * .28f)
            bands[b] = m; most = max(most, m); if (b < 5) lows += m
        }
        val f = (lows - low).coerceAtLeast(0f)
        low = low * .6f + lows * .4f
        // Loudest so far, slowly forgotten, so quiet songs move as well.
        top = max(most, max(.35f, top * .9995f)); topFlux = max(f, max(.12f, topFlux * .999f))
        for (b in 0 until BANDS) bands[b] = (bands[b] / top).coerceIn(0f, 1f).pow(.85f)
        flux[fluxAt] = f; fluxAt = (fluxAt + 1) % flux.size; fluxN++
        if (fluxN >= FPS * 8 && fluxN % (FPS * 2) == 0) tempo()
        ring[head] = Frame(timeUs, bands, (f / topFlux).coerceIn(0f, 1f).pow(.75f))
        head = (head + 1) % RING
    }

    private fun tempo() {
        val n = min(fluxN, flux.size)
        val v = FloatArray(n) { flux[(fluxAt - n + it + flux.size * 2) % flux.size] }
        var mean = 0f; for (x in v) mean += x; mean /= n
        // How well the song fits onto itself when moved by l looks.
        val far = min(FPS * 60 / SLOWEST * 4 + 2, n / 2)
        val fit = DoubleArray(far) { l -> var a = 0.0; for (i in 0 until n - l) a += (v[i] - mean) * (v[i + l] - mean); a / (n - l) }
        var best = 0; var score = 0.0
        for (b in SLOWEST..FASTEST) {
            // The 2nd, 3rd and 4th beat have to fit as well; far ones tell close tempos apart.
            var a = 0.0; var k = 0
            for (m in 1..4) { val lag = 60.0 * FPS / b * m; val l = lag.toInt(); if (l + 1 >= far) break; a += fit[l] + (fit[l + 1] - fit[l]) * (lag - l); k++ }
            if (k == 0) continue
            // Between two tempos that both fit, the one people tap along to.
            val s = a / k * exp(-.5 * ((ln(b / 118.0) / ln(2.0)) / .9).pow(2))
            if (s > score) { score = s; best = b }
        }
        bpm = best
    }

    /** What is heard at [timeUs], or null when that part has not been listened to. */
    fun at(timeUs: Long): Frame? {
        val h = head
        var last: Frame? = null
        for (k in 1..RING) {
            val f = ring[(h - k + RING) % RING] ?: break
            if (f.timeUs <= timeUs) return if (timeUs - f.timeUs < 200_000) f else last
            last = f
        }
        return null
    }

    companion object {
        const val BANDS = 16
        private const val RATE = 8000
        private const val WINDOW = 320
        private const val FPS = 50
        private const val RING = 512
        private const val SLOWEST = 65
        private const val FASTEST = 185
        private val FREQS = floatArrayOf(55f, 75f, 100f, 135f, 180f, 240f, 320f, 430f, 575f, 770f, 1030f, 1380f, 1850f, 2400f, 3000f, 3600f)
    }
}
