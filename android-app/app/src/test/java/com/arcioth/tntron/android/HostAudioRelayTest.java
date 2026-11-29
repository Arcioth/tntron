package com.arcioth.tntron.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Drives {@link HostAudioRelay} against a fake host speaking the {@code audio_stream} protocol.
 * The PCM is a ramp where the right channel is the negated left, so a dropped or reordered
 * byte anywhere shows up as a broken sequence or swapped channels.
 */
public class HostAudioRelayTest {
    private static final int RATE = 44100;
    private static final byte[] HEADER = line("{\"ok\":true,\"message\":\"pcm_s16le;rate=44100;channels=2\"}");

    private ServerSocket server;
    private HostAudioRelay relay;
    private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
    private final List<String> states = Collections.synchronizedList(new ArrayList<>());

    /** One step of the fake host's script: bytes to send, released by the test. */
    private static final class Step {
        final byte[] data;
        final CountDownLatch go = new CountDownLatch(1);
        final CountDownLatch sent = new CountDownLatch(1);

        Step(byte[] data) {
            this.data = data;
        }
    }

    @Before
    public void setUp() throws Exception {
        server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
    }

    @After
    public void tearDown() throws Exception {
        if (relay != null) relay.stop();
        server.close();
    }

    private static byte[] line(String json) {
        return (json + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] ramp(int startFrame, int frames) {
        byte[] b = new byte[frames * 4];
        for (int i = 0; i < frames; i++) {
            int left = (startFrame + i) % 1000;
            int right = -left;
            b[i * 4] = (byte) left;
            b[i * 4 + 1] = (byte) (left >> 8);
            b[i * 4 + 2] = (byte) right;
            b[i * 4 + 3] = (byte) (right >> 8);
        }
        return b;
    }

    private static int sample(byte[] b, int i) {
        return (short) ((b[i + 1] << 8) | (b[i] & 0xFF));
    }

    private static byte[] concat(byte[] a, byte[] b, int bLength) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(a, 0, a.length);
        out.write(b, 0, bLength);
        return out.toByteArray();
    }

    /** Accepts one client, answers auth (when {@code expectAuth}) and the stream request, then plays the steps. */
    private void serve(boolean expectAuth, byte[] streamReply, Step... steps) {
        Thread t = new Thread(() -> {
            try (Socket s = server.accept()) {
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                OutputStream out = s.getOutputStream();
                if (expectAuth) {
                    requests.add(in.readLine());
                    out.write(line("{\"ok\":true,\"status\":{\"state\":\"playing\"},\"message\":\"authenticated\"}"));
                }
                requests.add(in.readLine());
                out.write(streamReply);
                out.flush();
                for (Step step : steps) {
                    step.go.await();
                    out.write(step.data);
                    out.flush();
                    step.sent.countDown();
                }
                // Hold the socket open until the relay goes away.
                in.readLine();
            } catch (Exception ignored) {
            }
        }, "fake-host");
        t.setDaemon(true);
        t.start();
    }

    private void startRelay(String token) {
        relay = new HostAudioRelay(RATE, 2, token, (receiving, detail) -> states.add(receiving + ":" + detail));
        relay.setEndpoints(Arrays.asList(" 127.0.0.1 ", ""), server.getLocalPort());
        relay.start();
    }

    private static void release(Step step) throws Exception {
        step.go.countDown();
        assertTrue("fake host should send its step", step.sent.await(5, TimeUnit.SECONDS));
        // Let the relay thread move the bytes from the socket into its buffer.
        Thread.sleep(250);
    }

