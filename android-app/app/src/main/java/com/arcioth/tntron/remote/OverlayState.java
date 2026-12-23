package com.arcioth.tntron.remote;

import android.graphics.Bitmap;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Immutable snapshot of everything the on-stream overlay draws, built from one host status
 * update. Swapped atomically by {@link LinkHub} so the overlay can be rendered off the main thread.
 */
public final class OverlayState {
    public static final OverlayState EMPTY = new OverlayState();

    public final boolean connected;
    public final boolean playing;
    public final String title;
    public final String artist;
    public final String lyric;
    public final String lyricTranslated;
    public final String nextLyric;
    public final float[] bands;
    public final float beat;
    public final double position;
    public final double duration;
    public final double speed;
    /** {@link SystemClock#elapsedRealtime()} when the status arrived; lets the progress bar run between updates. */
    public final long receivedAtMs;

    public final int accent;
    public final int text;
    public final int muted;
    public final int card;
    public final boolean hueLoop;
    public final boolean bassGlow;
    public final String eqStyle;
    public final Bitmap cover;

    private OverlayState() {
        connected = false;
        playing = false;
        title = "";
        artist = "";
        lyric = "";
        lyricTranslated = "";
        nextLyric = "";
        bands = new float[16];
        beat = 0f;
        position = 0;
        duration = 0;
        speed = 1.0;
        receivedAtMs = SystemClock.elapsedRealtime();
        HostUiStyle s = new HostUiStyle();
        accent = s.accent;
        text = s.text;
        muted = s.muted;
        card = s.card;
        hueLoop = s.hueLoop;
        bassGlow = s.bassGlow;
        eqStyle = s.eqStyle;
        cover = null;
    }

    private OverlayState(JSONObject st, HostUiStyle style, Bitmap cover, boolean connected) {
        this.connected = connected;
        playing = connected && "playing".equalsIgnoreCase(st.optString("state", "stopped"));
        title = st.optString("title", "").trim();
        String ar = st.optString("artist", "").trim();
        String al = st.optString("album", "").trim();
        artist = ar.isEmpty() ? al : (al.isEmpty() ? ar : ar + " · " + al);
        lyric = st.optString("lyric", "").trim();
        lyricTranslated = st.optString("lyric_translated", "").trim();
        nextLyric = findNextLyric(st.optJSONArray("lyrics_window"));

        float[] b = new float[16];
        JSONArray arr = st.optJSONArray("bands");
        if (arr != null) {
            for (int i = 0; i < Math.min(16, arr.length()); i++) {
                b[i] = clamp01((float) arr.optDouble(i, 0.0));
            }
        }
        bands = b;
        beat = clamp01((float) st.optDouble("beat", 0.0));
        position = finiteOrZero(st.optDouble("position", 0.0));
        duration = finiteOrZero(st.optDouble("duration", 0.0));
        double sp = st.optDouble("speed", 1.0);
        speed = (Double.isNaN(sp) || sp <= 0) ? 1.0 : sp;
        receivedAtMs = SystemClock.elapsedRealtime();

        accent = style.accent;
        text = style.text;
        muted = style.muted;
        card = style.card;
        hueLoop = style.hueLoop;
        bassGlow = style.bassGlow;
        eqStyle = style.eqStyle == null ? "bars" : style.eqStyle.trim().toLowerCase(java.util.Locale.ROOT);
        this.cover = cover;
    }

    private OverlayState(boolean playing, String title, String artist, String lyric, String lyricTranslated, String nextLyric,
                         float[] bands, float beat, double position, double duration, double speed,
                         int accent, int text, int muted, int card, Bitmap cover) {
        this.connected = true;
        this.playing = playing;
        this.title = title;
        this.artist = artist;
        this.lyric = lyric;
        this.lyricTranslated = lyricTranslated;
        this.nextLyric = nextLyric;
        this.bands = bands;
        this.beat = beat;
        this.position = position;
        this.duration = duration;
        this.speed = speed;
        this.receivedAtMs = SystemClock.elapsedRealtime();
        this.accent = accent;
        this.text = text;
        this.muted = muted;
        this.card = card;
        this.hueLoop = false;
        this.bassGlow = true;
        this.eqStyle = "bars";
        this.cover = cover;
    }

    /** What this phone plays itself, times in seconds. */
    public static OverlayState ofPhone(boolean playing, String title, String artist, String lyric, String lyricTranslated,
                                       String nextLyric, float[] bands, float beat, double position, double duration,
                                       double speed, int accent, int text, int muted, int card, Bitmap cover) {
        return new OverlayState(playing, title, artist, lyric, lyricTranslated, nextLyric, bands, beat, position, duration,
                speed, accent, text, muted, card, cover);
    }

    public static OverlayState from(JSONObject status, HostUiStyle style, Bitmap cover, boolean connected) {
        if (status == null) return EMPTY;
        return new OverlayState(status, style == null ? new HostUiStyle() : style, cover, connected);
    }

    public boolean hasTrack() {
        return connected && !title.isEmpty();
    }

    /** Playback position extrapolated from the last status to {@code nowMs}. */
    public double positionAt(long nowMs) {
        double p = position;
        if (playing) p += Math.max(0, nowMs - receivedAtMs) / 1000.0 * speed;
        if (duration > 0) p = Math.min(p, duration);
        return Math.max(0, p);
    }

    /**
     * The host marks the active row of {@code lyrics_window} with a {@code "> "} prefix and pads
     * the others with two spaces; the row after the active one is the upcoming line.
     */
    static String findNextLyric(JSONArray window) {
        if (window == null) return "";
        for (int i = 0; i < window.length(); i++) {
            if (window.optString(i, "").startsWith("> ")) {
                for (int j = i + 1; j < window.length(); j++) {
                    String next = stripMarker(window.optString(j, ""));
                    if (!next.isEmpty()) return next;
                }
                return "";
            }
        }
        // Nothing is active yet (intro): the first row is what comes next.
        return window.length() > 0 ? stripMarker(window.optString(0, "")) : "";
    }

    private static String stripMarker(String row) {
        if (row.startsWith("> ") || row.startsWith("  ")) row = row.substring(2);
        return row.trim();
    }

    private static float clamp01(float v) {
        if (Float.isNaN(v)) return 0f;
        return Math.max(0f, Math.min(1f, v));
    }

    private static double finiteOrZero(double v) {
        return (Double.isNaN(v) || Double.isInfinite(v) || v < 0) ? 0 : v;
    }
}
