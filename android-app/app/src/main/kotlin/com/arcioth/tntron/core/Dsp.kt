package com.arcioth.tntron.core

import kotlin.math.*

/**
 * The PC's sound filters, worked out sample by sample on the phone. The PC hands ffmpeg a line like
 * `equalizer=f=90:width_type=o:width=2:g=6,apulsator=hz=0.08`; the same line builds the same filters here,
 * so presets and extensions sound alike on both.
 */
class Dsp(private val rate: Int) {
    private var stages: List<Stage> = emptyList()
    private var line = ""
    /** Pitch an extension asked for on top of the user's own (ffmpeg's rubberband). */
    var pitch = 1f
        private set
    val idle: Boolean get() = stages.isEmpty()

    /** Takes over a new filter line. Filters that stay keep their memory, so turning a knob does not click. */
    fun set(filters: String) {
        if (filters == line) return
        line = filters
        val old = stages.toMutableList()
        pitch = 1f
        stages = parse(filters).mapNotNull { (name, o) ->
            if (name == "rubberband") { pitch *= o.f("pitch-scale", 1f).coerceIn(.25f, 4f); return@mapNotNull null }
            val made = make(name, o) ?: return@mapNotNull null
            val same = old.firstOrNull { it.javaClass == made.javaClass && it.takeOver(made) }
            if (same != null) { old.remove(same); same } else made
        }
    }

    fun reset() = stages.forEach { it.reset() }

    /** Runs [frames] stereo frames of [b] (left, right, left, …) through every filter. */
    fun run(b: FloatArray, frames: Int) {
        for (s in stages) s.run(b, frames)
        if (stages.isNotEmpty()) for (i in 0 until frames * 2) b[i] = soften(b[i])
    }

    private fun make(name: String, o: Options): Stage? = when (name) {
        "equalizer" -> peak(o.f("f", o.f("frequency", 1000f)), width(o, 1f), o.f("g", o.f("gain", 0f)))
        "bass" -> shelf(o.f("f", o.f("frequency", 100f)), o.f("g", o.f("gain", 0f)), false)
        "treble" -> shelf(o.f("f", o.f("frequency", 3000f)), o.f("g", o.f("gain", 0f)), true)
        "lowpass" -> pass(o.f("f", o.f("frequency", 500f)), false)
        "highpass" -> pass(o.f("f", o.f("frequency", 3000f)), true)
        "apulsator" -> Pulsator(rate, o.s("mode", "sine"), o.f("hz", 2f), o.f("amount", 1f), o.f("width", 1f), o.f("offset_l", 0f), o.f("offset_r", .5f))
        "stereowiden" -> Widen(max(1, (o.f("delay", 20f) * rate / 1000).toInt()), o.f("feedback", .3f), o.f("crossfeed", .3f), o.f("drymix", .8f))
        "aecho" -> Echo(o.f("in_gain", o.at(0, .6f)), o.f("out_gain", o.at(1, .3f)), o.s("delays", o.raw(2, "1000")).split('|').map { max(1, ((it.toFloatOrNull() ?: 1000f) * rate / 1000).toInt()) }, o.s("decays", o.raw(3, "0.5")).split('|').map { it.toFloatOrNull() ?: .5f })
        "extrastereo" -> Extra(o.f("m", o.at(0, 2.5f)))
        "volume" -> Gain(o.s("volume", o.raw(0, "1")).let { if (it.endsWith("dB")) 10f.pow((it.dropLast(2).toFloatOrNull() ?: 0f) / 20) else it.toFloatOrNull() ?: 1f })
        else -> null
    }

    /** Width in octaves becomes the `alpha` of the well-known audio cookbook. */
    private fun width(o: Options, d: Float): (Double) -> Double {
        val w = o.f("w", o.f("width", d)).toDouble()
        return when (o.s("t", o.s("width_type", "q")).first()) {
            'o' -> { w0 -> sin(w0) * sinh(ln(2.0) / 2 * w * w0 / sin(w0)) }
            'h' -> { w0 -> sin(w0) / (2 * (w0 * rate / (2 * PI)) / w) }
            else -> { w0 -> sin(w0) / (2 * w) }
        }
    }

    private fun angle(f: Float) = 2 * PI * f.coerceIn(10f, rate * .49f) / rate

