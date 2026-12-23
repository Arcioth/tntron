package com.arcioth.tntron.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.arcioth.tntron.Hub
import com.arcioth.tntron.core.Net
import com.arcioth.tntron.core.Song
import java.io.File
import java.io.FileNotFoundException

/** Hands covers to the lock screen, watches and cars, which cannot look into the app. Only covers of songs it knows. */
class ArtProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val c = context ?: throw FileNotFoundException(); val id = uri.getQueryParameter("id") ?: throw FileNotFoundException()
        val dir = File(c.cacheDir, "covers").apply { mkdirs() }
        val f = File(dir, Integer.toHexString(id.hashCode()) + ".jpg")
        if (!f.exists() || f.lastModified() < System.currentTimeMillis() - 7 * 86_400_000L) {
            val hub = Hub.get(c); val song = hub.songById(id) ?: throw FileNotFoundException()
            val b = hub.art.picture(song, 512) ?: hub.art.drawn(song, 480)
            val t = File.createTempFile("cover", ".tmp", dir)
            t.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }; t.renameTo(f)
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "image/jpeg"
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0

    companion object { fun uri(c: Context, s: Song): Uri = Uri.parse("content://${c.packageName}.art/cover?" + Net.query("id" to s.id)) }
}
