package com.arcioth.tntron.remote;

/**
 * Holds up to two seconds of interleaved s16le sound between the thread that delivers it and the
 * one that mixes it into the stream. A little is collected first so hiccups cannot be heard, and
 * what gets too old is dropped so the music cannot drift behind the picture.
 */
final class PcmRing {
    private final Object lock = new Object();
    private final byte[] ring;
    private final int bytesPerSecond;
    private final int frameBytes;
    private int primeBytes;
    private int maxBytes;
    private int readPos = 0;
    private int available = 0;
    private boolean primed = false;

    PcmRing(int sampleRate, int channels, int primeMs, int maxMs) {
        frameBytes = channels * 2;
        bytesPerSecond = sampleRate * frameBytes;
        ring = new byte[bytesPerSecond * 2];
        setDelay(primeMs, maxMs);
    }

    /** How much is collected before the first sound, and how much may wait at most. */
    void setDelay(int primeMs, int maxMs) {
        synchronized (lock) {
            primeBytes = alignDown((int) ((long) bytesPerSecond * primeMs / 1000));
            maxBytes = Math.min(ring.length, alignDown((int) ((long) bytesPerSecond * maxMs / 1000)));
        }
    }

    /**
     * Adds buffered sound onto {@code dst[offset, offset + length)} with saturation. Leaves
     * {@code dst} untouched while the buffer is refilling, so the caller's own audio simply
     * continues without the music.
     */
    void mixInto(byte[] dst, int offset, int length, float gain) {
        length = alignDown(length);
        if (length <= 0) return;
        synchronized (lock) {
            if (!primed) {
                if (available < primeBytes) return;
                primed = true;
            }
            if (available > maxBytes) {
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
            // Ran dry: wait for the buffer to refill instead of stuttering sample by sample.
            if (n < length) primed = false;
        }
    }

    void write(byte[] src, int length) {
        synchronized (lock) {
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

    void clear() {
        synchronized (lock) {
            readPos = 0;
            available = 0;
            primed = false;
        }
    }

    private int alignDown(int bytes) {
        return bytes - (bytes % frameBytes);
    }

    /** Caller holds {@link #lock}. */
    private void skip(int bytes) {
        if (bytes <= 0) return;
        readPos = (readPos + bytes) % ring.length;
        available -= bytes;
    }
}
