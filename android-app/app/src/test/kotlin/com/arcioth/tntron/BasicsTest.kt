package com.arcioth.tntron

import com.arcioth.tntron.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BasicsTest {
    // ------------------------------------------------------------ the order of a mixed list

    private fun walk(o: Order, from: Int): List<Int> { val out = ArrayList<Int>(); var i = from; while (i >= 0) { out.add(i); i = o.next(i) }; return out }

    @Test fun aMixedListPlaysEverySongOnce() {
        val o = Order.mixed(40, 7)
        assertEquals(7, o.list[0]); assertEquals((0 until 40).toList(), o.list.sorted()); assertEquals(o.list.toList(), walk(o, 7))
        assertEquals(-1, o.prev(7)); assertEquals(o.list[4], o.prev(o.list[5]))
        assertEquals((0 until 3).toList(), Order.mixed(3, -1).list.sorted()); assertEquals(0, Order.mixed(0, -1).size)
    }

    @Test fun aSongPutBehindAnotherOneAlsoPlaysBehindIt() {
        val o = Order(intArrayOf(2, 0, 1))
        // Behind song 0, so at place 1 of the list: the old 1 and 2 move up.
        assertEquals(listOf(3, 0, 1, 2), o.insert(1, 1).list.toList())
        assertEquals("what is added at the end plays last", listOf(2, 0, 1, 3, 4), o.insert(3, 2).list.toList())
        assertEquals(listOf(0, 3, 1, 2), o.insert(0, 1).list.toList())
        assertEquals(listOf(1, 0), o.remove(1, 2).list.toList()); assertEquals(listOf(0), o.remove(0, 2).list.toList())
    }

    // ------------------------------------------------------------ names

    @Test fun twoComesBeforeTen() {
        assertEquals(listOf("1 a", "2 b", "02 c", "10 d", "a", "b2", "b10"), listOf("b10", "10 d", "a", "02 c", "b2", "2 b", "1 a").sortedWith(compareBy(Names.natural) { it }))
        assertEquals(0, Names.natural.compare("07", "7")); assertTrue(Names.natural.compare("a", "ab") < 0)
        // Longer than any number type.
        assertTrue(Names.natural.compare("99999999999999999999998", "99999999999999999999999") < 0)
    }

    @Test fun findsTheSameSongOnTheOtherDevice() {
        fun s(t: String, a: String, ms: Long = 0) = Song("x", t, a, durationMs = ms)
        assertTrue(Names.same(s("Nightcall", "Kavinsky", 258_000), s("Kavinsky - Nightcall (Official Video)", "KavinskyVEVO", 259_500)))
        assertTrue(Names.same(s("Déjà Vu", "Beyoncé"), s("Deja vu", "beyonce feat. Jay-Z")))
        assertTrue("no artist is no reason against it", Names.same(s("01", ""), s("01", "Someone")))
        assertEquals("Never Gonna Give You Up (Official Video)", Names.alone("Rick Astley - Never Gonna Give You Up (Official Video)", "Rick Astley"))
        for (t in listOf("Muse of Fire", "Muse", "Muse -", "Song - Muse")) assertEquals(t, Names.alone(t, "Muse"))
        assertFalse("another length is another version", Names.same(s("Nightcall", "Kavinsky", 258_000), s("Nightcall", "Kavinsky", 300_000)))
        assertFalse(Names.same(s("Intro", "One"), s("Intro", "Two")))
    }

    // ------------------------------------------------------------ lyrics inside a file

    private fun frame(vararg parts: Any): ByteArray = ByteArrayOutputStream().apply { for (p in parts) when (p) { is Int -> write(p); is String -> write(p.toByteArray(Charsets.UTF_8)); is ByteArray -> write(p) } }.toByteArray()
    private fun ms(v: Int) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())

    @Test fun readsTheTextInsideAFile() {
        assertEquals(listOf("Öne", "two"), Tagged.words("USLT", frame(3, "eng", "note", 0, "Öne\ntwo"))!!.lines.map { it.text })
        val wide = frame(1, "eng", byteArrayOf(-1, -2, 0, 0), "Çok iyi".toByteArray(Charsets.UTF_16))
        assertEquals("Çok iyi", Tagged.words("USLT", wide)!!.lines.single().text)
        val l = Tagged.words("USLT", frame(0, "eng", 0, "[00:01.50]Timed\n[00:03.00]too"))!!
        assertTrue(l.synced); assertEquals(1500L, l.lines[0].ms)
        assertNull(Tagged.words("USLT", frame(3, "eng", 0))); assertNull(Tagged.words("USLT", ByteArray(2))); assertNull(Tagged.words("APIC", ByteArray(9)))
    }

    @Test fun readsTimedLinesAndSyllables() {
        val lines = Tagged.words("SYLT", frame(3, "eng", 2, 1, 0, "First line", 0, ms(1000), "Second", 0, ms(70_000)))!!
        assertEquals(listOf(LyricLine(1000, "First line"), LyricLine(70_000, "Second")), lines.lines)
        val parts = Tagged.words("SYLT", frame(3, "eng", 2, 1, 0, "\nHel", 0, ms(100), "lo", 0, ms(300), "\nyou ", 0, ms(900), "there", 0, ms(1200), "\nend", 0, ms(2000)))!!
        assertEquals(listOf(LyricLine(100, "Hello"), LyricLine(900, "you there"), LyricLine(2000, "end")), parts.lines)
        val wide = Tagged.words("SYLT", frame(1, "eng", 2, 1, byteArrayOf(-1, -2, 0, 0), "Один".toByteArray(Charsets.UTF_16), 0, 0, ms(5), "два".toByteArray(Charsets.UTF_16BE), 0, 0, ms(9)))!!
        assertEquals(listOf("Один", "два"), wide.lines.map { it.text })
        assertNull("frames instead of milliseconds", Tagged.words("SYLT", frame(3, "eng", 1, 1, 0, "a", 0, ms(1), "b", 0, ms(2))))
        assertNull("cut off", Tagged.words("SYLT", frame(3, "eng", 2, 1, 0, "a", 0, ms(1), "b")))
    }

    // ------------------------------------------------------------ themes and extensions in files

    private fun zip(vararg f: Pair<String, String>) = ByteArrayOutputStream().also { b -> ZipOutputStream(b).use { z -> for ((n, t) in f) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } } }.toByteArray()
    private fun refuses(what: String, work: () -> Unit) { try { work(); fail("took it anyway") } catch (e: IllegalArgumentException) { assertTrue(e.message, what in e.message!!) } }

    @Test fun readsThemesFromFiles() {
        val t = Tnt.read("night.tnt", """{"tnt_format":"tntron-theme-v1","config":{"base":"#101014","text":"fff","accent":"FF4D2E","label":"Night Shift"}}""".toByteArray()).theme!!
        assertEquals("night-shift", t.slug); assertFalse(t.light); assertEquals(0xFF101014.toInt(), t.base); assertEquals(0xFFFFFFFF.toInt(), t.text)
        assertEquals("what is written comes back the same", t, Tnt.theme(Tnt.write(t)))
        assertTrue(Tnt.read("day.tnt", """{"base":"#fafafa","text":"#111111","accent":"#0055ff"}""".toByteArray()).theme!!.light)
        refuses("only tntron on the PC") { Tnt.read("x.tnt", """{"tnt_format":"tntron-buttons-v1","config":{}}""".toByteArray()) }
        refuses("no theme") { Tnt.read("x.tnt", """{"base":"#101014"}""".toByteArray()) }
        refuses("does not know") { Tnt.read("x.tnt", "hello".toByteArray()) }
        refuses("zip") { Tnt.read("main.lua", "local x = 1".toByteArray()) }
    }

    @Test fun readsExtensionsFromFiles() {
        val m = """{"id":"me.stars","name":"Stars"}"""
        for (z in listOf(zip("manifest.json" to m, "main.lua" to "-- hi"), zip("stars/main.lua" to "-- hi", "stars/manifest.json" to m, "stars/deep/manifest.json" to "{}"))) {
            val p = Tnt.read("stars.zip", z).extensions.single(); assertEquals(listOf("stars", "Stars", "-- hi"), listOf(p.slug, p.name, p.lua))
        }
        assertEquals("own.lua's text", Tnt.read("a.zip", zip("manifest.json" to """{"id":"a","main":"own.lua"}""", "own.lua" to "own.lua's text")).extensions.single().lua)
        refuses("no manifest") { Tnt.read("a.zip", zip("main.lua" to "x")) }
        refuses("no main.lua") { Tnt.read("a.zip", zip("manifest.json" to m)) }
        refuses("no id") { Tnt.read("a.zip", zip("manifest.json" to "{}", "main.lua" to "x")) }
        refuses("too large") { Tnt.read("a.zip", zip("manifest.json" to m, "main.lua" to "x".repeat((2 shl 20) + 1))) }
        val all = Tnt.read("backup.tnt", JSONObject().put("config", JSONObject().put("state", JSONObject().put("active_theme", "nord")).put("extensions", JSONObject()
            .put("../../evil", JSONObject().put("manifest", m).put("main_lua", "-- x")).put("broken", JSONObject().put("manifest", "{").put("main_lua", "-- x")))).toString().toByteArray())
        assertEquals("nord", all.slug); assertEquals("a name cannot lead out of the folder", "evil", all.extensions.single().slug)
    }

    // ------------------------------------------------------------ what was heard

    @Test fun countsDaysAndPlays() {
        val h = History(); val a = Song("1", "A", "Ann", durationMs = 200_000); val b = Song("2", "B", "Bo")
        h.add(a, 120_000, 100, true); h.add(a, 60_000, 101, false); h.add(b, 300_000, 102, true); h.add(a.copy(id = "https://x", source = Source.YOUTUBE), 60_000, 102, true)
        val s = h.sum(102)
        assertEquals(540_000L, s.totalMs); assertEquals(3, s.plays); assertEquals(3, s.streak); assertEquals(listOf(0, 0, 0, 0, 2, 1, 6), s.days)
        assertEquals("the same song from two places is one", listOf("A" to 2, "B" to 1), s.top.map { it.first.title to it.second }); assertEquals("Bo", s.artists[0].first)
        assertEquals("a day that has just begun breaks nothing", 3, h.sum(103).streak); assertEquals(0, h.sum(104).streak)
        val again = History().apply { read(h.write()) }
        assertEquals(s, again.sum(102))
    }

    @Test fun writesLyricsTheWayItReadsThem() {
        val old = java.util.Locale.getDefault()
        try {
            // A phone set to Arabic has other digits.
            for (l in listOf("ar-EG", "tr-TR", "en-US")) { java.util.Locale.setDefault(java.util.Locale.forLanguageTag(l)); val t = Lyrics(listOf(LyricLine(61_230, "Hi"), LyricLine(600_010, "")), true, ""); assertEquals(l, t, Lrc.parse(Lrc.write(t))) }
        } finally { java.util.Locale.setDefault(old) }
    }
}
