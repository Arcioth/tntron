package com.arcioth.tntron.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class OverlayStateTest {
    private static JSONObject status() throws Exception {
        return new JSONObject("{\"state\":\"playing\",\"title\":\" Night Drive \",\"artist\":\"Aoi\",\"album\":\"Neon\","
                + "\"lyric\":\"Midnight drive\",\"lyric_translated\":\"Trajet de minuit\","
                + "\"lyrics_window\":[\"  Intro line\",\"> Midnight drive\",\"  Neon sky\",\"  Last line\"],"
                + "\"bands\":[0.5,1.7,-0.2],\"beat\":0.8,\"position\":10.0,\"duration\":11.5,\"speed\":1.5}");
    }

    @Test
    public void nextLyricIsTheRowAfterTheActiveOne() throws Exception {
        assertEquals("Neon sky", OverlayState.findNextLyric(status().getJSONArray("lyrics_window")));
        assertEquals("the last row has nothing after it", "",
                OverlayState.findNextLyric(new JSONArray("[\"  A\",\"> B\"]")));
        assertEquals("before the first line starts, the first row is what comes next", "A",
                OverlayState.findNextLyric(new JSONArray("[\"  A\",\"  B\"]")));
        assertEquals("", OverlayState.findNextLyric(null));
    }

    @Test
    public void parsesStatusIntoOverlayFields() throws Exception {
        OverlayState s = OverlayState.from(status(), new HostUiStyle(), null, true);
        assertTrue(s.playing);
        assertTrue(s.hasTrack());
        assertEquals("Night Drive", s.title);
        assertEquals("Aoi · Neon", s.artist);
        assertEquals("Midnight drive", s.lyric);
        assertEquals("Trajet de minuit", s.lyricTranslated);
        assertEquals("Neon sky", s.nextLyric);
        assertEquals(0.5f, s.bands[0], 1e-6);
        assertEquals("band levels are clamped to 0..1", 1f, s.bands[1], 1e-6);
        assertEquals(0f, s.bands[2], 1e-6);
        assertEquals(0f, s.bands[15], 1e-6);
        assertEquals(0.8f, s.beat, 1e-6);
    }

    @Test
    public void progressRunsBetweenStatusUpdatesAndStopsAtTheEnd() throws Exception {
        OverlayState s = OverlayState.from(status(), new HostUiStyle(), null, true);
        // Half a second later at 1.5x speed.
        assertEquals(10.75, s.positionAt(s.receivedAtMs + 500), 1e-6);
        assertEquals(11.5, s.positionAt(s.receivedAtMs + 60_000), 1e-6);
    }

    @Test
    public void aLostLinkStopsTheOverlayFromPlaying() throws Exception {
        OverlayState s = OverlayState.from(status(), new HostUiStyle(), null, false);
        assertFalse(s.playing);
        assertFalse(s.hasTrack());
        assertEquals(10.0, s.positionAt(s.receivedAtMs + 5000), 1e-6);
        assertFalse(OverlayState.from(null, null, null, true).hasTrack());
    }
}
