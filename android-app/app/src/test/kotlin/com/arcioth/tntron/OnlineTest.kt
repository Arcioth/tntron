package com.arcioth.tntron

import com.arcioth.tntron.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OnlineTest {
    @Test fun lrclibPrefersTimedLyricsOfTheRightLength() {
        val l = Words.lrclibBest("""[{"duration":120,"syncedLyrics":"[00:01.00]Wrong length"},{"duration":211,"plainLyrics":"Words only"},{"duration":210,"syncedLyrics":"[00:05.00]Right"},{"duration":212,"instrumental":true,"syncedLyrics":null,"plainLyrics":null}]""", 212.0)!!
        assertEquals(listOf(LyricLine(5000, "Right")), l.lines); assertTrue(l.synced); assertEquals("LRCLIB", l.from)
        // Timed lyrics of a much shorter version are worse than plain ones.
        assertFalse(Words.lrclibBest("""[{"duration":120,"syncedLyrics":"[00:01.00]No"},{"duration":211,"plainLyrics":"Words only"}]""", 212.0)!!.synced)
        assertNull(Words.lrclibBest("[]", 100.0))
    }

    @Test fun readsNeteaseKugouAndOvh() {
        assertEquals(42L, Words.neteaseId("""{"result":{"songs":[{"id":42,"duration":180000},{"id":99,"duration":250000}]}}""", 182.0))
        assertEquals("Neon sky", Words.neteaseLyrics("""{"lrc":{"lyric":"[00:10.50]Midnight drive\n[00:15:20]Neon sky"}}""")!!.lines[1].text)
        assertEquals("123" to "abc", Words.kugouPick("""{"candidates":[{"id":"123","accesskey":"abc"}]}"""))
        assertEquals("123" to "abc", Words.kugouPick("""{"candidates":[{"id":123,"accesskey":"abc"}]}"""))
        assertEquals(listOf(LyricLine(2000, "Hello")), Words.kugouLyrics("""{"content":"WzAwOjAyLjAwXUhlbGxv"}""")!!.lines)
        assertEquals(listOf("Line one", "Line two"), Words.ovhLyrics("""{"lyrics":"Paroles de la chanson Test par Artist\nLine one\nLine two"}""")!!.lines.map { it.text })
    }

    @Test fun cleansTitlesForTheSearch() {
        assertEquals("Nightcall" to "Kavinsky", Words.clean("Nightcall (Official Video) [4K]", "Kavinsky (feat. Lovefoxxx)"))
        assertEquals("Nightcall" to "Kavinsky", Words.clean("Kavinsky - Nightcall (Official Audio)", "KavinskyVEVO"))
        assertEquals("Nightcall" to "Kavinsky", Words.clean("Nightcall", "Kavinsky - Topic"))
        assertEquals("Self - Titled" to "Someone", Words.clean("Self - Titled", "Someone"))
        assertEquals("(Untitled)" to "", Words.clean("(Untitled)", ""))
    }

    @Test fun readsTranslations() = assertEquals("Merhaba\nDunya", Words.googleText("""[[["Merhaba\n","Hello\n",null,null],["Dunya","World",null,null],[null,null,"x"]],null,"en"]"""))

    @Test fun readsPodcastFeeds() {
        val s = Feeds.parse("https://example.com/feed.xml", """<?xml version="1.0"?><rss><channel>
            <title><![CDATA[Rust & Audio]]></title><itunes:author>Ann &amp; Bo</itunes:author>
            <image><url>https://example.com/small.png</url><title>Not this</title></image>
            <item><title>Ep&#8217;s 1</title><guid isPermaLink="false">one</guid><enclosure length="9" type='audio/mpeg' url='https://example.com/1.mp3?a=1&amp;b=2'/><itunes:duration>12:34</itunes:duration><pubDate>Tue, 02 Jan 2024 08:00:00 +0000</pubDate><description><![CDATA[<p>First<br/>line</p><ul><li>a &amp; b</li></ul>]]></description></item>
            <item><title>Only text</title></item>
            <item><title>Film</title><enclosure url="https://example.com/v.mp4" type="video/mp4"/></item>
            <item><title>Ep 2</title><enclosure url="https://example.com/2.mp3" type="audio/mpeg"/><itunes:duration>3723</itunes:duration><pubDate>Wed, 03 Jan 2024 08:00:00 GMT</pubDate>
            </channel></rss>""")
        assertEquals("Rust & Audio", s.title); assertEquals("Ann & Bo", s.by); assertEquals("https://example.com/small.png", s.art)
        assertEquals(listOf("Ep 2", "Ep’s 1"), s.episodes.map { it.title })
        val e = s.episodes[1]
        assertEquals("https://example.com/1.mp3?a=1&b=2", e.url); assertEquals("one", e.id); assertEquals(754_000, e.durationMs)
        assertEquals(1704182400000, e.dateMs); assertEquals("First\nline\na & b", e.about)
        assertEquals(3_723_000, s.episodes[0].durationMs); assertEquals("https://example.com/2.mp3", s.episodes[0].id)
    }

    @Test fun findsPodcastsInTheDirectory() {
        val f = Feeds.found("""{"results":[{"collectionName":"News","artistName":"A","feedUrl":"https://a/f","artworkUrl600":"https://a/i"},{"collectionName":"No feed"}]}""")
        assertEquals(1, f.size); assertEquals("News", f[0].title); assertEquals("https://a/i", f[0].art)
    }

    @Test fun understandsYoutubeAddresses() {
        for (u in listOf("https://www.youtube.com/watch?v=jNQXAC9IVRw&t=3", "https://youtu.be/jNQXAC9IVRw?si=x", "https://m.youtube.com/watch?app=x&v=jNQXAC9IVRw", "https://www.youtube.com/shorts/jNQXAC9IVRw", "https://www.youtube.com/live/jNQXAC9IVRw")) assertEquals("jNQXAC9IVRw", Youtube.id(u))
        assertNull(Youtube.id("https://example.com/")); assertEquals("PLFgquLnL59alCl", Youtube.playlist("https://www.youtube.com/playlist?list=PLFgquLnL59alCl"))
    }

    @Test fun readsYoutubeAnswers() {
        val s = Youtube.songs(JSONObject("""{"contents":[{"videoRenderer":{"videoId":"jNQXAC9IVRw","title":{"runs":[{"text":"Me at "},{"text":"the zoo"}]},"ownerText":{"runs":[{"text":"jawed"}]},"lengthText":{"simpleText":"0:19"}}},
            {"videoRenderer":{"videoId":"jNQXAC9IVRw","title":{"simpleText":"twice"}}},{"adRenderer":{}},
            {"videoRenderer":{"videoId":"dQw4w9WgXcQ","title":{"simpleText":"Rick Astley - Never Gonna Give You Up"},"ownerText":{"simpleText":"Rick Astley - Topic"},"lengthText":{"simpleText":"3:33"}}},
            {"lockupViewModel":{"contentType":"LOCKUP_CONTENT_TYPE_VIDEO","contentId":"abcdefghijk","contentImage":{"x":[{"thumbnailBadgeViewModel":{"text":"1:02:03"}}]},"metadata":{"lockupMetadataViewModel":{"title":{"content":"Mix"},"metadata":{"contentMetadataViewModel":{"metadataRows":[{"metadataParts":[{"text":{"content":"DJ"}}]}]}}}}}},
            {"lockupViewModel":{"contentType":"LOCKUP_CONTENT_TYPE_PLAYLIST","contentId":"PLxxxxxxxxxxx"}}]}"""))
        assertEquals(listOf("Me at the zoo", "Never Gonna Give You Up", "Mix"), s.map { it.title }); assertEquals(listOf("jawed", "Rick Astley", "DJ"), s.map { it.artist })
        assertEquals(listOf(19_000L, 213_000L, 3_723_000L), s.map { it.durationMs }); assertEquals("https://www.youtube.com/watch?v=jNQXAC9IVRw", s[0].id)
    }

    @Test fun picksTheBestSound() {
        val o = JSONObject("""{"playabilityStatus":{"status":"OK"},"streamingData":{"expiresInSeconds":"21540","adaptiveFormats":[
            {"url":"v","mimeType":"video/mp4","bitrate":900000},{"url":"a","mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":130000,"contentLength":"5"},
            {"url":"b","mimeType":"audio/webm; codecs=\"opus\"","bitrate":140000},{"url":"c","mimeType":"audio/webm","bitrate":150000,"isDrc":true},
            {"url":"d","mimeType":"audio/webm","bitrate":160000,"audioTrack":{"audioIsDefault":false}},{"mimeType":"audio/webm","bitrate":999999}]}}""")
        assertEquals("b", Youtube.pick(o, "x", false)!!.url)
        val k = Youtube.pick(o, "x", true)!!; assertEquals("a", k.url); assertEquals(5L, k.bytes); assertEquals(130, k.kbps)
        val robot = JSONObject("""{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Sign in to confirm you’re not a bot"}}""")
        assertNull(Youtube.pick(robot, "x", false)); assertTrue(Youtube.reason(robot), "robot" in Youtube.reason(robot))
        val live = Youtube.pick(JSONObject("""{"playabilityStatus":{"status":"OK"},"videoDetails":{"isLive":true},"streamingData":{"hlsManifestUrl":"h"}}"""), "x", false)!!
        assertTrue(live.live); assertEquals("h", live.url)
    }

    @Test fun historyCountsAndSurvivesSaving() {
        val a = Song("1", "A", "X"); val b = Song("2", "B", "Y"); val h = History()
        h.add(a, 120_000, 100, true); h.add(a.copy(id = "pc", source = Source.PC), 60_000, 101, true); h.add(b, 90_000, 102, true); h.add(b, 1000, 90, false)
        val s = History().apply { read(h.write()) }.sum(103)
        assertEquals(h.sum(103), s)
        // Day 103 has just begun, so the three days before it still count.
        assertEquals(3, s.streak); assertEquals(3, s.plays); assertEquals("A", s.top[0].first.title); assertEquals(2, s.top[0].second)
        assertEquals("X" to 180_000L, s.artists[0]); assertEquals(listOf(0, 0, 0, 2, 1, 2, 0), s.days); assertEquals(271_000, s.totalMs)
        assertEquals(0, h.sum(104).streak)
    }
}
