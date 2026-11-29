package com.arcioth.tntron.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StreamConfigTest {
    @Test
    public void endpointJoinsServerUrlAndKey() {
        StreamConfig c = new StreamConfig();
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
