package com.arcioth.tntron

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import com.arcioth.tntron.player.InParts
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** The sound of a video comes in parts, and the player does not notice. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class InPartsTest {
    private val sound = ByteArray(2500) { (it * 7).toByte() }

    /** A server that notes what it is asked for, hangs up after [breaks] bytes and refuses everything from [no] on. */
    private inner class Server(val breaks: Int = Int.MAX_VALUE, val no: Long = Long.MAX_VALUE) : DataSource {
        val asked = ArrayList<String>(); private var at = 0; private var end = 0; private var given = 0; private var isOpen = false
        override fun open(d: DataSpec): Long {
            check(!isOpen) { "the part before is still open" }
            if (d.position >= no) throw HttpDataSource.InvalidResponseCodeException(403, "Forbidden", null, emptyMap(), d, ByteArray(0))
            isOpen = true
            asked += "${d.position}+${if (d.length == C.LENGTH_UNSET.toLong()) "all" else d.length}"
            at = d.position.toInt(); end = if (d.length == C.LENGTH_UNSET.toLong()) sound.size else at + d.length.toInt(); return (end - at).toLong()
        }
        override fun read(b: ByteArray, offset: Int, length: Int): Int {
            val n = minOf(length, end - at, breaks - given, 300); if (n <= 0) return C.RESULT_END_OF_INPUT
            sound.copyInto(b, offset, at, at + n); at += n; given += n; return n
        }
        override fun close() { isOpen = false }
        override fun getUri(): Uri? = null
        override fun addTransferListener(l: TransferListener) = Unit
    }

    private fun all(s: DataSource): ByteArray { var out = ByteArray(0); val b = ByteArray(400); while (true) { val n = s.read(b, 0, b.size); if (n == C.RESULT_END_OF_INPUT) return out; out += b.copyOf(n) } }
    private val video = Uri.parse("https://rr1---sn-abc.googlevideo.com/videoplayback?expire=1&clen=2500&itag=140")

    @Test fun aVideoComesInParts() {
        val web = Server(); val s = InParts(web, 1000)
        assertEquals(2500, s.open(DataSpec(video))); assertArrayEquals(sound, all(s)); s.close()
        assertEquals(listOf("0+1000", "1000+1000", "2000+500"), web.asked)
        web.asked.clear()
        assertEquals("jumping ahead", 1000, s.open(DataSpec(video, 1500, C.LENGTH_UNSET.toLong()))); assertArrayEquals(sound.copyOfRange(1500, 2500), all(s)); s.close()
        assertEquals(listOf("1500+1000"), web.asked)
    }

    @Test fun everythingElseIsLeftAlone() {
        val web = Server(); val s = InParts(web, 1000)
        assertEquals(2500, s.open(DataSpec(Uri.parse("https://example.org/show.mp3?clen=9")))); assertArrayEquals(sound, all(s)); s.close()
        assertEquals(listOf("0+all"), web.asked)
    }

    @Test fun anAddressThatStopsWorkingIsReported() {
        val dead = ArrayList<Uri>(); val s = InParts(Server(no = 1000), 1000) { dead += it }; s.open(DataSpec(video))
        assertThrows(IOException::class.java) { all(s) }
        assertEquals(listOf(video), dead)
    }

    @Test fun aBrokenConnectionIsNoEnd() {
        val s = InParts(Server(breaks = 700), 1000); s.open(DataSpec(video))
        assertThrows(IOException::class.java) { all(s) }
    }
}
