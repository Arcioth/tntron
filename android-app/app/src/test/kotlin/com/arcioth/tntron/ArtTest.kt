package com.arcioth.tntron

import android.graphics.Bitmap
import com.arcioth.tntron.core.Song
import com.arcioth.tntron.core.Source
import com.arcioth.tntron.data.Art
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Pictures of videos and podcasts, from a tiny web server that has just one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArtTest {
    @Test fun aPictureFromTheWebIsFetchedOnceAndKept() {
        val blue = 0xFF2266AA.toInt(); val asked = AtomicInteger()
        val png = ByteArrayOutputStream().also { Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(blue) }.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val server = ServerSocket(0)
        thread(isDaemon = true) {
            while (true) try {
                server.accept().use { s ->
                    val r = s.getInputStream().bufferedReader(); while (!r.readLine().isNullOrEmpty()) Unit
                    asked.incrementAndGet()
                    s.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: ${png.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(png); flush() }
                }
            } catch (e: IOException) { if (server.isClosed) break }
        }
        val song = Song("https://www.youtube.com/watch?v=abcdefghijk", "A video", source = Source.YOUTUBE, art = "http://127.0.0.1:${server.localPort}/a.png")
        val b = Art(RuntimeEnvironment.getApplication()).picture(song, 176) ?: throw AssertionError("there is no picture")
        assertEquals("the whole picture", 640f / 480, b.width.toFloat() / b.height, .02f); assertTrue("not bigger than needed: ${b.height}", b.height in 176..264); assertEquals(blue, b.getPixel(5, 5))
        server.close()
        assertNotNull("kept for the next start, also without a connection", Art(RuntimeEnvironment.getApplication()).picture(song, 176)); assertEquals(1, asked.get())
    }
}
