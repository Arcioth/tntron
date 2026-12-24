package com.arcioth.tntron.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.arcioth.tntron.core.Folder
import com.arcioth.tntron.core.Lrc
import com.arcioth.tntron.core.Lyrics
import com.arcioth.tntron.core.Names
import com.arcioth.tntron.core.Song
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** The music that is on the phone, as Android's own index knows it. Every folder with music in it is a playlist. */
class Library(private val c: Context, private val changed: () -> Unit) {
    class Found(val folders: List<Folder>, val songs: List<Song>, val paths: Map<String, String>)

    private val store: Uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    private val main = Handler(Looper.getMainLooper())
    private val later = Runnable { changed() }

    init { c.contentResolver.registerContentObserver(store, true, object : ContentObserver(main) { override fun onChange(self: Boolean) { main.removeCallbacks(later); main.postDelayed(later, 1500) } }) }

    private val permission: String get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    /** Old Android versions only let an app save songs after asking for that as well; it is one question for both. */
    val permissions: Array<String> get() = if (Build.VERSION.SDK_INT < 29) arrayOf(permission, Manifest.permission.WRITE_EXTERNAL_STORAGE) else arrayOf(permission)
    fun allowed() = c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Reads the whole index. Blocks. */
    fun read(): Found {
        val folders = HashMap<String, MutableList<Song>>(); val paths = HashMap<String, String>(); val names = HashMap<String, String>()
        val m = MediaStore.Audio.Media._ID
        c.contentResolver.query(store, arrayOf(m, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATA),
            "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null)?.use { q ->
            while (q.moveToNext()) {
                val path = q.getString(5) ?: continue
                val file = path.substringAfterLast('/'); val dir = path.substringBeforeLast('/', "")
                val id = ContentUris.withAppendedId(store, q.getLong(0)).toString()
                val title = q.getString(1)?.takeIf { it.isNotBlank() } ?: file.substringBeforeLast('.')
                val artist = q.getString(2)?.takeIf { it != MediaStore.UNKNOWN_STRING } ?: ""
                // Files without tags get the name of their folder as an album; that is not one.
                val album = q.getString(3)?.takeIf { it != MediaStore.UNKNOWN_STRING && it != dir.substringAfterLast('/') } ?: ""
                folders.getOrPut(dir) { ArrayList() }.add(Song(id, title, artist, album, dir, q.getLong(4)))
                paths[id] = path; names[id] = file.lowercase()
            }
        }
        val list = folders.map { (dir, songs) -> Folder(dir, dir.substringAfterLast('/').ifEmpty { "Phone" }, songs.sortedWith(compareBy(Names.natural) { names[it.id] ?: "" })) }.sortedWith(compareBy(Names.natural) { it.name.lowercase() })
        return Found(list, list.flatMap { it.songs }, paths)
    }

    /** Folders that hold messages and recordings rather than music start switched off. */
    fun looksLikeMusic(dir: String): Boolean = NOT.none { dir.contains(it, true) }

    // ------------------------------------------------------------ files next to the songs

