package com.arcioth.tntron.remote;

/** Music that is mixed into the sound of a stream, wherever it comes from. */
public interface StreamMusic {
    void start();

    void stop();

    /** Adds what is waiting onto {@code dst[offset, offset + length)}, interleaved s16le in the stream's format. */
    void mixInto(byte[] dst, int offset, int length, float gain);
}
