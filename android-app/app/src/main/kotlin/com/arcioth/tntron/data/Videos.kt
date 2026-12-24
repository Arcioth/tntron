package com.arcioth.tntron.data

import com.arcioth.tntron.Hub
import com.arcioth.tntron.core.Net
import com.arcioth.tntron.core.Song
import com.arcioth.tntron.core.Youtube
import com.arcioth.tntron.ui.SearchState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** YouTube on the phone: searching, and saving the sound of a video as a song. */
class Videos(private val hub: Hub) {
    private var searching: Job? = null
    private val one = Mutex()

    fun search(q: String) {
        searching?.cancel()
        hub.state.youtube = SearchState(q, busy = true)
        searching = hub.scope.launch {
            hub.state.youtube = try {
                val found = withContext(Dispatchers.IO) { Youtube.search(q) }
                SearchState(q, songs = found, error = if (found.isEmpty()) "Nothing found for \"$q\"." else "")
            } catch (e: Net.Failed) { SearchState(q, error = "YouTube does not answer right now (${e.code}).") }
            catch (e: java.net.UnknownHostException) { SearchState(q, error = "No connection. Is the phone online?") }
            catch (e: java.io.IOException) { SearchState(q, error = e.message ?: "YouTube does not answer right now.") }
            catch (e: org.json.JSONException) { SearchState(q, error = "YouTube sent something this version does not understand. Look for a new version of tntron.") }
        }
    }

    /** [done] hears what went wrong, or null. */
    fun save(s: Song, done: (String?) -> Unit = {}) {
        val st = hub.state; if (st.downloads.containsKey(s.id)) { done(if (st.downloads[s.id] == 100) null else "This one is being saved already"); return }
        st.downloads = st.downloads + (s.id to 0)
        hub.toast("Saving ${s.title}")
        hub.scope.launch {
            try {
                // One after the other, so a whole list does not choke the connection.
                val where = one.withLock { withContext(Dispatchers.IO) {
                    val cover = runCatching { Net.get(s.art) }.getOrNull()
                    hub.library.save(s) { out -> Youtube.save(s, cover, out) { p -> hub.scope.launch { if (st.downloads.containsKey(s.id)) st.downloads = st.downloads + (s.id to p.coerceAtMost(99)) } } }
                } }
                st.downloads = st.downloads + (s.id to 100); hub.store.set("saved:" + s.id, where)
                hub.toast("Saved ${s.title} in Music/tntron"); done(null)
            } catch (e: Exception) { st.downloads = st.downloads - s.id; val why = e.message ?: "Could not save ${s.title}"; hub.toast(why); done(why) }
        }
    }

    /** Videos whose saved song is still on the phone. */
    fun known(ids: Set<String>, paths: Collection<String>) {
        val have = HashMap<String, Int>(); val files = paths.toSet()
        for ((k, v) in hub.store.prefs.all) if (k.startsWith("saved:") && v is String && (v in ids || v in files || ids.any { it.substringAfterLast('/') == v.substringAfterLast('/') && v.startsWith("content") })) have[k.removePrefix("saved:")] = 100
        hub.state.downloads = hub.state.downloads.filterValues { it < 100 } + hub.places.saved.keys.associateWith { 100 } + have
    }
}
