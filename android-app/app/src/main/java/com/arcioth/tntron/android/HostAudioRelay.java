package com.arcioth.tntron.android;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Pulls what the PC is playing from the tntron host (the {@code audio_stream} command on the
 * Wi-Fi/USB TCP link) as raw s16le PCM and buffers it so it can be mixed into the stream audio.
 *
 * The network thread writes into a ring buffer; the audio thread drains it through
 * {@link #mixInto}. A small jitter buffer absorbs Wi-Fi hiccups, and anything beyond
 * {@link #MAX_LATENCY_MS} is dropped so the music cannot drift behind the picture.
 */
public final class HostAudioRelay {
    public interface StateListener {
        /** Called from the relay thread whenever the link state changes. */
        void onRelayState(boolean receiving, String detail);
    }

    private static final int PRIME_MS = 160;
    private static final int MAX_LATENCY_MS = 650;
    private static final int CONNECT_TIMEOUT_MS = 2500;
    private static final int READ_TIMEOUT_MS = 4000;
    private static final int RETRY_DELAY_MS = 3000;
    private static final int MAX_IDLE_MS = 20000;
    /** What the host answers to a command it cannot parse. */
    private static final String UNKNOWN_COMMAND_ERROR = "invalid command JSON";
    private static final String OUTDATED_HOST_MESSAGE = "update tntron on the PC to relay music";

    private final int sampleRate;
    private final int channels;
    private final int frameBytes;
    private final String authToken;
    private final StateListener listener;

    private final Object endpointLock = new Object();
    private List<String> hosts = new ArrayList<>();
    private int port = 26263;

    private final Object ringLock = new Object();
    private final byte[] ring;
    private int readPos = 0;
    private int available = 0;
    private boolean primed = false;
    private final int primeBytes;
    private final int maxLatencyBytes;

    private volatile boolean running = false;
    private volatile boolean receiving = false;
    private volatile Socket socket;
    private Thread thread;

    public HostAudioRelay(int sampleRate, int channels, String authToken, StateListener listener) {
        this.sampleRate = sampleRate;
        this.channels = channels;
        this.frameBytes = channels * 2;
        this.authToken = authToken == null ? "" : authToken.trim();
        this.listener = listener;
        int bytesPerSecond = sampleRate * frameBytes;
        this.ring = new byte[bytesPerSecond * 2];
        this.primeBytes = alignDown(bytesPerSecond * PRIME_MS / 1000);
        this.maxLatencyBytes = alignDown(bytesPerSecond * MAX_LATENCY_MS / 1000);
    }

    /** Where to reach the host. May be called (again) while running, e.g. once the LAN address is known. */
    public void setEndpoints(List<String> candidateHosts, int tcpPort) {
        synchronized (endpointLock) {
            hosts = new ArrayList<>();
            if (candidateHosts != null) {
                for (String h : candidateHosts) {
                    if (h != null && !h.trim().isEmpty()) hosts.add(h.trim());
                }
            }
            if (tcpPort > 0 && tcpPort <= 65535) port = tcpPort;
            endpointLock.notifyAll();
        }
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(this::run, "tntron-host-audio");
        thread.setDaemon(true);
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        closeQuiet(socket);
        Thread t = thread;
        thread = null;
        if (t != null) t.interrupt();
        synchronized (endpointLock) {
            endpointLock.notifyAll();
        }
        clearRing();
    }

    public boolean isReceiving() {
        return receiving;
    }

    /**
     * Adds buffered host audio onto {@code dst[offset, offset + length)} (interleaved s16le, same
     * format as the relay) with saturation. Leaves {@code dst} untouched while the jitter buffer
     * is refilling, so the caller's own audio simply continues without the music.
     */
    public void mixInto(byte[] dst, int offset, int length, float gain) {
        length = alignDown(length);
        if (length <= 0) return;
        synchronized (ringLock) {
            if (!primed) {
                if (available < primeBytes) return;
                primed = true;
            }
            if (available > maxLatencyBytes) {
                skip(alignDown(available - primeBytes));
            }
            int n = Math.min(length, alignDown(available));
            if (gain > 0.001f) {
                int rp = readPos;
                for (int i = 0; i < n; i += 2) {
                    int lo = ring[rp] & 0xFF;
                    int hi = ring[rp + 1 == ring.length ? 0 : rp + 1];
                    int music = Math.round(((hi << 8) | lo) * gain);
                    int di = offset + i;
                    int mixed = ((dst[di + 1] << 8) | (dst[di] & 0xFF)) + music;
                    if (mixed > Short.MAX_VALUE) mixed = Short.MAX_VALUE;
                    else if (mixed < Short.MIN_VALUE) mixed = Short.MIN_VALUE;
                    dst[di] = (byte) mixed;
                    dst[di + 1] = (byte) (mixed >> 8);
                    rp += 2;
                    if (rp >= ring.length) rp -= ring.length;
                }
            }
            skip(n);
            // Ran dry: wait for the jitter buffer to refill instead of stuttering sample by sample.
            if (n < length) primed = false;
        }
    }

    private int alignDown(int bytes) {
        return bytes - (bytes % frameBytes);
    }

    /** Caller holds {@link #ringLock}. */
    private void skip(int bytes) {
        if (bytes <= 0) return;
        readPos = (readPos + bytes) % ring.length;
        available -= bytes;
    }

    private void clearRing() {
        synchronized (ringLock) {
            readPos = 0;
            available = 0;
            primed = false;
        }
    }

    private void write(byte[] src, int length) {
        synchronized (ringLock) {
            if (length > ring.length) return;
            int overflow = available + length - ring.length;
            // Nobody is draining (stream paused or stalled): keep the newest audio.
            if (overflow > 0) skip(overflow + ((frameBytes - overflow % frameBytes) % frameBytes));
            int writePos = (readPos + available) % ring.length;
            int first = Math.min(length, ring.length - writePos);
            System.arraycopy(src, 0, ring, writePos, first);
            if (first < length) System.arraycopy(src, first, ring, 0, length - first);
            available += length;
        }
    }

    private void run() {
        while (running) {
            List<String> candidates;
            int tcpPort;
            synchronized (endpointLock) {
                candidates = new ArrayList<>(hosts);
                tcpPort = port;
                if (candidates.isEmpty()) {
                    notifyState(false, "waiting for the PC's LAN address");
                    try {
                        endpointLock.wait(2000);
                    } catch (InterruptedException e) {
                        return;
                    }
                    continue;
                }
            }

            String lastError = "host unreachable";
            for (String host : candidates) {
                if (!running) return;
                try {
                    session(host, tcpPort);
                    lastError = "host closed the audio relay";
                } catch (Exception e) {
                    lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                } finally {
                    receiving = false;
                    closeQuiet(socket);
                    socket = null;
                    clearRing();
                }
            }
            if (!running) return;
            notifyState(false, lastError);
            try {
                Thread.sleep(RETRY_DELAY_MS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void session(String host, int tcpPort) throws Exception {
        Socket s = new Socket();
        socket = s;
        s.connect(new InetSocketAddress(host, tcpPort), CONNECT_TIMEOUT_MS);
        s.setTcpNoDelay(true);
        s.setSoTimeout(READ_TIMEOUT_MS);
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();

        if (!authToken.isEmpty()) {
            JSONObject auth = new JSONObject();
            auth.put("cmd", "auth");
            auth.put("token", authToken);
            writeLine(out, auth.toString());
            expectOk(readLine(in), "pairing PIN rejected");
        }

        JSONObject req = new JSONObject();
        req.put("cmd", "audio_stream");
        req.put("rate", sampleRate);
        req.put("channels", channels);
        writeLine(out, req.toString());
        try {
            expectOk(readLine(in), "host cannot relay audio");
        } catch (IOException e) {
            // A tntron build from before the relay existed does not recognise the command.
            if (UNKNOWN_COMMAND_ERROR.equals(e.getMessage())) throw new IOException(OUTDATED_HOST_MESSAGE);
            throw e;
        }

        receiving = true;
        notifyState(true, host + ":" + tcpPort);

        byte[] buf = new byte[4096];
        int carry = 0;
        int idleMs = 0;
        while (running) {
            int n;
            try {
                n = in.read(buf, carry, buf.length - carry);
            } catch (SocketTimeoutException quiet) {
                // An idle sink may send nothing for a while; only a long silence means a dead link.
                idleMs += READ_TIMEOUT_MS;
                if (idleMs >= MAX_IDLE_MS) throw new IOException("no audio from host");
                continue;
            }
            idleMs = 0;
            if (n < 0) throw new EOFException("host closed the audio relay");
            // Only whole sample frames go into the ring so the channels can never swap.
            int total = carry + n;
            int whole = alignDown(total);
            if (whole > 0) write(buf, whole);
            carry = total - whole;
            if (carry > 0) System.arraycopy(buf, whole, buf, 0, carry);
        }
    }

    private static void expectOk(String line, String fallbackError) throws IOException {
        try {
            JSONObject resp = new JSONObject(line);
            if (resp.optBoolean("ok", false)) return;
            throw new IOException(resp.optString("error", fallbackError));
        } catch (org.json.JSONException e) {
            throw new IOException(OUTDATED_HOST_MESSAGE);
        }
    }

    private static void writeLine(OutputStream out, String line) throws IOException {
        out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /** Reads one line byte by byte so no PCM that follows the header is swallowed by a buffer. */
    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream(256);
        while (true) {
            int b = in.read();
            if (b < 0) throw new EOFException("host closed the connection");
            if (b == '\n') break;
            line.write(b);
            if (line.size() > 1 << 20) throw new IOException("unexpected reply from host");
        }
        return new String(line.toByteArray(), StandardCharsets.UTF_8);
    }

    private void notifyState(boolean isReceiving, String detail) {
        if (listener != null) listener.onRelayState(isReceiving, detail);
    }

    private static void closeQuiet(Socket s) {
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }
}
