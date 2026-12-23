package com.arcioth.tntron.ext

import com.arcioth.tntron.Hub
import com.arcioth.tntron.core.Design
import com.arcioth.tntron.core.Theme
import com.arcioth.tntron.core.Tnt
import org.json.JSONArray

/** The Lua extensions: designs, themes and everything else that people can add. */
class Extensions(private val hub: Hub) {
    /** Sound filters that extensions switched on. */
    var filters: Collection<String> = emptyList()
        private set
    var themes: List<Theme> = emptyList()
        private set

    fun start() {
        val a = JSONArray(hub.app.assets.open("designs.json").bufferedReader().use { it.readText() })
        designs((0 until a.length()).map { a.getJSONObject(it) }.map { Design.parse(it.getJSONObject("spec"), it.getString("ext_id")) })
    }

    private fun designs(all: List<Design>) {
        val st = hub.state
        st.designs = all.sortedBy { ORDER.indexOf(it.slug).let { k -> if (k < 0) 99 else k } }
        val want = hub.store.s("design", "pixel")
        st.design = st.designs.firstOrNull { it.slug == want } ?: st.designs.firstOrNull()
    }

    fun enable(id: String, on: Boolean) {}
    fun action(ext: String, action: String, value: Any?) {}
    /** False when this extension comes with the app anyway. */
    fun install(p: Tnt.Pack): Boolean = false
    /** The song, or whether it plays, is another one now. */
    fun changed() {}

    companion object { private val ORDER = listOf("pixel", "disc", "android", "panels", "cover") }
}
