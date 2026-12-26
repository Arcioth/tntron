package com.arcioth.tntron.ext

/**
 * The PC's Lua engine, built for phones (crates/tntron-android). Questions and answers are JSON. One thread at a
 * time may talk to an engine.
 */
internal object Engine {
    /** False in a build that was made without it. */
    val here: Boolean = try { System.loadLibrary("tntron_phone"); true } catch (e: UnsatisfiedLinkError) { false }

    @JvmStatic external fun open(dir: ByteArray): Long
    @JvmStatic external fun call(engine: Long, question: ByteArray): ByteArray?
    @JvmStatic external fun close(engine: Long)
}