    /** The .lrc file next to a song. Newer Android versions only show it after a folder was opened to the app. */
    fun words(path: String, trees: Collection<String>): Lyrics? {
        val base = path.substringBeforeLast('.')
        for (e in listOf(".lrc", ".LRC", ".txt")) runCatching { val f = File(base + e); if (f.length() in 1..2_000_000) Lrc.parse(text(f.readBytes()), f.name)?.let { return it } }
        for (t in trees) for (e in listOf(".lrc", ".LRC", ".txt")) runCatching {
            val tree = Uri.parse(t); val root = DocumentsContract.getTreeDocumentId(tree); val doc = docId(base + e) ?: return@runCatching
            if (doc.startsWith(root)) c.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, doc))?.use { s -> Lrc.parse(text(s.readBytes()), doc.substringAfterLast('/'))?.let { return it } }
        }
        return null
    }

    private fun text(b: ByteArray): String = if (b.size > 1 && (b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() || b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte())) String(b, Charsets.UTF_16)
        else String(b, Charsets.UTF_8).let { if ('\uFFFD' in it) String(b, Charsets.ISO_8859_1) else it }

    /** /storage/emulated/0/Music/a.lrc is "primary:Music/a.lrc" to Android's file chooser. */
    private fun docId(path: String): String? {
        val home = Environment.getExternalStorageDirectory().path + "/"
        if (path.startsWith(home)) return "primary:" + path.removePrefix(home)
        val p = path.removePrefix("/storage/"); return if (p == path) null else p.substringBefore('/') + ":" + p.substringAfter('/')
    }

    // ------------------------------------------------------------ saving

    @Suppress("DEPRECATION") val home: String get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC).path

    /** Puts a copy of a song into another folder of the phone. Blocks. */
    fun copy(s: Song, path: String, dir: String) {
        val name = path.substringAfterLast('/'); val to = File(dir, name)
        if (to.exists()) throw IOException("${s.title} is already in ${dir.substringAfterLast('/')}")
        val r = c.contentResolver
        if (Build.VERSION.SDK_INT < 29) {
            to.parentFile?.mkdirs()
            try { File(path).copyTo(to) } catch (e: IOException) { to.delete(); throw IOException("The song could not be copied") }
            MediaScannerConnection.scanFile(c, arrayOf(to.path), null, null); return
        }
        val home = Environment.getExternalStorageDirectory().path + "/"; val card = dir.removePrefix("/storage/")
        val v = ContentValues().apply { put(MediaStore.Audio.Media.DISPLAY_NAME, name); put(MediaStore.Audio.Media.RELATIVE_PATH, if (dir.startsWith(home)) dir.removePrefix(home) else card.substringAfter('/', "")); put(MediaStore.Audio.Media.IS_PENDING, 1); r.getType(Uri.parse(s.id))?.let { put(MediaStore.Audio.Media.MIME_TYPE, it) } }
        val u = try { r.insert(MediaStore.Audio.Media.getContentUri(if (dir.startsWith(home)) MediaStore.VOLUME_EXTERNAL_PRIMARY else card.substringBefore('/').lowercase()), v) } catch (e: IllegalArgumentException) { throw IOException("Android only lets tntron put songs into the Music folder") } ?: throw IOException("The phone does not accept the file")
        try {
            val i = r.openInputStream(Uri.parse(s.id)); val o = r.openOutputStream(u); if (i == null || o == null) throw IOException("The song cannot be read")
            i.use { o.use { i.copyTo(o) } }
            r.update(u, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) { runCatching { r.delete(u, null, null) }; throw IOException(e.message ?: "The song could not be copied") }
    }

    /** Puts a new song into Music/tntron; [write] fills the file. Returns its content address. */
    fun save(song: Song, write: (OutputStream) -> Unit): String {
        val name = listOf(song.artist, song.title).filter { it.isNotBlank() }.joinToString(" - ").replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").take(120).trim().ifEmpty { "Song" } + ".m4a"
        if (Build.VERSION.SDK_INT >= 29) {
            val r = c.contentResolver
            val v = ContentValues().apply { put(MediaStore.Audio.Media.DISPLAY_NAME, name); put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4"); put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/tntron"); put(MediaStore.Audio.Media.IS_PENDING, 1) }
            val u = r.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v) ?: throw IOException("The phone does not accept the file")
            try {
                (r.openOutputStream(u) ?: throw IOException("The phone does not accept the file")).use(write)
                r.update(u, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) { runCatching { r.delete(u, null, null) }; throw e }
            return u.toString()
        }
        @Suppress("DEPRECATION") val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "tntron").apply { mkdirs() }
        val f = File(dir, name)
        try { f.outputStream().use(write) } catch (e: Exception) { f.delete(); throw e }
        MediaScannerConnection.scanFile(c, arrayOf(f.path), arrayOf("audio/mp4"), null)
        return f.path
    }

    companion object {
        private val NOT = listOf("WhatsApp", "Telegram", "Recordings", "Voice Recorder", "Call Recorder", "/Android/", "Ringtones", "Notifications", "Alarms")

    }
}