    private void awaitState(String fragment) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            if (states.toString().contains(fragment)) return;
            Thread.sleep(20);
        }
        throw new AssertionError("expected a relay state containing '" + fragment + "' but saw " + states);
    }

    @Test
    public void authenticatesThenRequestsTheStreamFormat() throws Exception {
        serve(true, HEADER);
        startRelay("1234");
        awaitState("true:127.0.0.1");
        assertTrue(requests.get(0), requests.get(0).contains("\"cmd\":\"auth\"") && requests.get(0).contains("1234"));
        String req = requests.get(1);
        assertTrue(req, req.contains("\"cmd\":\"audio_stream\"") && req.contains("\"rate\":44100") && req.contains("\"channels\":2"));
        assertTrue(relay.isReceiving());
    }

    @Test
    public void playsBufferedAudioInOrderOncePrimed() throws Exception {
        byte[] first = ramp(0, RATE / 10);                 // 100 ms: below the jitter buffer's start level
        // The header and the first PCM bytes share a write that ends mid-sample.
        Step tail = new Step(Arrays.copyOfRange(first, 4097, first.length));
        Step more = new Step(ramp(RATE / 10, RATE / 5));   // +200 ms
        serve(false, concat(HEADER, first, 4097), tail, more);
        startRelay("");
        awaitState("true:127.0.0.1");
        release(tail);

        byte[] buf = new byte[4096];
        relay.mixInto(buf, 0, buf.length, 1f);
        assertEquals("nothing is played before the jitter buffer fills", 0, sample(buf, 0));
        assertEquals(0, sample(buf, 4092));

        release(more);
        int frame = 0;
        for (int round = 0; round < 3; round++) {
            Arrays.fill(buf, (byte) 0);
            relay.mixInto(buf, 0, buf.length, 1f);
            for (int i = 0; i < buf.length; i += 4, frame++) {
                assertEquals("left sample of frame " + frame, frame % 1000, sample(buf, i));
                assertEquals("right sample of frame " + frame, -(frame % 1000), sample(buf, i + 2));
            }
        }

        // Mixed onto existing audio with gain, clipped instead of wrapping around.
        Arrays.fill(buf, (byte) 0);
        for (int i = 0; i < 8; i += 2) {
            buf[i] = (byte) 0x10;
            buf[i + 1] = (byte) 0x7F;                      // 32528
        }
        relay.mixInto(buf, 0, 8, 0.5f);
        assertEquals(Math.min(32767, 32528 + Math.round((frame % 1000) * 0.5f)), sample(buf, 0));
        assertEquals(32528 + Math.round(-(frame % 1000) * 0.5f), sample(buf, 2));
        frame += 2;

        // An offset and a length that is not a whole number of frames stay frame aligned.
        byte[] off = new byte[64];
        relay.mixInto(off, 4, 10, 1f);
        assertEquals(frame % 1000, sample(off, 4));
        assertEquals(-(frame % 1000), sample(off, 6));
        assertEquals((frame + 1) % 1000, sample(off, 8));
        assertEquals("the partial third frame is left alone", 0, sample(off, 12));
    }

    @Test
    public void dropsStaleAudioAndRecoversFromUnderrun() throws Exception {
        int totalFrames = RATE * 3 / 2;                    // 1.5 s arrives at once: far over the latency cap
        Step burst = new Step(ramp(0, totalFrames));
        serve(false, HEADER, burst);
        startRelay("");
        awaitState("true:127.0.0.1");
        release(burst);

        byte[] buf = new byte[4096];
        relay.mixInto(buf, 0, buf.length, 1f);
        int left = sample(buf, 0);
        assertEquals("channels stay aligned after the drop", -left, sample(buf, 2));
        assertEquals((left + 1) % 1000, sample(buf, 4));
        int expectedStart = totalFrames - RATE * 160 / 1000;   // resumes ~160 ms behind live
        assertEquals(expectedStart % 1000, left);

        for (int i = 0; i < 10; i++) relay.mixInto(new byte[4096], 0, 4096, 1f);
        Arrays.fill(buf, (byte) 0);
        relay.mixInto(buf, 0, buf.length, 1f);
        assertEquals("silent after running dry", 0, sample(buf, 0));
        assertEquals(0, sample(buf, 2000));
    }

    @Test
    public void reportsHostsThatCannotRelayAudio() throws Exception {
        serve(false, line("{\"ok\":false,\"error\":\"audio capture unavailable (parec): not found\"}"));
        startRelay("");
        awaitState("audio capture unavailable");
        assertFalse(relay.isReceiving());
    }

    @Test
    public void reportsHostsWithoutTheAudioStreamCommand() throws Exception {
        // An older tntron build cannot parse the command at all.
        serve(false, line("{\"ok\":false,\"error\":\"invalid command JSON\"}"));
        startRelay("");
        awaitState("update tntron on the PC");
        assertFalse(relay.isReceiving());
    }
}
