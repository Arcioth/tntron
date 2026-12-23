package com.arcioth.tntron.remote;

/** What this phone plays itself, brought to the stream's sample rate and held back until it is heard. */
public final class PhoneMusic implements StreamMusic {
    private static final PhoneMusic INSTANCE = new PhoneMusic();

    public static PhoneMusic get() {
        return INSTANCE;
    }

    private final PcmRing ring = new PcmRing(StreamConfig.AUDIO_SAMPLE_RATE, StreamConfig.AUDIO_CHANNELS, 400, 1200);
    private volatile boolean running = false;

    // Touched by the player's sound thread only.
    private byte[] out = new byte[0];
    private double at = 0;
    private short lastLeft = 0;
    private short lastRight = 0;

    @Override
    public void start() {
        ring.clear();
        running = true;
    }

    @Override
    public void stop() {
        running = false;
        ring.clear();
    }

    @Override
    public void mixInto(byte[] dst, int offset, int length, float gain) {
        ring.mixInto(dst, offset, length, gain);
    }

    /**
     * Takes {@code frames} stereo frames at {@code rate}. The player works {@code aheadMs} ahead of
     * what is heard, so the stream waits that long as well.
     */
    public void write(short[] pcm, int frames, int rate, int aheadMs) {
        if (!running || frames <= 0 || rate <= 0) return;
        int wait = Math.max(120, Math.min(1000, aheadMs));
        ring.setDelay(wait, wait + 700);

        double step = rate / (double) StreamConfig.AUDIO_SAMPLE_RATE;
        int most = (int) Math.ceil(frames / step) + 2;
        if (out.length < most * 4) out = new byte[most * 4];
        int n = 0;
        // `at` counts from the frame before this block, which is kept from the last call.
        while (at < frames) {
            int i = (int) at;
            double f = at - i;
            int l0 = i == 0 ? lastLeft : pcm[(i - 1) * 2];
            int r0 = i == 0 ? lastRight : pcm[(i - 1) * 2 + 1];
            int l = (int) Math.round(l0 + (pcm[i * 2] - l0) * f);
            int r = (int) Math.round(r0 + (pcm[i * 2 + 1] - r0) * f);
            out[n++] = (byte) l;
            out[n++] = (byte) (l >> 8);
            out[n++] = (byte) r;
            out[n++] = (byte) (r >> 8);
            at += step;
        }
        at -= frames;
        lastLeft = pcm[(frames - 1) * 2];
        lastRight = pcm[(frames - 1) * 2 + 1];
        ring.write(out, n);
    }
}
