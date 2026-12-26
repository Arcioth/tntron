package com.arcioth.tntron.remote

import org.junit.Assert.*
import org.junit.Test

/** The buffer between the player and the stream. 1000 frames a second make the numbers easy to read. */
class PcmRingTest {
    private fun tone(frames: Int, v: Int) = ByteArray(frames * 4) { if (it % 2 == 0) v.toByte() else (v shr 8).toByte() }
    private fun PcmRing.take(frames: Int, gain: Float = 1f, base: Int = 0): List<Int> { val b = tone(frames, base); mixInto(b, 0, b.size, gain); return List(frames) { (b[it * 4 + 1].toInt() shl 8) or (b[it * 4].toInt() and 255) } }

    @Test fun waitsUntilEnoughIsThere() {
        val r = PcmRing(1000, 2, 100, 500)
        r.write(tone(99, 1000), 396); assertTrue(r.take(50).all { it == 0 })
        r.write(tone(1, 1000), 4); assertTrue(r.take(50).all { it == 1000 })
        // Runs dry in the middle: what is there still plays, then it collects again.
        assertEquals(50, r.take(60).count { it == 1000 }); r.write(tone(50, 1000), 200); assertTrue(r.take(10).all { it == 0 })
    }

    @Test fun mixesWithoutWrappingAround() {
        val r = PcmRing(1000, 2, 10, 500)
        r.write(tone(100, 30_000), 400); assertTrue(r.take(10, base = 10_000).all { it == 32_767 }); assertTrue(r.take(10, .5f, -20_000).all { it == -5_000 })
        r.clear(); r.write(tone(100, -30_000), 400); assertTrue(r.take(10, base = -10_000).all { it == -32_768 })
    }

    @Test fun dropsWhatIsTooOld() {
        val r = PcmRing(1000, 2, 100, 500)
        for (i in 1..30) r.write(tone(100, i), 400)
        // 2 seconds fit, half a second may wait: it goes on with the newest tenth.
        assertEquals(30, r.take(1)[0])
        r.clear(); for (i in 1..4) r.write(tone(100, i), 400); assertEquals(1, r.take(1)[0])
    }
}
