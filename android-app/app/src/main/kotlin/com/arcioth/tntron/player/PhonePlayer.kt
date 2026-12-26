package com.arcioth.tntron.player

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import com.arcioth.tntron.Hub
import com.arcioth.tntron.core.*
import com.arcioth.tntron.data.ArtProvider
import kotlin.math.pow
import kotlin.math.roundToInt

/** Plays music on the phone and keeps the screens informed. There is one of these; everything runs on the main thread. */
class PhonePlayer(private val context: Context, private val hub: Hub) : Player.Listener {
    private val now = hub.state.phone
    private val clock get() = hub.state.clock()
    private val main = Handler(Looper.getMainLooper())
    val ear = Ear()

    val exo: ExoPlayer = ExoPlayer.Builder(context, object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
            ear.Clocked(DefaultAudioSink.Builder(context).setAudioProcessorChain(ear.Chain()).build())
    })
        .setMediaSourceFactory(DefaultMediaSourceFactory(ResolvingDataSource.Factory(InParts.Factory(DefaultDataSource.Factory(context, DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(12_000).setReadTimeoutMs(15_000)), hub.places::dead), hub.places)).setLoadErrorHandlingPolicy(Places.Patience()))
        .setAudioAttributes(sounds(true), true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setDeviceVolumeControlEnabled(true)
        .build()

    /** Which place in the player's own list each line of the shown queue stands for. */
    private var shown = IntArray(0)
    private var loop: PlayerMessage? = null
    private var failures = 0

    init {
        exo.addListener(this)
        volumeChanged()
        main.post(object : Runnable { override fun run() { tick(); main.postDelayed(this, 1000) } })
    }

    val song: Song? get() = exo.currentMediaItem?.let(::songOf)

    /** Whether other apps, and the stream's recording of other apps, may record the music. */
    fun recordable(on: Boolean) { val a = sounds(on); if (exo.audioAttributes != a) exo.setAudioAttributes(a, true) }

    // ------------------------------------------------------------ what can be asked for

    fun play(songs: List<Song>, at: Int, shuffle: Boolean = exo.shuffleModeEnabled, fromMs: Long = -1, start: Boolean = true) {
        if (songs.isEmpty()) return
        val first = at.coerceIn(songs.indices)
        clearLoop(); failures = 0
        exo.shuffleModeEnabled = shuffle
        exo.setMediaItems(songs.map { item(context, it) }, first, if (fromMs >= 0) fromMs else hub.placeIn(songs[first]))
        if (shuffle) exo.setShuffleOrder(Mixed(Order.mixed(songs.size, first)))
        exo.playWhenReady = start
        if (start) { exo.prepare(); hub.wakeService() }
    }

    fun toggle() { if (exo.isPlaying || exo.playWhenReady && exo.playbackState == Player.STATE_BUFFERING) exo.pause() else resume() }

    fun resume() {
        if (exo.mediaItemCount == 0) { val all = hub.state.songs; if (all.isNotEmpty()) play(all, all.indices.random(), true) else hub.toast("There is no music to play yet"); return }
        if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
        if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(exo.currentMediaItemIndex, 0)
        exo.play(); hub.wakeService()
    }

    fun next() { if (exo.hasNextMediaItem()) exo.seekToNextMediaItem() else if (exo.mediaItemCount > 0) { exo.seekTo(shown.firstOrNull() ?: 0, 0) }; ready() }

    /** Back to the start of the song first, to the song before it when it has only just begun. */
    fun prev() { if (exo.currentPosition > 3500 || !exo.hasPreviousMediaItem()) exo.seekTo(0) else exo.seekToPreviousMediaItem(); ready() }

    fun seek(ms: Long) { if (exo.isCurrentMediaItemSeekable) exo.seekTo(ms.coerceIn(0, now.lengthMs.coerceAtLeast(0))); ready(); place() }

    private fun ready() { if (exo.playbackState == Player.STATE_IDLE && exo.mediaItemCount > 0) exo.prepare() }

    fun shuffle() { exo.shuffleModeEnabled = !exo.shuffleModeEnabled }

    fun repeat(to: Repeat = now.repeat.next()) { exo.repeatMode = when (to) { Repeat.OFF -> Player.REPEAT_MODE_OFF; Repeat.ALL -> Player.REPEAT_MODE_ALL; Repeat.ONE -> Player.REPEAT_MODE_ONE } }

    fun playNext(s: Song) { if (exo.mediaItemCount == 0) play(listOf(s), 0) else exo.addMediaItem(exo.currentMediaItemIndex + 1, item(context, s)) }
    fun enqueue(s: Song) { if (exo.mediaItemCount == 0) play(listOf(s), 0) else exo.addMediaItem(item(context, s)) }
    /** Behind a line of the shown list. */
    fun playAfter(line: Int, s: Song) { val i = shown.getOrNull(line); if (i == null) enqueue(s) else exo.addMediaItem(i + 1, item(context, s)) }
    /** Takes out the [n] songs that would come next. */
    fun removeNext(n: Int) { val at = now.queueAt + 1; for (i in shown.toList().drop(at).take(n).sortedDescending()) exo.removeMediaItem(i) }
    /** Songs that do not exist any more. */
    fun forget(ids: Set<String>) { for (i in exo.mediaItemCount - 1 downTo 0) if (exo.getMediaItemAt(i).mediaId in ids) exo.removeMediaItem(i) }
    fun playAt(line: Int) { shown.getOrNull(line)?.let { exo.seekTo(it, 0); resume() } }
    fun removeAt(line: Int) { shown.getOrNull(line)?.let { exo.removeMediaItem(it) } }

    fun volume(v: Int) { val d = exo.deviceInfo; exo.setDeviceVolume(d.minVolume + (v / 100f * (d.maxVolume - d.minVolume)).roundToInt(), 0); if (v > 0 && exo.isDeviceMuted) exo.setDeviceMuted(false, 0) }
    fun mute() = exo.setDeviceMuted(!exo.isDeviceMuted, 0)

    fun sound(s: Sound) {
        val place = now.position(clock)
        now.sound = s
        ear.filters = Dsp.line(s, hub.extFilters())
        ear.speed(s.speed)
        val shift = Dsp(48_000).apply { set(ear.filters) }.pitch
        exo.playbackParameters = PlaybackParameters(s.speed, (if (s.linkPitch) s.speed else 2f.pow(s.pitch / 12)) * shift)
        now.atMs = place; now.stamp = clock
    }

    // ------------------------------------------------------------ sleep, A-B

    private val asleep = Runnable { fade(20) }

    /** Minutes, 0 to switch it off, -1 for the end of the song. */
    fun sleep(minutes: Int) {
        main.removeCallbacks(asleep); exo.volume = 1f
        exo.pauseAtEndOfMediaItems = minutes < 0
        now.sleepUntil = when { minutes == 0 -> 0; minutes < 0 -> clock + ((now.lengthMs - now.position(clock)) / now.sound.speed).toLong(); else -> clock + minutes * 60_000L }
        if (minutes > 0) main.postDelayed(asleep, (minutes * 60_000L - 10_000).coerceAtLeast(0))
    }

    /** Gets quieter over ten seconds, then stops. */
    private fun fade(left: Int) {
        if (now.sleepUntil == 0L) return
        if (left > 0) { exo.volume = left / 20f; main.postDelayed({ fade(left - 1) }, 500); return }
        exo.pause(); exo.volume = 1f; now.sleepUntil = 0
    }

    /** First press sets A, the second one B, the third one ends it. */
    fun loopMark() {
        val at = now.position(clock)
        if (now.loopA < 0) { now.loopA = at; return }
        if (now.loopB >= 0) { clearLoop(); return }
        if (at < now.loopA + 500) { now.loopA = at; return }
        now.loopB = at
        loop = exo.createMessage { _, _ -> if (now.loopB >= 0) exo.seekTo(now.loopA) }.setLooper(Looper.getMainLooper()).setPosition(at).setDeleteAfterDelivery(false).send()
        exo.seekTo(now.loopA)
    }

    private fun clearLoop() { loop?.cancel(); loop = null; now.loopA = -1; now.loopB = -1 }

    // ------------------------------------------------------------ what the player reports

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) queue()
        if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_PLAYBACK_PARAMETERS_CHANGED, Player.EVENT_TIMELINE_CHANGED)) place()
        now.shuffle = exo.shuffleModeEnabled
        now.repeat = when (exo.repeatMode) { Player.REPEAT_MODE_ALL -> Repeat.ALL; Player.REPEAT_MODE_ONE -> Repeat.ONE; else -> Repeat.OFF }
        if (exo.playbackState == Player.STATE_READY && exo.playerError == null) { failures = 0; now.error = "" }
        hub.phoneChanged(events.contains(Player.EVENT_IS_PLAYING_CHANGED))
    }

    override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
        clearLoop()
        val s = item?.let(::songOf)
        if (s?.id != now.song?.id) { now.song = s; now.lyrics = null; now.bpm = 0; ear.beat.forget(); hub.songChanged(s) }
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) hub.songAgain()
        place()
    }

    override fun onShuffleModeEnabledChanged(on: Boolean) { if (on && exo.mediaItemCount > 1) exo.setShuffleOrder(Mixed(Order.mixed(exo.mediaItemCount, exo.currentMediaItemIndex))) }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) { exo.pauseAtEndOfMediaItems = false; now.sleepUntil = 0; if (exo.hasNextMediaItem()) exo.seekToNextMediaItem() }
        // Pressing play while it fades out means: do not sleep.
        if (playWhenReady && now.sleepUntil in 1..clock) sleep(0)
    }

    override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) = volumeChanged()
    private fun volumeChanged() { val d = exo.deviceInfo; now.muted = exo.isDeviceMuted; now.volume = if (d.maxVolume > d.minVolume) ((exo.deviceVolume - d.minVolume) * 100f / (d.maxVolume - d.minVolume)).roundToInt() else 100 }

    override fun onTracksChanged(tracks: Tracks) {
        for (g in tracks.groups) for (i in 0 until g.length) {
            val m = g.getTrackFormat(i).metadata ?: continue
            for (k in 0 until m.length()) {
                val l = when (val e = m.get(k)) {
                    is BinaryFrame -> Tagged.words(e.id, e.data)
                    is TextInformationFrame -> if (e.id == "USLT") Lrc.parse(e.values.joinToString("\n"), "the file") else null
                    is VorbisComment -> if (e.key.uppercase() in WORDS) Lrc.parse(e.value, "the file") else null
                    else -> null
                } ?: continue
                hub.wordsInFile(l)
            }
        }
    }

    /** Which song from the web was picked up again, and when. */
    private var again = "" to -60_000L

    override fun onPlayerError(e: PlaybackException) {
        val s = song; val no = Places.refusal(e)
        // A live stream that was paused for long goes on with what is live now.
        if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) { exo.seekToDefaultPosition(); exo.prepare(); return }
        // Between two networks the connection breaks. Once the buffer is used up, a second try usually finds the new one.
        if (s != null && s.source != Source.PHONE && e.errorCode in 2000..3999 && no?.final != true && (again.first != s.id || clock - again.second > 60_000)) {
            again = s.id to clock; hub.places.forget(s.id); exo.prepare(); return
        }
        now.error = no?.message ?: when (e.errorCode) {
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "The file is not there any more"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "No connection to where this song comes from"
            else -> "This phone cannot play this kind of file"
        }
        hub.toast(if (s == null) now.error else "${s.title}: ${now.error}")
        // One bad file does not end the evening, a row of them does.
        if (++failures < 4 && exo.hasNextMediaItem()) { exo.seekToNextMediaItem(); exo.prepare(); exo.play() } else exo.pause()
    }

    private fun place() {
        now.playing = exo.isPlaying
        now.lengthMs = exo.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: song?.durationMs ?: 0
        now.atMs = exo.currentPosition; now.stamp = clock
    }

    private fun queue() {
        val t = exo.currentTimeline; val on = exo.shuffleModeEnabled
        if (t.isEmpty) { shown = IntArray(0); now.queue = emptyList(); now.queueAt = -1; return }
        val order = IntArray(t.windowCount); var i = t.getFirstWindowIndex(on); var n = 0
        while (i != C.INDEX_UNSET && n < order.size) { order[n++] = i; i = t.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, on) }
        shown = order.copyOf(n)
        val w = Timeline.Window()
        now.queue = shown.map { k -> songOf(t.getWindow(k, w).mediaItem) }
        now.queueAt = shown.indexOf(exo.currentMediaItemIndex)
    }

    /** Once a second: small corrections, and counting what is heard. */
    private fun tick() {
        val at = shown.indexOf(exo.currentMediaItemIndex); if (at != now.queueAt) now.queueAt = at
        if (!exo.isPlaying) return
        if (kotlin.math.abs(now.position(clock) - exo.currentPosition) > 60) place()
        if (exo.pauseAtEndOfMediaItems) now.sleepUntil = clock + ((now.lengthMs - exo.currentPosition) / now.sound.speed).toLong()
        now.bpm = ear.beat.bpm
        song?.let { hub.heard(it, 1000, exo.currentPosition) }
    }

    /** The moving parts of the screen, as often as they are drawn. */
    fun move() {
        val f = if (now.playing) ear.now() else null
        val old = now.bands
        if (f != null) { now.bands = FloatArray(16) { val v = f.bands[it]; if (v > old[it]) v else old[it] * .8f + v * .2f }; now.beat = maxOf(f.beat, now.beat * .86f) }
        else if (now.beat > 0 || old.any { it > 0 }) { now.bands = FloatArray(16) { (old[it] * .86f).let { v -> if (v < .01f) 0f else v } }; now.beat = (now.beat * .8f).let { if (it < .01f) 0f else it } }
    }

    /** ExoPlayer's view of [Order]. */
    private class Mixed(private val o: Order) : ShuffleOrder {
        private fun n(i: Int) = if (i < 0) C.INDEX_UNSET else i
        override fun getLength() = o.size
        override fun getNextIndex(index: Int) = n(o.next(index))
        override fun getPreviousIndex(index: Int) = n(o.prev(index))
        override fun getLastIndex() = n(o.list.lastOrNull() ?: -1)
        override fun getFirstIndex() = n(o.list.firstOrNull() ?: -1)
        override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int) = Mixed(o.insert(insertionIndex, insertionCount))
        override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int) = Mixed(o.remove(indexFrom, indexToExclusive))
        override fun cloneAndClear() = Mixed(Order(IntArray(0)))
    }

    companion object {
        private fun sounds(recordable: Boolean) = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setAllowedCapturePolicy(if (recordable) C.ALLOW_CAPTURE_BY_ALL else C.ALLOW_CAPTURE_BY_NONE).build()
        private val WORDS = setOf("LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS", "UNSYNCED LYRICS")

        fun item(c: Context, s: Song): MediaItem = MediaItem.Builder().setMediaId(s.id).setUri(Places.uri(s)).setTag(s)
            .apply { if (s.source == Source.YOUTUBE && s.durationMs == 0L) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setMediaMetadata(MediaMetadata.Builder().setTitle(s.title).setArtist(s.artist.ifEmpty { null }).setAlbumTitle(s.album.ifEmpty { null }).setArtworkUri(ArtProvider.uri(c, s))
                .setIsPlayable(true).setIsBrowsable(false).setMediaType(if (s.source == Source.PODCAST) MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE else MediaMetadata.MEDIA_TYPE_MUSIC).setExtras(Bundle.EMPTY).build())
            .build()

        fun songOf(m: MediaItem): Song = m.localConfiguration?.tag as? Song ?: Song(m.mediaId, m.mediaMetadata.title?.toString() ?: "", m.mediaMetadata.artist?.toString() ?: "")
    }
}