    private fun peak(f: Float, alpha: (Double) -> Double, g: Float): Stage {
        val a = 10.0.pow(g / 40.0); val w = angle(f); val al = alpha(w)
        return Biquad(1 + al * a, -2 * cos(w), 1 - al * a, 1 + al / a, -2 * cos(w), 1 - al / a, "peak$f")
    }

    private fun pass(f: Float, high: Boolean): Stage {
        val w = angle(f); val al = sin(w) / (2 * .7071); val c = cos(w)
        return if (high) Biquad((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al, "high") else Biquad((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + al, -2 * c, 1 - al, "low")
    }

    private fun shelf(f: Float, g: Float, high: Boolean): Stage {
        val a = 10.0.pow(g / 40.0); val w = angle(f); val c = cos(w); val b = 2 * sqrt(a) * (sin(w) / 2 * sqrt(2.0)); val s = if (high) -1 else 1
        return Biquad(a * ((a + 1) - s * (a - 1) * c + b), s * 2 * a * ((a - 1) - s * (a + 1) * c), a * ((a + 1) - s * (a - 1) * c - b), (a + 1) + s * (a - 1) * c + b, -s * 2 * ((a - 1) + s * (a + 1) * c), (a + 1) + s * (a - 1) * c - b, "shelf$high")
    }

    companion object {
        /** The filter line the PC builds from the sound settings. */
        fun line(s: Sound, extra: Collection<String> = emptyList()): String = buildList {
            if (s.bass != 0) add("equalizer=f=90:width_type=o:width=2:g=${s.bass}")
            if (s.mid != 0) add("equalizer=f=1200:width_type=o:width=2:g=${s.mid}")
            if (s.treble != 0) add("equalizer=f=7500:width_type=o:width=2:g=${s.treble}")
            if (s.spatial) add("apulsator=mode=sine:hz=${s.spatialHz}:amount=0.85,stereowiden=delay=20:feedback=0.3,aecho=0.8:0.88:40:0.3")
            extra.filterTo(this) { it.isNotBlank() }
        }.joinToString(",")

        /** `name=key=value:key=value,name=…`, with or without mpv's `lavfi=[…]` around it. */
        fun parse(line: String): List<Pair<String, Options>> = line.replace("lavfi=[", "").replace("lavfi=", "").replace("[", "").replace("]", "").replace("\"", "").split(',', ';').mapNotNull { p ->
            val t = p.trim(); if (t.isEmpty()) return@mapNotNull null
            t.substringBefore('=').trim() to Options(t.substringAfter('=', "").split(':').filter { it.isNotEmpty() })
        }

        /** Loud parts are rounded off instead of cut. */
        fun soften(v: Float): Float { val a = abs(v); return if (a <= .9f) v else sign(v) * (.9f + .1f * tanh((a - .9f) / .1f)) }
    }

    class Options(private val parts: List<String>) {
        private val named = parts.filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
        fun s(k: String, d: String) = named[k] ?: d
        fun f(k: String, d: Float) = named[k]?.toFloatOrNull() ?: d
        fun raw(i: Int, d: String) = parts.getOrNull(i)?.takeIf { '=' !in it } ?: d
        fun at(i: Int, d: Float) = raw(i, "").toFloatOrNull() ?: d
    }

    private abstract class Stage {
        abstract fun run(b: FloatArray, frames: Int)
        abstract fun reset()
        /** Continues with the settings of [n] if that works without a break. */
        open fun takeOver(n: Stage): Boolean = false
    }

    private class Biquad(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double, private val kind: String) : Stage() {
        private var c = doubleArrayOf(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        private val z = DoubleArray(4)
        override fun run(b: FloatArray, frames: Int) {
            val c0 = c[0]; val c1 = c[1]; val c2 = c[2]; val c3 = c[3]; val c4 = c[4]
            for (ch in 0..1) {
                var z1 = z[ch * 2]; var z2 = z[ch * 2 + 1]; var i = ch
                repeat(frames) { val x = b[i].toDouble(); val y = c0 * x + z1; z1 = c1 * x - c3 * y + z2; z2 = c2 * x - c4 * y; b[i] = y.toFloat(); i += 2 }
                z[ch * 2] = if (abs(z1) < 1e-20) 0.0 else z1; z[ch * 2 + 1] = if (abs(z2) < 1e-20) 0.0 else z2
            }
        }
        override fun reset() = z.fill(0.0)
        override fun takeOver(n: Stage): Boolean { val o = n as Biquad; if (o.kind != kind) return false; c = o.c; return true }
    }

    private class Pulsator(private val rate: Int, private var mode: String, private var hz: Float, private var amount: Float, private var width: Float, private val offL: Float, private val offR: Float) : Stage() {
        private var phase = 0.0
        private fun wave(off: Float): Float {
            val p = (phase / width.coerceIn(.01f, 1.99f) + off).let { if (it > 1) it % 1 else it }
            return amount * when (mode) { "triangle" -> if (p > .75) (p - .75) * 4 - 1 else if (p > .25) -4 * p + 2 else p * 4; "square" -> if (p < .5) -1.0 else 1.0; "sawup" -> p * 2 - 1; "sawdown" -> 1 - p * 2; else -> sin(p * 2 * PI) }.toFloat()
        }
        override fun run(b: FloatArray, frames: Int) {
            val step = hz.toDouble() / rate
            for (i in 0 until frames) {
                b[i * 2] *= wave(offL) * .5f + amount / 2 + 1 - amount
                b[i * 2 + 1] *= wave(offR) * .5f + amount / 2 + 1 - amount
                phase += step; if (phase >= 1) phase %= 1.0
            }
        }
        override fun reset() {}
        override fun takeOver(n: Stage): Boolean { val o = n as Pulsator; mode = o.mode; hz = o.hz; amount = o.amount; width = o.width; return true }
    }

    private class Widen(private val delay: Int, private var feedback: Float, private var cross: Float, private var dry: Float) : Stage() {
        private val mem = FloatArray(delay * 2); private var at = 0
        override fun run(b: FloatArray, frames: Int) {
            for (i in 0 until frames) {
                val l = b[i * 2]; val r = b[i * 2 + 1]
                b[i * 2] = dry * l - cross * r - feedback * mem[at + 1]
                b[i * 2 + 1] = dry * r - cross * l - feedback * mem[at]
                mem[at] = l; mem[at + 1] = r; at = (at + 2) % mem.size
            }
        }
        override fun reset() = mem.fill(0f)
        override fun takeOver(n: Stage): Boolean { val o = n as Widen; if (o.delay != delay) return false; feedback = o.feedback; cross = o.cross; dry = o.dry; return true }
    }

    private class Echo(private var inGain: Float, private var outGain: Float, private val delays: List<Int>, private var decays: List<Float>) : Stage() {
        private val size = delays.max(); private val mem = FloatArray(size * 2); private var at = 0
        override fun run(b: FloatArray, frames: Int) {
            for (i in 0 until frames) {
                for (ch in 0..1) {
                    val x = b[i * 2 + ch]; var y = x * inGain
                    for (k in delays.indices) y += mem[((at + size - delays[k]) % size) * 2 + ch] * (decays.getOrNull(k) ?: 0f)
                    mem[at * 2 + ch] = x; b[i * 2 + ch] = y * outGain
                }
                at = (at + 1) % size
            }
        }
        override fun reset() = mem.fill(0f)
        override fun takeOver(n: Stage): Boolean { val o = n as Echo; if (o.delays != delays) return false; inGain = o.inGain; outGain = o.outGain; decays = o.decays; return true }
    }

    private class Extra(private var m: Float) : Stage() {
        override fun run(b: FloatArray, frames: Int) { for (i in 0 until frames) { val l = b[i * 2]; val r = b[i * 2 + 1]; val c = (l + r) / 2; b[i * 2] = c + m * (l - c); b[i * 2 + 1] = c + m * (r - c) } }
        override fun reset() {}
        override fun takeOver(n: Stage): Boolean { m = (n as Extra).m; return true }
    }

    private class Gain(private var g: Float) : Stage() {
        override fun run(b: FloatArray, frames: Int) { for (i in 0 until frames * 2) b[i] *= g }
        override fun reset() {}
        override fun takeOver(n: Stage): Boolean { g = (n as Gain).g; return true }
    }
}
