package com.arcioth.tntron.android;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StreamConfigTest {
    @Test
    public void youtubeKeyPublishesToYoutubesSecureIngest() {
        StreamConfig c = new StreamConfig();
        assertTrue("YouTube is the default destination", c.isYoutube());
        c.youtubeKey = " abcd-efgh-ijkl-mnop-qrst ";
        assertEquals("rtmps://a.rtmps.youtube.com/live2/abcd-efgh-ijkl-mnop-qrst", c.endpoint());
        assertNull(c.validationError());
        assertTrue(StreamConfig.isSupportedUrl(c.endpoint()));

        // The custom server fields are ignored while YouTube is selected.
        c.serverUrl = "rtmp://other.example.com/app";
        c.streamKey = "other";
        assertEquals("rtmps://a.rtmps.youtube.com/live2/abcd-efgh-ijkl-mnop-qrst", c.endpoint());
    }

    @Test
    public void aFullIngestUrlPastedAsTheYoutubeKeyIsUsedAsGiven() {
        StreamConfig c = new StreamConfig();
        c.youtubeKey = "rtmp://b.rtmp.youtube.com/live2?backup=1/abcd-efgh";
        assertEquals("rtmp://b.rtmp.youtube.com/live2?backup=1/abcd-efgh", c.endpoint());
        assertNull(c.validationError());
    }

    @Test
    public void youtubeKeyProblemsAreExplainedBeforeStarting() {
        StreamConfig c = new StreamConfig();
        assertEquals("Paste your YouTube stream key first", c.validationError());
        c.youtubeKey = "abcd efgh";
        assertTrue(c.validationError().contains("no spaces"));
        c.youtubeKey = "https://youtube.com/live/abc";
        assertTrue(c.validationError().contains("rtmp://"));
    }

    @Test
    public void customDestinationNeedsAPublishableUrl() {
        StreamConfig c = new StreamConfig();
        c.destination = StreamConfig.DEST_CUSTOM;
        c.youtubeKey = "abcd-efgh";
        assertNotNull("a YouTube key does not make a custom server valid", c.validationError());
        c.serverUrl = "rtmp://live.example.com/app";
        assertNull(c.validationError());
    }

    @Test
    public void youtubeBitrateSuggestionTracksResolutionAndFrameRate() {
        StreamConfig c = new StreamConfig();
        c.resolution = 720;
        c.fps = 30;
        assertArrayEquals(new int[]{1500, 4000}, c.youtubeSuggestedKbps());
        c.fps = 60;
        assertArrayEquals(new int[]{2250, 6000}, c.youtubeSuggestedKbps());
        c.resolution = 1080;
        assertArrayEquals(new int[]{4500, 9000}, c.youtubeSuggestedKbps());
        c.fps = 30;
        assertArrayEquals(new int[]{3000, 6000}, c.youtubeSuggestedKbps());
        c.resolution = 480;
        assertArrayEquals(new int[]{500, 2000}, c.youtubeSuggestedKbps());
    }

    @Test
    public void endpointJoinsServerUrlAndKey() {
        StreamConfig c = new StreamConfig();
        c.destination = StreamConfig.DEST_CUSTOM;
        c.serverUrl = " rtmp://live.example.com/app/ ";
        c.streamKey = " abc123 ";
        assertEquals("rtmp://live.example.com/app/abc123", c.endpoint());

        c.streamKey = "";
        c.serverUrl = "srt://192.168.1.20:8890?streamid=publish:phone";
        assertEquals("srt://192.168.1.20:8890?streamid=publish:phone", c.endpoint());
    }

    @Test
    public void onlyPublishableSchemesAreAccepted() {
        assertTrue(StreamConfig.isSupportedUrl("rtmp://a/b"));
        assertTrue(StreamConfig.isSupportedUrl("RTMPS://a/b"));
        assertTrue(StreamConfig.isSupportedUrl("rtsp://a/b"));
        assertTrue(StreamConfig.isSupportedUrl("srt://a:1"));
        assertFalse(StreamConfig.isSupportedUrl("https://a/b"));
        assertFalse(StreamConfig.isSupportedUrl("live.example.com/app"));
        assertFalse(StreamConfig.isSupportedUrl(""));
        assertFalse(StreamConfig.isSupportedUrl(null));
    }

    @Test
    public void frameGeometryFollowsOrientation() {
        StreamConfig c = new StreamConfig();
        c.resolution = 720;
        c.portrait = true;
        assertEquals(720, c.frameWidth());
        assertEquals(1280, c.frameHeight());
        c.portrait = false;
        assertEquals(1280, c.frameWidth());
        assertEquals(720, c.frameHeight());

        c.resolution = 1080;
        assertEquals(1920, c.longSide());
        // 480p is not an exact 16:9 multiple; the encoder needs even dimensions.
        c.resolution = 480;
        assertEquals(854, c.longSide());
    }

    @Test
    public void deviceAudioModesMapToCaptureSources() {
        StreamConfig c = new StreamConfig();
        c.deviceAudio = StreamConfig.DEVICE_AUDIO_OFF;
        assertFalse(c.usesMicrophone() || c.usesInternalAudio());
        c.deviceAudio = StreamConfig.DEVICE_AUDIO_INTERNAL;
        assertTrue(c.usesInternalAudio() && !c.usesMicrophone());
        c.deviceAudio = StreamConfig.DEVICE_AUDIO_MIC;
        assertTrue(c.usesMicrophone() && !c.usesInternalAudio());
        c.deviceAudio = StreamConfig.DEVICE_AUDIO_MIX;
        assertTrue(c.usesMicrophone() && c.usesInternalAudio());
    }
}
