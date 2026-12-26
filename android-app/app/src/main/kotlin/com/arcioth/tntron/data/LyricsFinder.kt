package com.arcioth.tntron.data

import com.arcioth.tntron.Hub
import com.arcioth.tntron.core.Lyrics
import com.arcioth.tntron.core.Song
import com.arcioth.tntron.core.Source
import com.arcioth.tntron.core.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/**
 * Finds the words of the song on the phone: a file next to it, then what the song carries inside, then what was
 * found before, then the web. Words that run with the music win over plain ones.
 */
class LyricsFinder(private val hub: Hub) {
    private var job: Job? = null
    private var turning: Job? = null
    private val now get() = hub.state.phone

    fun look(s: Song?, again: Boolean = false) {
        job?.cancel(); turning?.cancel()
        now.lyrics = null
        if (s == null || s.source == Source.PODCAST) return
        job = hub.scope.launch {
            val near = withContext(Dispatchers.IO) { hub.pathOf(s)?.let { hub.library.words(it, hub.store.all("trees")) } }
            if (near != null) show(near)
            if (near?.synced == true) return@launch
            // What the file carries inside turns up once the player has opened it. Skipping through songs asks nobody.
            delay(900)
            if (now.lyrics?.synced == true) return@launch
            val old = withContext(Dispatchers.IO) { if (again) { hub.store.forgetWords(s); null } else hub.store.words(s) }
            if (old != null) { if (now.lyrics == null || old.synced) show(old); return@launch }
            if (!hub.state.lyricsOnline) return@launch
            // Videos are called "Artist - Song" and their channel is rarely the artist.
            val artist = if (s.source == Source.YOUTUBE && " - " in s.title) "" else s.artist
            val new = runInterruptible(Dispatchers.IO) { Words.find(s.title, artist, s.durationMs.takeIf { it > 0 } ?: now.lengthMs) } ?: return@launch
            withContext(Dispatchers.IO) { hub.store.words(s, new) }
            if (now.lyrics == null || new.synced) show(new)
        }
    }

    /** The player found words inside the file. */
    fun inFile(l: Lyrics) { val old = now.lyrics; if (old == null || l.synced && !old.synced) show(l) }

    private fun show(l: Lyrics) { now.lyrics = l; translate() }

    /** Adds a second language below the words, or takes it away. */
    fun translate() {
        turning?.cancel()
        val l = now.lyrics ?: return; val lang = hub.state.lyricsLang
        if (l.lines.any { it.translated.isNotEmpty() }) now.lyrics = l.copy(lines = l.lines.map { it.copy(translated = "") })
        if (lang.isEmpty()) return
        turning = hub.scope.launch {
            val t = try { runInterruptible(Dispatchers.IO) { Words.translate(l, lang) } } catch (e: java.io.IOException) { null } catch (e: org.json.JSONException) { null }
            if (t != null && now.lyrics?.lines?.size == t.lines.size) now.lyrics = t
        }
    }
}
