package com.arcioth.tntron.remote;

import androidx.annotation.NonNull;

import com.pedro.common.TimeUtils;
import com.pedro.encoder.Frame;
import com.pedro.encoder.input.audio.GetMicrophoneData;
import com.pedro.encoder.input.sources.audio.AudioSource;

/**
 * RootEncoder audio source that adds tntron's music, the PC's ({@link HostAudioRelay}) and this
 * phone's own ({@link PhoneMusic}), on top of an optional device source (microphone, internal audio, or both).
 *
 * With a device source, its capture thread paces the stream and the music is mixed into each
 * captured frame. Without one, a small pacer thread produces the frames itself, so the stream
 * always carries a continuous audio track even when only the music (or nothing) is selected.
 */
public final class TntronAudioSource extends AudioSource implements GetMicrophoneData {
    /** Bytes per generated frame; must stay within the encoder's max input size (8192). */
    private static final int PACER_FRAME_BYTES = 4096;

    private final AudioSource deviceSource;
    private final StreamMusic[] music;

    private volatile GetMicrophoneData sink;
    private volatile boolean running = false;
    private Thread pacer;

    /**
     * @param deviceSource microphone / internal / mix source to capture from, or null for none
     * @param music        what is mixed in; none to leave the music out of the stream
     */
    public TntronAudioSource(AudioSource deviceSource, StreamMusic... music) {
        this.deviceSource = deviceSource;
        this.music = music;
    }

    private void addMusic(byte[] pcm, int offset, int length) {
        float gain = LinkHub.get().getHostMusicGain();
        for (StreamMusic m : music) m.mixInto(pcm, offset, length, gain);
    }

    @Override
    protected boolean create(int sampleRate, boolean isStereo, boolean echoCanceler, boolean noiseSuppressor) {
        if (deviceSource != null) {
            return deviceSource.init(sampleRate, isStereo, echoCanceler, noiseSuppressor);
        }
        return true;
    }

    @Override
    public void start(@NonNull GetMicrophoneData getMicrophoneData) {
        sink = getMicrophoneData;
        if (running) return;
        running = true;
        try {
            if (deviceSource != null) {
                deviceSource.start(this);
            } else {
                startPacer();
            }
        } catch (RuntimeException e) {
            running = false;
            sink = null;
            throw e;
        }
        for (StreamMusic m : music) m.start();
    }

    @Override
    public void stop() {
        running = false;
        sink = null;
        for (StreamMusic m : music) m.stop();
        if (deviceSource != null) deviceSource.stop();
        Thread t = pacer;
        pacer = null;
        if (t != null) t.interrupt();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public void release() {
        if (deviceSource != null) deviceSource.release();
    }

    /** Frames captured by the device source arrive here; the music is added before encoding. */
    @Override
    public void inputPCMData(@NonNull Frame frame) {
        GetMicrophoneData out = sink;
        if (out == null) return;
        addMusic(frame.getBuffer(), frame.getOffset(), frame.getSize());
        out.inputPCMData(frame);
    }

    private void startPacer() {
        final int bytesPerSecond = getSampleRate() * (isStereo() ? 2 : 1) * 2;
        final long frameNanos = PACER_FRAME_BYTES * 1_000_000_000L / Math.max(1, bytesPerSecond);
        pacer = new Thread(() -> {
            long next = System.nanoTime();
            while (running) {
                GetMicrophoneData out = sink;
                if (out != null) {
                    // The encoder queues frames, so each one needs its own buffer.
                    byte[] pcm = new byte[PACER_FRAME_BYTES];
                    addMusic(pcm, 0, pcm.length);
                    out.inputPCMData(new Frame(pcm, 0, pcm.length, TimeUtils.getCurrentTimeMicro()));
                }
                next += frameNanos;
                long wait = next - System.nanoTime();
                if (wait < -250_000_000L) {
                    // Fell far behind (process was frozen): resync instead of bursting frames.
                    next = System.nanoTime();
                } else if (wait > 0) {
                    try {
                        Thread.sleep(wait / 1_000_000L, (int) (wait % 1_000_000L));
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        }, "tntron-audio-pacer");
        pacer.setDaemon(true);
        pacer.start();
    }
}
