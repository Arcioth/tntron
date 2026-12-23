package com.arcioth.tntron

import com.arcioth.tntron.core.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class SoundTest {
    private val rate = 44_100

    private fun tone(hz: Double, frames: Int = rate, loud: Float = .2f) = FloatArray(frames * 2) { (loud * sin(2 * PI * hz * (it / 2) / rate)).toFloat() }

    /** Loudness of the second half of [b], in decibels against [ref]. */
    private fun gain(b: FloatArray, ref: FloatArray): Double {
        fun p(a: FloatArray): Double { var s = 0.0; for (i in a.size / 2 until a.size) s += a[i].toDouble() * a[i]; return s }
        return 10 * log10(p(b) / p(ref))
    }

    private fun run(line: String, x: FloatArray): FloatArray = x.clone().also { Dsp(rate).apply { set(line) }.run(it, it.size / 2) }

    @Test fun presetsMoveTheRightTones() {
        val rock = Dsp.line(Sound().withPreset("Rock"))
        assertEquals("equalizer=f=90:width_type=o:width=2:g=5,equalizer=f=1200:width_type=o:width=2:g=-1,equalizer=f=7500:width_type=o:width=2:g=4", rock)
        for ((hz, db) in listOf(90.0 to 5.0, 1200.0 to -1.0, 7500.0 to 4.0)) assertEquals(db, gain(run(rock, tone(hz)), tone(hz)), .5)
        assertEquals("", Dsp.line(Sound()))
        assertTrue(Dsp(rate).apply { set("") }.idle)
    }

    @Test fun readsWhatExtensionsWrite() {
        assertTrue(gain(run("lowpass=f=720", tone(5000.0)), tone(5000.0)) < -30)
        assertEquals(-6.0, gain(run("lavfi=[volume=-6dB]", tone(300.0)), tone(300.0)), .1)
        val d = Dsp(rate).apply { set("lavfi=[equalizer=f=90:t=o:w=1:g=3],rubberband=pitch-scale=1.1225:formant=shifted,unknown=x=1") }
        assertEquals(1.1225f, d.pitch, .0001f)
        // A PC-only filter is left out, the rest still works.
        assertFalse(d.idle)
    }

    @Test fun orbitSwingsFromSideToSide() {
        val b = run("apulsator=mode=sine:hz=1:amount=0.85", tone(500.0))
        fun side(from: Double, ch: Int): Double { var s = 0.0; for (i in (from * rate).toInt() until ((from + .1) * rate).toInt()) s += abs(b[i * 2 + ch]); return s }
        assertTrue(side(.2, 0) > side(.2, 1) * 3)
        assertTrue(side(.7, 1) > side(.7, 0) * 3)
    }

    @Test fun turningAKnobDoesNotClick() {
        val x = tone(90.0); val d = Dsp(rate); var jump = 0f; var last = 0f
        for (block in 0 until 40) {
            d.set("equalizer=f=90:width_type=o:width=2:g=${block % 12}")
            val b = x.copyOfRange(block * 2000, block * 2000 + 2000); d.run(b, 1000)
            for (i in 0 until 1000) { if (block + i > 0) jump = max(jump, abs(b[i * 2] - last)); last = b[i * 2] }
        }
        // A 90 Hz tone this loud moves by about 0.01 from one sample to the next; a click would be far more.
        assertTrue("$jump", jump < .05f)
    }

    @Test fun loudPartsAreRoundedOff() {
        val b = run("equalizer=f=90:width_type=o:width=2:g=12", tone(90.0, loud = .9f))
        assertTrue(b.max() <= 1f && b.min() >= -1f && b.max() > .95f)
    }

    /** Four on the floor: a short thump on every beat. */
    private fun drums(bpm: Int, seconds: Int) = FloatArray(rate * seconds) { i ->
        val t = (i % (rate * 60 / bpm)) / rate.toFloat()
        (exp(-t * 28) * sin(2 * PI * 62 * t) * .8 + .03 * sin(2 * PI * 1850 * i / rate)).toFloat()
    }

    @Test fun findsTempoAndBeat() {
        for (bpm in listOf(82, 100, 128, 150)) {
            val b = Beat().apply { start(rate, 2) }; val x = drums(bpm, 20)
            b.feed(0, x.size) { x[it] }
            assertEquals(bpm.toDouble(), b.bpm.toDouble(), 1.0)
        }
        val b = Beat().apply { start(rate, 2) }; val x = drums(120, 6)
        b.feed(0, x.size) { x[it] }
        // On the beat it kicks, between two beats it does not.
        val on = (0..6).maxOf { b.at(5_000_000L + it * 10_000)!!.beat }; val off = b.at(5_300_000)!!.beat
        assertTrue("$on $off", on > .6f && off < .2f)
    }

    @Test fun barsFollowTheTone() {
        val b = Beat().apply { start(rate, 2) }; val x = tone(100.0, rate)
        b.feed(1_000_000, rate) { x[it * 2] }
        val f = b.at(1_500_000)!!
        assertEquals(2, f.bands.indices.maxByOrNull { f.bands[it] })
        assertTrue(f.bands[2] > .7f && f.bands[15] < .3f)
        assertNull(b.at(900_000)); assertNull(b.at(9_000_000))
        b.clear(); assertNull(b.at(1_500_000))
    }
}
