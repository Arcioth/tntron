package com.arcioth.tntron

import com.arcioth.tntron.core.*
import com.arcioth.tntron.ui.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** What the Lua engine says and what becomes of it. */
class ExtTest {
    @Test fun aPageOfAnExtensionIsRead() {
        val s = ExtScreen(JSONObject("""{
            "cards": [{"id":"a.one","name":"One","about":"First","version":"1.0","author":"Ada","on":true,"needs":["a.two"],"error":null,"here":true,"own":true,"looks":false,"can":["library:read"]},
                      {"id":"a.two","name":"Two","about":"","version":"2","author":"","on":false,"needs":[],"error":"It broke","here":false}],
            "tabs": [{"ext_id":"a.one","id":"t","label":"Tab","icon":null,"widgets":[{"type":"heading","text":"Hello"},{"type":"row","children":[{"type":"button","id":"go","label":"Go","icon":null,"accent":true}]}]}],
            "badges": [{"ext_id":"a.one","text":"118 BPM","icon":"wave","action_id":null,"accent":true}]
        }"""))
        val (one, two) = s.cards!!
        assertEquals("One", one.name); assertTrue(one.on); assertEquals(listOf("a.two"), one.needs); assertEquals("", one.error); assertFalse(one.pcOnly); assertTrue(one.own); assertEquals(listOf("library:read"), one.can)
        assertEquals("It broke", two.error); assertTrue("it says where it runs", two.pcOnly); assertFalse(two.own)
        val t = s.tabs!!.single(); assertEquals("", t.icon); assertEquals("Hello", t.widgets[0].s("text"))
        val go = t.widgets[1].children.single(); assertEquals("Go", go.s("label")); assertEquals("no icon is no icon", "", go.s("icon")); assertTrue(go.b("accent"))
        assertEquals(ExtBadge("a.one", "118 BPM", "wave", "", true), s.badges!!.single())
        // What did not change is not there, which is something else than being empty.
        assertNull(s.settings); assertNull(s.themes); assertNull(s.designs)
        assertEquals(emptyList<ExtPanel>(), ExtScreen(JSONObject("""{"tabs":[]}""")).tabs)
    }

    @Test fun whatAnExtensionMayDoIsSaidInWords() {
        assertEquals("", abilities(emptyList())); assertEquals("a page of its own is nothing special", "", abilities(listOf("ui:sidebar", "storage")))
        assertEquals("It can use the internet.", abilities(listOf("network")))
        assertEquals("It can control the player, see what plays and use the internet.", abilities(listOf("network", "playback:read", "playback:control")))
    }

    // ------------------------------------------------------------ designs that people make

    private fun design(pages: String, ext: String = "me.mine") = ExtScreen(JSONObject("""{"designs":[{"ext_id":"$ext","spec":{"slug":"disc","label":"Mine","phone":{"pages":[$pages]}}}]}"""))
    private fun page(id: String, vararg blocks: String) = """{"id":"$id","body":{"type":"column","children":[${blocks.joinToString { "{\"type\":\"$it\"}" }}]}}"""

    @Test fun noDesignLocksAnybodyIn() {
        val d = design(page("now", "title", "nav")).designs!!.single()
        assertEquals("the settings are added", listOf("now", "set"), d.phone.pages.map { it.id }); assertTrue(d.phone.page("set")!!.nav); assertTrue(d.tablet.page("set") != null)
        assertEquals("a copy with the slug of the original does not take its place", "me.mine/disc", d.slug); assertEquals("disc", design(page("now", "nav"), "tntron.design-disc").designs!!.single().slug)
        // Designs that have their own way to the settings stay as they are.
        assertEquals(1, design(page("now", "settings")).designs!!.single().phone.pages.size)
        assertEquals(1, design("""{"id":"now","body":{"type":"column","children":[{"type":"keys","items":["play","setup"]}]}}""").designs!!.single().phone.pages.size)
        assertEquals("a sign alone is a way there, too", 1, design("""{"id":"now","body":{"type":"row","children":[{"type":"icon","id":"setup"}]}}""").designs!!.single().phone.pages.size)
        assertEquals(listOf("now", "set"), design(page("now", "title") + "," + page("set", "disc")).designs!!.single().phone.pages.map { it.id })
    }

    /** The five that come with the app, as the Lua engine hands them over. */
    private val bundled = JSONArray(File("src/main/assets/designs.json").readText()).let { a -> (0 until a.length()).map { k -> a.getJSONObject(k).let { Design.parse(it.getJSONObject("spec"), it.getString("ext_id")) } } }

    @Test fun nothingIsOutOfReachInAnyDesign() {
        assertEquals(listOf("android", "cover", "disc", "panels", "pixel"), bundled.map { it.slug }.sorted())
        val a = AppState()
        for (d in bundled) for (wide in listOf(false, true)) {
            a.design = d; a.wide = wide; val where = "${d.label}, ${if (wide) "tablet" else "phone"}"
            // The disc has the device on itself.
            for (k in listOf("like", "shuffle", "repeat", "loop", "sleep", "lyrics", "device")) assertTrue("$where: $k", a.layout!!.offers(k) || k == "device" && a.layout!!.offers("disc"))
            // What a design leaves out is in its settings, and what it has is not there twice.
            for (k in listOf("search", "queue", "repeat", "loop")) assertTrue("$where: $k", a.layout!!.offers(k) != k in settings(a))
        }
        a.design = design(page("now", "title", "nav")).designs!!.single(); a.wide = false
        assertEquals(listOf("design", "colours", "moving", "search", "queue", "repeat", "loop", "sleep"), settings(a).take(8))
    }

