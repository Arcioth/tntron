package com.arcioth.tntron.ui

import com.arcioth.tntron.core.str
import com.arcioth.tntron.core.Block
import com.arcioth.tntron.core.Design
import com.arcioth.tntron.core.Theme
import com.arcioth.tntron.core.Tnt
import org.json.JSONArray
import org.json.JSONObject

/** What the Lua engine says is on the screen. Parts that did not change since the last time are null. */
class ExtScreen(o: JSONObject) {
    val cards: List<ExtCard>? = o.all("cards") { ExtCard(it.getString("id"), it.getString("name"), it.str("about"), it.str("version"), it.str("author"), it.optBoolean("on"), it.words("needs"), it.word("error"), !it.optBoolean("here", true), it.optBoolean("own"), it.optBoolean("looks"), it.words("can")) }
    val tabs: List<ExtPanel>? = o.all("tabs") { ExtPanel(it.getString("ext_id"), it.getString("id"), it.str("label"), it.word("icon"), it.blocks()) }
    val settings: List<ExtPanel>? = o.all("panels") { ExtPanel(it.getString("ext_id"), it.str("id"), it.str("title"), "", it.blocks()) }
    val badges: List<ExtBadge>? = o.all("badges") { ExtBadge(it.getString("ext_id"), it.str("text"), it.word("icon"), it.word("action_id"), it.optBoolean("accent")) }
    val themes: List<Theme>? = o.all("themes") { Tnt.theme(it) }
    /** Designs that cannot be drawn, with the reason for the person who wrote them. */
    val wrong = HashMap<String, String>()
    val designs: List<Design>? = o.all("designs") { d -> try { Design.parse(d.getJSONObject("spec"), d.getString("ext_id")) } catch (e: Exception) { wrong[d.str("ext_id")] = "This design has a mistake: ${e.message}"; null } }

    private fun <T : Any> JSONObject.all(k: String, of: (JSONObject) -> T?): List<T>? = optJSONArray(k)?.let { a -> (0 until a.length()).mapNotNull { of(a.getJSONObject(it)) } }
    private fun JSONObject.word(k: String) = str(k)
    private fun JSONObject.words(k: String): List<String> = optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
    private fun JSONObject.blocks(): List<Block> = (optJSONArray("widgets") ?: JSONArray()).let { a -> (0 until a.length()).map { val w = a.getJSONObject(it); Block(w.getString("type"), w) } }
}

/** What an extension may do, in words. Its own pages and settings go without saying. */
fun abilities(can: List<String>): String {
    val all = listOf("playback:control" to "control the player", "queue:control" to "change the list", "audio:dsp" to "change the sound", "library:read" to "see your songs", "playback:read" to "see what plays",
        "network" to "use the internet", "fs:write" to "add and delete songs", "notify" to "show messages", "designs:register" to "bring designs", "themes:register" to "bring colours").filter { it.first in can }.map { it.second }
    return if (all.isEmpty()) "" else "It can " + (if (all.size == 1) all[0] else all.dropLast(1).joinToString(", ") + " and " + all.last()) + "."
}
