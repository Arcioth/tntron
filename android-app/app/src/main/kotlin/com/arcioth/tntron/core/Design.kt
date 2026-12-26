package com.arcioth.tntron.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * One piece of a screen, as a design's Lua file describes it: a type, its settings and the pieces inside it.
 * What each type looks like on the glass is up to the app (see ui/Blocks.kt).
 */
class Block(val type: String, private val o: JSONObject) {
    val children: List<Block> = o.optJSONArray("children")?.blocks() ?: emptyList()
    /** The keys of a `keys` or `nav` block: names, or tables with a name and settings. */
    val items: List<Item> = o.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { Item.of(a.opt(it)) } } ?: emptyList()

    /** Whether this block, or one inside it, is a [type] or has the key [key]. */
    fun holds(type: String, key: String = ""): Boolean = this.type == type || (key.isNotEmpty() && (s("id") == key || items.any { it.id == key })) || children.any { it.holds(type, key) }

    fun has(k: String) = o.has(k)
    fun s(k: String, d: String = ""): String = o.str(k, d)
    fun f(k: String, d: Float = 0f): Float { val v = o.optDouble(k, Double.NaN); return if (v.isNaN()) d else v.toFloat() }
    fun i(k: String, d: Int = 0): Int = o.optInt(k, d)
    fun b(k: String, d: Boolean = false): Boolean = o.optBoolean(k, d)

    /** Left, top, right, bottom; from one number, two (sides, ends) or four. */
    val pad: FloatArray? = when (val p = o.opt("pad")) {
        is Number -> p.toFloat().coerceAtLeast(0f).let { floatArrayOf(it, it, it, it) }
        is JSONArray -> if (p.length() == 2) floatArrayOf(p.f(0), p.f(1), p.f(0), p.f(1)) else if (p.length() == 4) FloatArray(4) { p.f(it) } else null
        else -> null
    }

    class Item(val id: String, val span: Int, val hot: Boolean, val label: String?, val size: Float) {
        companion object {
            fun of(v: Any?): Item? = when (v) {
                is String -> Item(v, 1, false, null, 0f)
                is JSONObject -> v.str("id").takeIf { it.isNotEmpty() }?.let {
                    Item(it, v.optInt("span", 1).coerceIn(1, 12), v.optBoolean("hot"), if (v.has("label")) v.str("label") else null, v.optDouble("size", 0.0).toFloat())
                }
                else -> null
            }
        }
    }

    companion object {
        private fun JSONArray.f(i: Int) = optDouble(i, 0.0).toFloat().coerceAtLeast(0f)
        fun JSONArray.blocks(): List<Block> = (0 until length()).mapNotNull { i -> optJSONObject(i)?.let { of(it) } }
        fun of(o: JSONObject): Block? = o.str("type").takeIf { it.isNotEmpty() }?.let { Block(it, o) }
    }
}

/** One page of a design. [edge] pages draw behind the status bar, pages without [nav] are opened some other way. */
class PageSpec(val id: String, val label: String, val icon: String, val edge: Boolean, val nav: Boolean, val body: Block)

/** The pages for one shape of screen. [frame] stays on screen around them; its `slot` block is where they go. */
class Layout(val pages: List<PageSpec>, val frame: Block? = null) {
    private val names = buildSet { fun look(b: Block) { add(b.type); add(b.s("id")); for (k in b.items) add(k.id); for (c in b.children) look(c) }; for (p in pages) look(p.body); frame?.let { look(it) } }

    fun page(id: String): PageSpec? = pages.firstOrNull { it.id == id }
    /** Whether it has a key of this name anywhere, or a block. */
    fun offers(id: String) = id in names
    val home: String get() = pages.first().id
}

/** How a design looks apart from where things go: type, corners, colours. Unset fields come from [family]. */
class SkinSpec(val family: String, val tone: String, val values: Map<String, Any>)

