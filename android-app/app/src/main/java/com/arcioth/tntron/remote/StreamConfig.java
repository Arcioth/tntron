package com.arcioth.tntron.remote;

import android.content.SharedPreferences;

/** Screen-stream settings, persisted in the app's shared preferences. */
public final class StreamConfig {
    public static final int DEVICE_AUDIO_OFF = 0;
    public static final int DEVICE_AUDIO_INTERNAL = 1;
    public static final int DEVICE_AUDIO_MIC = 2;
    public static final int DEVICE_AUDIO_MIX = 3;

    public static final int[] RESOLUTIONS = {480, 720, 1080};
    public static final int[] BITRATES_KBPS = {1500, 2500, 4000, 6000};
    public static final int[] FRAME_RATES = {30, 60};

    public static final int DEST_YOUTUBE = 0;
    public static final int DEST_CUSTOM = 1;

    /** YouTube Live's primary RTMPS ingest; the stream key is appended as the stream name. */
    public static final String YOUTUBE_INGEST = "rtmps://a.rtmps.youtube.com/live2";

    public static final int AUDIO_SAMPLE_RATE = 44100;
    public static final int AUDIO_CHANNELS = 2;
    public static final int AUDIO_BITRATE = 160 * 1000;

    public int destination = DEST_YOUTUBE;
    /** YouTube stream key (or a full ingest URL pasted from YouTube Studio). */
    public String youtubeKey = "";
    /** Custom destination: server URL plus optional key. */
    public String serverUrl = "";
    public String streamKey = "";
    /** Short side of the frame in pixels; the long side follows 16:9. */
    public int resolution = 720;
    public boolean portrait = true;
    public int bitrateKbps = 2500;
    public int fps = 30;

    /** Mix what the PC is playing (tntron's output) into the stream audio. */
    public boolean hostMusic = true;
    /** 0..150 percent. */
    public int hostMusicVolume = 100;
    public int deviceAudio = DEVICE_AUDIO_OFF;

    public boolean overlayNowPlaying = true;
    public boolean overlayLyrics = true;
    public boolean overlayVisualizer = true;
    public boolean overlayReactive = true;
    public boolean overlayTop = false;

    public static StreamConfig load(SharedPreferences p) {
        StreamConfig c = new StreamConfig();
        c.serverUrl = p.getString("stream_url", c.serverUrl);
        c.streamKey = p.getString("stream_key", c.streamKey);
        c.youtubeKey = p.getString("stream_yt_key", c.youtubeKey);
        // Settings saved before YouTube support existed keep pointing at their own server.
        int dest = p.getInt("stream_dest", c.serverUrl.trim().isEmpty() ? DEST_YOUTUBE : DEST_CUSTOM);
        c.destination = dest == DEST_CUSTOM ? DEST_CUSTOM : DEST_YOUTUBE;
        c.resolution = oneOf(p.getInt("stream_res", c.resolution), RESOLUTIONS, 720);
        c.portrait = p.getBoolean("stream_portrait", c.portrait);
        c.bitrateKbps = oneOf(p.getInt("stream_bitrate", c.bitrateKbps), BITRATES_KBPS, 2500);
        c.fps = oneOf(p.getInt("stream_fps", c.fps), FRAME_RATES, 30);
        c.hostMusic = p.getBoolean("stream_music", c.hostMusic);
        c.hostMusicVolume = Math.max(0, Math.min(150, p.getInt("stream_music_vol", c.hostMusicVolume)));
        int da = p.getInt("stream_device_audio", c.deviceAudio);
        c.deviceAudio = (da < DEVICE_AUDIO_OFF || da > DEVICE_AUDIO_MIX) ? DEVICE_AUDIO_OFF : da;
        c.overlayNowPlaying = p.getBoolean("ov_now", c.overlayNowPlaying);
        c.overlayLyrics = p.getBoolean("ov_lyrics", c.overlayLyrics);
        c.overlayVisualizer = p.getBoolean("ov_viz", c.overlayVisualizer);
        c.overlayReactive = p.getBoolean("ov_fx", c.overlayReactive);
        c.overlayTop = p.getBoolean("ov_top", c.overlayTop);
        return c;
    }

    public void save(SharedPreferences p) {
        p.edit()
                .putString("stream_url", serverUrl)
                .putString("stream_key", streamKey)
                .putString("stream_yt_key", youtubeKey)
                .putInt("stream_dest", destination)
                .putInt("stream_res", resolution)
                .putBoolean("stream_portrait", portrait)
                .putInt("stream_bitrate", bitrateKbps)
                .putInt("stream_fps", fps)
                .putBoolean("stream_music", hostMusic)
                .putInt("stream_music_vol", hostMusicVolume)
                .putInt("stream_device_audio", deviceAudio)
                .putBoolean("ov_now", overlayNowPlaying)
                .putBoolean("ov_lyrics", overlayLyrics)
                .putBoolean("ov_viz", overlayVisualizer)
                .putBoolean("ov_fx", overlayReactive)
                .putBoolean("ov_top", overlayTop)
                .apply();
    }

