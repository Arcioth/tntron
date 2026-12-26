package com.arcioth.tntron.stream

import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.ContextCompat
import com.arcioth.tntron.Hub
import com.arcioth.tntron.core.*
import com.arcioth.tntron.remote.LinkHub
import com.arcioth.tntron.remote.OverlayState
import com.arcioth.tntron.remote.PhoneMusic
import com.arcioth.tntron.remote.StreamConfig
import com.arcioth.tntron.remote.StreamService
import com.arcioth.tntron.ui.StreamState
import com.arcioth.tntron.ui.paletteFor

/** The phone's screen on YouTube Live or an own server, with what tntron plays on top of it. */
class Streaming(private val hub: Hub) {
    private val main = Handler(Looper.getMainLooper())
    private val config by lazy { StreamConfig.load(hub.store.secrets) }
    val running: Boolean get() = StreamService.isActive()

    fun start() {
        val c = config
        hub.state.stream = StreamState(youtube = c.isYoutube, key = if (c.isYoutube) c.youtubeKey else c.streamKey, server = c.serverUrl, height = c.resolution, fps60 = c.fps == 60, portrait = c.portrait, bitrate = c.bitrateKbps,
            hostMusic = c.hostMusic, musicVolume = c.hostMusicVolume, deviceAudio = c.deviceAudio, card = c.overlayNowPlaying, lyrics = c.overlayLyrics, spectrum = c.overlayVisualizer, glow = c.overlayReactive, top = c.overlayTop)
        StreamService.setStatusListener(::status)
        status(StreamService.getStatus())
    }

    fun change(s: StreamState) {
        val old = hub.state.stream; val c = config
        // Both places keep their own key.
        if (s.youtube == old.youtube) { if (s.youtube) c.youtubeKey = s.key.trim() else c.streamKey = s.key.trim() }
        c.destination = if (s.youtube) StreamConfig.DEST_YOUTUBE else StreamConfig.DEST_CUSTOM
        c.serverUrl = s.server.trim(); c.resolution = s.height; c.fps = if (s.fps60) 60 else 30; c.portrait = s.portrait; c.bitrateKbps = s.bitrate
        c.hostMusic = s.hostMusic; c.hostMusicVolume = s.musicVolume; c.deviceAudio = s.deviceAudio
        c.overlayNowPlaying = s.card; c.overlayLyrics = s.lyrics; c.overlayVisualizer = s.spectrum; c.overlayReactive = s.glow; c.overlayTop = s.top
        c.save(hub.store.secrets)
        hub.state.stream = s.copy(key = if (s.youtube == old.youtube) s.key else if (s.youtube) c.youtubeKey else c.streamKey)
        LinkHub.get().setOverlayOptions(c.overlayOptions()); LinkHub.get().setHostMusicVolumePercent(s.musicVolume)
    }

    /** Why it cannot start like this, or null. */
    fun problem(): String? = config.validationError()
    /** The phone's own sound and the microphone need to be allowed first. */
    val records: Boolean get() = config.deviceAudio != StreamConfig.DEVICE_AUDIO_OFF

    /** The person agreed to show the screen. */
    fun go(code: Int, data: Intent) {
        // The music goes into the stream directly; recording it from the speaker as well would double it.
        if (config.usesInternalAudio()) hub.player.recordable(false)
        ContextCompat.startForegroundService(hub.app, Intent(hub.app, StreamService::class.java).setAction(StreamService.ACTION_START).putExtra(StreamService.EXTRA_RESULT_CODE, code).putExtra(StreamService.EXTRA_RESULT_DATA, data))
    }

    fun stop() = StreamService.requestStop(hub.app)

    private var was = false
    private fun status(s: StreamService.Status) {
        val state = when (s.state) { StreamService.State.IDLE, null -> "off"; StreamService.State.FAILED -> "failed"; StreamService.State.LIVE -> "live"; StreamService.State.RECONNECTING -> "reconnecting"; else -> "connecting" }
        hub.state.stream = hub.state.stream.copy(state = state, message = s.message, music = if (hub.state.device == Device.PC) s.music else "", kbps = s.bitrateKbps, fps = s.fps)
        if (running == was) return
        was = running; hub.listen()
        if (was) {
            hub.player.ear.copy = { pcm, frames, rate -> PhoneMusic.get().write(pcm, frames, rate, hub.player.ear.aheadMs()) }
            main.post(draw)
        } else {
            hub.player.ear.copy = null; hub.player.recordable(true); LinkHub.get().showPhone(null)
            if (!hub.visible) hub.pc.rest()
        }
    }

    /** Tells the picture on top of the stream what this phone plays, 16 times a second. */
    private val draw = object : Runnable {
        override fun run() {
            if (!was) return
            LinkHub.get().showPhone(if (hub.state.device == Device.PC) null else phone())
            main.postDelayed(this, 60)
        }
    }

    private fun phone(): OverlayState {
        val n = hub.state.phone; val s = n.song ?: return OverlayState.EMPTY
        val at = n.position(hub.state.clock()); val f = if (n.playing) hub.player.ear.now() else null
        val c = hub.art.ready(s, true) ?: hub.art.ready(s, false)
        val p = paletteFor(hub.state, "plain", c?.tint, true)
        val l = n.lyrics?.takeIf { it.synced }; val i = l?.at(at) ?: -1; val line = l?.lines?.getOrNull(i)
        return OverlayState.ofPhone(n.playing, s.title, listOf(s.artist, s.album).filter { it.isNotEmpty() }.joinToString(" \u00B7 "), line?.text ?: "", line?.translated ?: "", l?.lines?.drop(i + 1)?.firstOrNull { it.text.isNotEmpty() }?.text ?: "",
            f?.bands ?: FloatArray(16), f?.beat ?: 0f, at / 1000.0, n.lengthMs / 1000.0, n.sound.speed.toDouble(), p.accent, p.text, p.muted, p.key, c?.art?.asAndroidBitmap())
    }
}
