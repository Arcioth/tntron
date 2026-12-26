package com.arcioth.tntron.remote;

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
 * The network thread writes into a {@link PcmRing}; the audio thread drains it through
 * {@link #mixInto}. A small jitter buffer absorbs Wi-Fi hiccups, and anything beyond
 * {@link #MAX_LATENCY_MS} is dropped so the music cannot drift behind the picture.
 */
public final class HostAudioRelay implements StreamMusic {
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

    private final PcmRing ring;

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
        this.ring = new PcmRing(sampleRate, channels, PRIME_MS, MAX_LATENCY_MS);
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

    @Override
    public synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(this::run, "tntron-host-audio");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public synchronized void stop() {
        running = false;
        closeQuiet(socket);
        Thread t = thread;
        thread = null;
        if (t != null) t.interrupt();
        synchronized (endpointLock) {
            endpointLock.notifyAll();
        }
        ring.clear();
    }

    public boolean isReceiving() {
        return receiving;
    }

    /** See {@link PcmRing#mixInto}. */
    @Override
    public void mixInto(byte[] dst, int offset, int length, float gain) {
        ring.mixInto(dst, offset, length, gain);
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
                    ring.clear();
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
            expectOk(readLine(in), "the PC does not know this phone");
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
            int whole = total - total % frameBytes;
            if (whole > 0) ring.write(buf, whole);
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