    /** Long side of the frame: 16:9 of {@link #resolution}, kept even for the encoder. */
    public int longSide() {
        int v = Math.round(resolution * 16f / 9f);
        return v + (v & 1);
    }

    /** Width of the frame as viewers see it. */
    public int frameWidth() {
        return portrait ? resolution : longSide();
    }

    /** Height of the frame as viewers see it. */
    public int frameHeight() {
        return portrait ? longSide() : resolution;
    }

    public boolean usesMicrophone() {
        return deviceAudio == DEVICE_AUDIO_MIC || deviceAudio == DEVICE_AUDIO_MIX;
    }

    public boolean usesInternalAudio() {
        return deviceAudio == DEVICE_AUDIO_INTERNAL || deviceAudio == DEVICE_AUDIO_MIX;
    }

    /** True when the endpoint is something RootEncoder's generic client can publish to. */
    public static boolean isSupportedUrl(String url) {
        if (url == null) return false;
        String u = url.trim().toLowerCase(java.util.Locale.ROOT);
        return u.startsWith("rtmp://") || u.startsWith("rtmps://")
                || u.startsWith("rtsp://") || u.startsWith("rtsps://")
                || u.startsWith("srt://") || u.startsWith("udp://");
    }

    public boolean isYoutube() {
        return destination == DEST_YOUTUBE;
    }

    /**
     * Where a YouTube key publishes to. YouTube Studio shows the key and the ingest URL separately;
     * a full URL pasted into the key field is used as given.
     */
    public static String youtubeEndpoint(String key) {
        String k = key == null ? "" : key.trim();
        if (isSupportedUrl(k)) return k;
        while (k.startsWith("/")) k = k.substring(1);
        return YOUTUBE_INGEST + "/" + k;
    }

    /** Why the stream cannot be started with these settings, or null when they are usable. */
    public String validationError() {
        if (isYoutube()) {
            String k = youtubeKey == null ? "" : youtubeKey.trim();
            if (k.isEmpty()) return "Paste your YouTube stream key first";
            if (k.matches(".*\\s.*")) return "A YouTube stream key has no spaces — paste it again";
            String lower = k.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("://") && !lower.startsWith("rtmp://") && !lower.startsWith("rtmps://")) {
                return "YouTube ingest URLs start with rtmp:// or rtmps://";
            }
            return null;
        }
        return isSupportedUrl(endpoint()) ? null : "Enter an rtmp://, rtsp:// or srt:// server URL";
    }

    /**
     * YouTube's suggested video bitrate range for the selected resolution and frame rate, in kbps
     * ({min, max}), from its live encoder settings guidelines for H.264.
     */
    public int[] youtubeSuggestedKbps() {
        boolean high = fps > 30;
        if (resolution >= 1080) return high ? new int[]{4500, 9000} : new int[]{3000, 6000};
        if (resolution >= 720) return high ? new int[]{2250, 6000} : new int[]{1500, 4000};
        return new int[]{500, 2000};
    }

    /** The publish URL: YouTube's ingest for a YouTube key, otherwise the server URL joined with the key. */
    public String endpoint() {
        if (isYoutube()) return youtubeEndpoint(youtubeKey);
        String url = serverUrl == null ? "" : serverUrl.trim();
        String key = streamKey == null ? "" : streamKey.trim();
        if (key.isEmpty()) return url;
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        return url + "/" + key;
    }

    public OverlayOptions overlayOptions() {
        return new OverlayOptions(overlayNowPlaying, overlayLyrics, overlayVisualizer, overlayReactive, overlayTop);
    }

    private static int oneOf(int value, int[] allowed, int fallback) {
        for (int a : allowed) {
            if (a == value) return value;
        }
        return fallback;
    }

    /** Which overlay layers are drawn and where; immutable so it can be read from the render thread. */
    public static final class OverlayOptions {
        public final boolean nowPlaying;
        public final boolean lyrics;
        public final boolean visualizer;
        public final boolean reactive;
        public final boolean top;

        public OverlayOptions(boolean nowPlaying, boolean lyrics, boolean visualizer, boolean reactive, boolean top) {
            this.nowPlaying = nowPlaying;
            this.lyrics = lyrics;
            this.visualizer = visualizer;
            this.reactive = reactive;
            this.top = top;
        }

        public boolean anythingVisible() {
            return nowPlaying || lyrics || visualizer || reactive;
        }
    }
}
