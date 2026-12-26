package com.arcioth.tntron.player

import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import com.arcioth.tntron.core.Beat
import com.arcioth.tntron.core.Dsp
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Runs the sound filters over everything that plays and listens for the beat. Works on the player's sound thread. */
class Ear : BaseAudioProcessor() {
    val beat = Beat()
    /** The filters to use, as the PC writes them. */
    @Volatile var filters = ""
    /** Gets a copy of what is heard in the end, for the stream: 16-bit stereo, how many frames, and their rate. */
    @Volatile var copy: ((ShortArray, Int, Int) -> Unit)? = null
    /** Turned off while nothing on the screen moves, to save power. */
    @Volatile var listening = true

    private var dsp = Dsp(48_000)
    private var rate = 48_000
    private var channels = 2
    private var samples = FloatArray(0)
    private var shorts = ShortArray(0)
    /** When the next samples are heard, in the player's own time. */
    private var nextUs = 0L

    @Volatile private var heardUs = C.TIME_UNSET
    @Volatile private var heardAt = 0L
    @Volatile private var speed = 1f

    override fun onConfigure(format: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (format.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(format)
        // One and two channels are worked on; anything else passes through.
        return if (format.channelCount <= 2) AudioProcessor.AudioFormat(format.sampleRate, 2, C.ENCODING_PCM_16BIT) else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun onFlush() {
        if (rate != inputAudioFormat.sampleRate && inputAudioFormat.sampleRate > 0) { rate = inputAudioFormat.sampleRate; dsp = Dsp(rate) }
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        dsp.reset(); beat.start(rate, 2); heardUs = C.TIME_UNSET
    }

    override fun queueInput(input: ByteBuffer) {
        val n = input.remaining() / 2 / channels
        if (n == 0) return
        if (samples.size < n * 2) { samples = FloatArray(n * 2); shorts = ShortArray(n * 2) }
        val s = input.order(ByteOrder.nativeOrder()).asShortBuffer(); val b = samples
        if (channels == 2) for (i in 0 until n * 2) b[i] = s.get(i) / 32768f else for (i in 0 until n) { val v = s.get(i) / 32768f; b[i * 2] = v; b[i * 2 + 1] = v }
        input.position(input.position() + n * channels * 2)
        dsp.set(filters)
        if (!dsp.idle) dsp.run(b, n)
        if (listening) beat.feed(nextUs, n) { (b[it * 2] + b[it * 2 + 1]) / 2 }
        nextUs += n * 1_000_000L / rate
        val out = replaceOutputBuffer(n * 4); val o = shorts
        for (i in 0 until n * 2) o[i] = (b[i] * 32767f).coerceIn(-32768f, 32767f).toInt().toShort()
        out.asShortBuffer().put(o, 0, n * 2); out.position(0).limit(n * 4)
    }

    /** What is heard right now. */
    fun now(): Beat.Frame? {
        val at = heardUs; if (at == C.TIME_UNSET) return null
        return beat.at(at + ((System.nanoTime() - heardAt) / 1000 * speed).toLong().coerceAtMost(300_000))
    }

    fun speed(v: Float) { speed = v }

    /** How far the filters work ahead of what is heard. */
    fun aheadMs(): Int { val at = heardUs; return if (at == C.TIME_UNSET) 400 else ((nextUs - at - (System.nanoTime() - heardAt) / 1000 * speed) / 1000).toInt().coerceIn(0, 2000) }

    /** Filters first, then speed and pitch, then the copy for the stream: it has to sound like the phone does. */
    inner class Chain : AudioProcessorChain {
        private val sonic = SonicAudioProcessor()
        private val tee = TeeAudioProcessor(object : TeeAudioProcessor.AudioBufferSink {
            private var rate = 48_000; private var channels = 2; private var pcm = ShortArray(0)
            override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) { rate = sampleRateHz; channels = if (encoding == C.ENCODING_PCM_16BIT) channelCount else 0 }
            override fun handleBuffer(buffer: ByteBuffer) {
                val to = copy ?: return; if (channels < 2) return
                val s = buffer.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer(); val n = s.remaining() / channels
                if (pcm.size < n * 2) pcm = ShortArray(n * 2)
                for (i in 0 until n) { pcm[i * 2] = s.get(i * channels); pcm[i * 2 + 1] = s.get(i * channels + 1) }
                to(pcm, n, rate)
            }
        })
        override fun getAudioProcessors(): Array<AudioProcessor> = arrayOf(this@Ear, sonic, tee)
        override fun applyPlaybackParameters(p: PlaybackParameters): PlaybackParameters { sonic.setSpeed(p.speed); sonic.setPitch(p.pitch); return p }
        override fun applySkipSilenceEnabled(on: Boolean) = false
        override fun getMediaDuration(playoutDuration: Long): Long = if (sonic.isActive) sonic.getMediaDuration(playoutDuration) else playoutDuration
        override fun getSkippedOutputFrameCount() = 0L
    }

    /** Tells the ear when each piece of sound is heard, which the filters themselves are never told. */
    inner class Clocked(sink: AudioSink) : ForwardingAudioSink(sink) {
        private var last: ByteBuffer? = null
        private var lastUs = 0L
        override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
            if (buffer !== last || presentationTimeUs != lastUs) { last = buffer; lastUs = presentationTimeUs; nextUs = presentationTimeUs }
            return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }
        override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
            val p = super.getCurrentPositionUs(sourceEnded)
            if (p != AudioSink.CURRENT_POSITION_NOT_SET) { heardUs = p; heardAt = System.nanoTime() }
            return p
        }
        override fun flush() { last = null; super.flush() }
    }
}
