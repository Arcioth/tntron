package com.arcioth.tntron.core

import org.json.JSONException
import org.json.JSONObject
import java.util.zip.ZipInputStream

/** Reads what tntron shares between devices: themes, extensions, and full backups of the PC. */
object Tnt {
    /** One extension: its manifest and its Lua file. */
    class Pack(val slug: String, val name: String, val manifest: String, val lua: String)
    /** [slug] is the theme that was on, when the file does not describe it itself. */
    class Content(val theme: Theme?, val slug: String, val extensions: List<Pack>)

    fun read(name: String, data: ByteArray): Content {
        if (data.size > 3 && data[0] == 'P'.code.toByte() && data[1] == 'K'.code.toByte()) return Content(null, "", listOf(zip(data)))
        require(!name.lowercase().endsWith(".lua")) { "Put the Lua file into a zip together with its manifest.json" }
        val o = try { JSONObject(String(data, Charsets.UTF_8).removePrefix("\uFEFF")) } catch (e: JSONException) { throw IllegalArgumentException("tntron does not know this kind of file") }
        val c = o.optJSONObject("config") ?: o
        if (c.has("state") && c.has("extensions")) return bundle(c)
        theme(c, o.optString("name"))?.let { return Content(it, it.slug, emptyList()) }
        throw IllegalArgumentException(when (o.optString("tnt_format")) {
            "tntron-reactive-v1", "tntron-buttons-v1", "tntron-profile-v1" -> "This file has settings that only tntron on the PC uses"
            else -> "There is no theme in this file"
        })
    }

    private fun bundle(c: JSONObject): Content {
        val x = c.getJSONObject("extensions")
        val packs = x.keys().asSequence().mapNotNull { k -> x.optJSONObject(k)?.let { e -> pack(k, e.optString("manifest"), e.optString("main_lua")) } }.toList()
        return Content(null, c.optJSONObject("state")?.optString("active_theme") ?: "", packs)
    }

    private fun pack(slug: String, manifest: String, lua: String): Pack? {
        val m = try { JSONObject(manifest) } catch (e: JSONException) { return null }
        if (lua.isBlank() || m.optString("id").isEmpty()) return null
        return Pack(slug.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "extension" }, m.optString("name", slug), manifest, lua)
    }

    /** An extension as a zip file: the two files, alone or in a folder. */
    private fun zip(data: ByteArray): Pack {
        val files = HashMap<String, String>()
        ZipInputStream(data.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory || !(e.name.endsWith(".json") || e.name.endsWith(".lua"))) continue
                val b = z.readNBytesCompat(2 shl 20); files[e.name] = String(b, Charsets.UTF_8)
            }
        }
        val at = files.keys.filter { it.substringAfterLast('/') == "manifest.json" }.minByOrNull { it.length } ?: throw IllegalArgumentException("This zip file has no manifest.json")
        val m = try { JSONObject(files.getValue(at)) } catch (e: JSONException) { throw IllegalArgumentException("The manifest.json in this file cannot be read") }
        val dir = at.removeSuffix("manifest.json")
        val lua = files[dir + m.optString("main", "main.lua")] ?: throw IllegalArgumentException("This zip file has no ${m.optString("main", "main.lua")}")
        return pack(dir.trim('/').substringAfterLast('/').ifEmpty { m.optString("id").substringAfterLast('.') }, files.getValue(at), lua) ?: throw IllegalArgumentException("The manifest.json in this file has no id")
    }

    private fun java.io.InputStream.readNBytesCompat(most: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val b = ByteArray(16_384)
        while (true) { val n = read(b); if (n < 0) break; out.write(b, 0, n); require(out.size() <= most) { "A file in this zip is too large" } }
        return out.toByteArray()
    }

    /** A theme with the names the PC's themes use; at least a ground, a text and an accent colour. */
    fun theme(o: JSONObject, name: String = ""): Theme? {
        fun hex(vararg k: String): Int? = k.firstNotNullOfOrNull { o.optString(it).takeIf { v -> Regex("#?([0-9a-fA-F]{3}|[0-9a-fA-F]{6})").matches(v) } }?.let { rgb(it) }
        val base = hex("base", "background") ?: return null; val text = hex("text") ?: return null; val accent = hex("accent") ?: return null
        val label = o.optString("label").ifEmpty { name }.ifEmpty { "My theme" }
        val slug = o.optString("slug").ifEmpty { o.optString("theme_slug") }.ifEmpty { label.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-') }.ifEmpty { "my-theme" }
        val side = hex("sidebar") ?: mix(text, .05f, base); val card = hex("card") ?: mix(text, .09f, base)
        return Theme(slug, label, if (o.has("is_light")) o.optBoolean("is_light") else luminance(base) > .4, base, side, hex("main", "surface") ?: side, card, hex("card_hover") ?: mix(text, .16f, base), text, hex("text_sub", "muted") ?: mix(text, .7f, base), accent, hex("accent_fg") ?: ink(accent), o.optString("from"))
    }

    fun write(t: Theme): JSONObject {
        fun h(c: Int) = "#%06x".format(c and 0xFFFFFF)
        return JSONObject().put("slug", t.slug).put("label", t.label).put("is_light", t.light).put("base", h(t.base)).put("sidebar", h(t.sidebar)).put("main", h(t.surface)).put("card", h(t.card)).put("card_hover", h(t.cardHover)).put("text", h(t.text)).put("text_sub", h(t.muted)).put("accent", h(t.accent)).put("accent_fg", h(t.onAccent)).put("from", t.from)
    }
}