class Design(val slug: String, val label: String, val about: String, val extension: String, val skin: SkinSpec, val phone: Layout, val tablet: Layout) {
    companion object {
        /** Reads what `tntron.designs.register` handed over. Throws with a message a design's author can act on. */
        fun parse(o: JSONObject, extension: String = ""): Design {
            // A copy that kept the slug of the original is still another design.
            val slug = o.str("slug").ifEmpty { throw IllegalArgumentException("a design needs a slug") }.let { if (extension.isEmpty() || extension.startsWith("tntron.")) it else "$extension/$it" }
            val skin = o.optJSONObject("skin") ?: JSONObject()
            val family = skin.str("family", "pixel")
            require(family in FAMILIES) { "skin.family '$family' is not one of ${FAMILIES.joinToString()}" }
            val given = layout(o.opt("phone"), "phone") ?: throw IllegalArgumentException("a design needs a phone table with pages")
            require(given.page("now") != null) { "the phone table needs a page with id 'now'" }
            // Designs are changed in the settings, so nobody may get stuck in one that has no way there.
            val phone = if (given.page("set")?.nav == true || given.pages.any { it.body.holds("settings", "setup") }) given else {
                require(given.pages.any { it.body.holds("nav") }) { "there is no way to the settings: add d.nav{} or a key named 'setup'" }
                Layout(given.pages + PageSpec("set", "Setup", "gear", false, true, SETUP), given.frame)
            }
            // A tablet table only has to say what is different from the phone.
            val wide = layout(o.opt("tablet"), "tablet")
            val tablet = if (wide == null) phone else Layout(phone.pages.map { p -> wide.page(p.id) ?: p } + wide.pages.filter { phone.page(it.id) == null }, wide.frame)
            return Design(slug, o.str("label", slug), o.str("about"), extension,
                SkinSpec(family, skin.str("tone"), skin.keys().asSequence().associateWith { skin.get(it) }), phone, tablet)
        }

        private fun layout(v: Any?, where: String): Layout? {
            val a = v as? JSONArray ?: (v as? JSONObject)?.let { it.optJSONArray("pages") ?: JSONArray() } ?: return null
            val pages = (0 until a.length()).map { i ->
                val p = a.optJSONObject(i) ?: throw IllegalArgumentException("$where page ${i + 1} is not a table")
                val id = p.str("id").ifEmpty { throw IllegalArgumentException("$where page ${i + 1} needs an id") }
                val body = p.optJSONObject("body") ?: p.optJSONArray("children")?.optJSONObject(0)
                PageSpec(id, p.str("label", id), p.str("icon", "grid"), p.optBoolean("edge"), p.optBoolean("nav", true),
                    body?.let { Block.of(it) } ?: throw IllegalArgumentException("$where page '$id' has nothing in it"))
            }
            val frame = (v as? JSONObject)?.optJSONObject("frame")?.let { Block.of(it) }
            require(pages.isNotEmpty() || frame != null) { "the $where table has no pages" }
            return Layout(pages, frame)
        }

        private val SETUP = Block.of(JSONObject("""{"type":"column","children":[{"type":"heading","text":"Setup"},{"type":"scroll","weight":1,"children":[{"type":"functions"},{"type":"settings"}]},{"type":"mini"},{"type":"nav"}]}"""))!!
        val FAMILIES = listOf("pixel", "disc", "soft", "panels", "cover")
    }
}

private val HOLE = Regex("\\{([a-z]+)\\}")

/** Puts values into the {holes} of a text. When there is no value for any of them, the words around them go too: "From {folder}" says nothing without a song. */
fun filledIn(text: String, value: (String) -> String?): String {
    var holes = 0; var filled = 0
    val out = HOLE.replace(text) { m -> val v = value(m.groupValues[1]); if (v == null) return@replace m.value; holes++; if (v.isNotEmpty()) filled++; v }
    return if (holes > 0 && filled == 0) "" else out
}
