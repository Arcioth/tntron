package com.arcioth.tntron.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.asImageBitmap
import com.arcioth.tntron.core.Net
import com.arcioth.tntron.core.Pixels
import com.arcioth.tntron.core.Song
import com.arcioth.tntron.core.Source
import com.arcioth.tntron.ui.Cover
import com.arcioth.tntron.ui.Covers
import com.arcioth.tntron.ui.coverOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Finds the picture of a song: inside the file, on the web, or on the PC. */
class Art(private val c: Context) : Covers {
    private val small = LruCache<String, Cover>(220)
    private val big = LruCache<String, Cover>(8)
    private val gate = Semaphore(4)
    /** Pictures of PC songs, by path. Set by the link. */
    @Volatile var fromPc: (Song, Int) -> Bitmap? = { _, _ -> null }

    private fun key(s: Song) = s.id + "\u0000" + s.art

    override fun ready(song: Song, big: Boolean): Cover? = (if (big) this.big else small).get(key(song))

    override suspend fun load(song: Song, big: Boolean): Cover? {
        val made = withContext(Dispatchers.IO) { gate.withPermit { ready(song, big) ?: make(song, big) } }
        (if (big) this.big else small).put(key(song), made)
        return made
    }

    /** After a picture arrived late or a file changed. */
    fun forget(song: Song) { small.remove(key(song)); big.remove(key(song)) }

    private fun make(song: Song, big: Boolean): Cover {
        val b = picture(song, if (big) 1080 else 176)
        if (b == null) { val p = Pixels.blank(if (song.source == Source.PODCAST) song.title else song.album.ifEmpty { song.artist.ifEmpty { song.title } } + song.title); return coverOf(key(song), null, p) }
        val s = if (b.width > 240 || b.height > 240) scaled(b, 192) else b
        val px = IntArray(s.width * s.height); s.getPixels(px, 0, s.width, 0, 0, s.width, s.height)
        return coverOf(key(song), b.asImageBitmap(), Pixels.shrink(px, s.width, s.height))
    }

    /** The picture itself, its shorter side at least [px] if there is that much of it. Blocks. */
    fun picture(song: Song, px: Int): Bitmap? = try {
        when (song.source) {
            Source.PHONE -> inFile(Uri.parse(song.id), px)
            Source.PC -> fromPc(song, px)
            else -> if (song.art.isEmpty()) null else web(song.art)?.let { decode(it, px) }
        }
    } catch (e: IOException) { null } catch (e: Exception) { Log.w("tntron", "A picture could not be read", e); null } catch (e: OutOfMemoryError) { null }

    private fun inFile(uri: Uri, px: Int): Bitmap? {
        // The system keeps small ones ready; for a whole screen the picture in the file is sharper.
        if (Build.VERSION.SDK_INT >= 29 && px <= 200) runCatching { return c.contentResolver.loadThumbnail(uri, Size(px, px), null).let { software(it) } }
        val r = MediaMetadataRetriever()
        val inside = try { r.setDataSource(c, uri); r.embeddedPicture } catch (e: RuntimeException) { null } finally { runCatching { r.release() } }
        inside?.let { decode(it, px) }?.let { return it }
        // A cover.jpg in the folder counts as well.
        return if (Build.VERSION.SDK_INT >= 29) runCatching { software(c.contentResolver.loadThumbnail(uri, Size(px, px), null)) }.getOrNull() else null
    }

    private fun software(b: Bitmap): Bitmap = if (Build.VERSION.SDK_INT >= 26 && b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b

    private fun web(url: String): ByteArray? {
        val dir = File(c.cacheDir, "web").apply { mkdirs() }; val f = File(dir, Integer.toHexString(url.hashCode()) + "-" + url.length)
        if (f.exists()) { f.setLastModified(System.currentTimeMillis()); return f.readBytes() }
        val b = Net.get(url)
        File.createTempFile("web", ".tmp", dir).apply { writeBytes(b); renameTo(f) }
        // 40 MB of pictures are plenty; the ones not seen for longest go first.
        val all = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList(); var sum = 0L
        for (x in all) { sum += x.length(); if (sum > 40 shl 20) x.delete() }
        return b
    }

    fun decode(b: ByteArray, px: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        val side = minOf(o.outWidth, o.outHeight); if (side <= 0) return null
        var n = 1; while (side / (n * 2) >= px) n *= 2
        val full = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = n }) ?: return null
        return if (minOf(full.width, full.height) > px * 3 / 2) scaled(full, px) else full
    }

    private fun scaled(b: Bitmap, px: Int): Bitmap { val k = px / minOf(b.width, b.height).toFloat(); return if (k >= 1) b else Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true) }

    /** The pixel picture in full size, for places outside the app. */
    fun drawn(song: Song, px: Int): Bitmap = enlarge(ready(song, false)?.pixels ?: Pixels.blank(song.album + song.title), px)

    fun enlarge(p: IntArray, px: Int): Bitmap {
        val n = Pixels.N; val s = Bitmap.createBitmap(p, n, n, Bitmap.Config.ARGB_8888); val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(s, null, Rect(0, 0, px, px), Paint().apply { isFilterBitmap = false }); return out
    }
}