    @Test fun theRepeatedPartIsSaidInWords() {
        val a = AppState(); val n = a.now; assertEquals("", loopText(a))
        n.loopA = 60_000; assertEquals("1:00 to ...", loopText(a)); n.loopB = 83_000; assertEquals("1:00 to 1:23", loopText(a))
    }

    @Test fun aMistakeInADesignIsExplained() {
        val s = design(page("now", "title")); assertEquals(emptyList<Design>(), s.designs)
        assertEquals("This design has a mistake: there is no way to the settings: add d.nav{} or a key named 'setup'", s.wrong["me.mine"])
        assertTrue(design(page("lib", "nav")).wrong["me.mine"]!!.contains("a page with id 'now'"))
        val b = Block("column", JSONObject("""{"pad":[-4,8]}""")); assertEquals("nothing is narrower than nothing", listOf(0f, 8f, 0f, 8f), b.pad!!.toList())
    }

    // ------------------------------------------------------------ keys side by side

    private fun lines(l: List<IntRange>) = l.map { it.first to it.last }

    @Test fun keysThatDoNotFitGoIntoTheNextLine() {
        assertEquals(emptyList<IntRange>(), wrap(IntArray(0), 3, 100)); assertEquals(listOf(0 to 0), lines(wrap(intArrayOf(500), 3, 100)))
        assertEquals("exactly as wide as the line", listOf(0 to 2), lines(wrap(intArrayOf(30, 30, 34), 3, 100)))
        assertEquals("one dot too wide", listOf(0 to 1, 2 to 2), lines(wrap(intArrayOf(30, 30, 35), 3, 100)))
    }

    @Test fun noLineIsMuchShorterThanTheOthers() {
        // Six fit into the first line, which would leave one key alone in the second.
        val seven = IntArray(7) { 50 }
        assertEquals(listOf(0 to 5, 6 to 6), lines(wrap(seven, 3, 330))); assertEquals(listOf(0 to 3, 4 to 6), lines(balanced(seven, 3, 330)))
        assertEquals("what fits stays in one line", listOf(0 to 6), lines(balanced(seven, 3, 400)))
        // Any mix: the same number of lines, every key once and in order, nothing over the edge.
        val r = java.util.Random(4)
        repeat(300) {
            val w = IntArray(1 + r.nextInt(14)) { 20 + r.nextInt(180) }; val a = wrap(w, 3, 360); val b = balanced(w, 3, 360)
            assertEquals(a.size, b.size); assertEquals(w.indices.toList(), b.flatten())
            for (l in b) assertTrue(l.sumOf { w[it] } + 3 * (l.last - l.first) <= 360)
        }
    }

    // ------------------------------------------------------------ small things

    @Test fun wordsAroundNothingStayAway() {
        val song = mapOf("title" to "Neon {artist} $1", "artist" to "Null Meridian", "folder" to "")
        assertEquals("Neon {artist} $1 by Null Meridian", filledIn("{title} by {artist}", song::get))
        assertEquals("", filledIn("From {folder}", song::get))
        assertEquals("one value is enough", "Null Meridian, ", filledIn("{artist}, {folder}", song::get))
        assertEquals("what is no hole stays as it is", "tntron {what} {", filledIn("tntron {what} {", song::get))
    }

    @Test fun nothingIsNotTheWordNull() {
        val o = JSONObject().put("a", JSONObject.NULL).put("b", "x").put("n", 5)
        assertEquals("", o.str("a")); assertEquals("-", o.str("a", "-")); assertEquals("x", o.str("b")); assertEquals("", o.str("c")); assertEquals("5", o.str("n"))
        assertEquals("", JSONArray().put(JSONObject.NULL).str(0)); assertEquals("", JSONArray().str(3)); assertEquals("y", JSONArray().put("y").str(0))
        assertEquals("", Block("text", o).s("a")); assertEquals("bars", Block("visualizer", o).s("a", "bars"))
    }

    @Test fun plainWordsAreSpreadOverTheSong() {
        val plain = Lyrics(listOf(LyricLine(0, "one"), LyricLine(0, " "), LyricLine(0, "two"), LyricLine(0, "three")), false, "x")
        val t = Words.timed(plain, 20.0); assertTrue(t.synced); assertEquals(listOf("one", "two", "three"), t.lines.map { it.text })
        assertEquals("88 percent of the song, but no more than six seconds a line", listOf(0L, 5866L, 11733L), t.lines.map { it.ms })
        assertEquals(listOf(0L, 6000L, 12000L), Words.timed(plain, 200.0).lines.map { it.ms }); assertEquals(3000L, Words.timed(plain, 0.0).lines[1].ms)
        val synced = Lyrics(listOf(LyricLine(500, "a")), true, "y"); assertSame(synced, Words.timed(synced, 100.0))
    }
}
