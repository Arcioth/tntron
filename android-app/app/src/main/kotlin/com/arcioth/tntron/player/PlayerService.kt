package com.arcioth.tntron.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.arcioth.tntron.Hub
import com.arcioth.tntron.MainActivity
import com.arcioth.tntron.R
import com.arcioth.tntron.core.*
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.launch

/** Keeps the music alive without the app on the screen: lock screen, headsets, watches and Android Auto talk to this. */
@UnstableApi
class PlayerService : MediaLibraryService() {
    private val hub get() = Hub.get(this)
    private var session: MediaLibrarySession? = null

    override fun onCreate() {
        super.onCreate()
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaLibrarySession.Builder(this, hub.player.exo, Tree(hub)).setId("tntron").setSessionActivity(open).setMediaButtonPreferences(buttons(hub.state.phone.liked)).build()
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.ic_mark) })
        service = this
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    /** Swiping the app away stops it only when nothing plays. */
    override fun onTaskRemoved(rootIntent: Intent?) { if (!hub.player.exo.isPlaying) { pauseAllPlayersAndStopSelf() } }

    override fun onDestroy() { service = null; session?.release(); session = null; super.onDestroy() }

    companion object {
        private var service: PlayerService? = null
        private val LIKE = SessionCommand("like", Bundle.EMPTY)

        private fun buttons(liked: Boolean): ImmutableList<CommandButton> = ImmutableList.of(CommandButton.Builder(if (liked) CommandButton.ICON_STAR_FILLED else CommandButton.ICON_STAR_UNFILLED).setDisplayName(if (liked) "Remove from favourites" else "Add to favourites").setSessionCommand(LIKE).build())

        /** The star on the lock screen. */
        fun liked(on: Boolean) { service?.session?.setMediaButtonPreferences(buttons(on)) }

        /** Tells car screens that the music on the phone changed. */
        fun libraryChanged() { service?.session?.let { s -> for (c in s.connectedControllers) for (id in Tree.TOP) s.notifyChildrenChanged(c, id, Int.MAX_VALUE, null) } }
    }

    /** What car screens can browse, and what they may press. */
    private class Tree(private val hub: Hub) : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(LIKE).build()).build()

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
            if (customCommand.customAction == LIKE.customAction) hub.likePhone()
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        private fun <T : Any> later(work: suspend () -> T): ListenableFuture<T> {
            val f = SettableFuture.create<T>()
            hub.scope.launch { try { f.set(work()) } catch (e: Exception) { f.setException(e) } }
            return f
        }

        private fun shelf(id: String, title: String, sub: String = "", art: Song? = null, kind: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED) = MediaItem.Builder().setMediaId(id).setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setSubtitle(sub.ifEmpty { null }).setIsBrowsable(true).setIsPlayable(false).setMediaType(kind).setArtworkUri(art?.let { com.arcioth.tntron.data.ArtProvider.uri(hub.app, it) }).build()).build()

        /** A song together with the list it was picked from, so that the rest of it follows. */
        private fun entry(list: String, s: Song): MediaItem = PhonePlayer.item(hub.app, s).buildUpon().setMediaId("$list\n${s.id}").build()

        private fun list(id: String): List<Song> = when {
            id == "liked" -> hub.likedSongs()
            id == "all" -> hub.state.songs
            id == "podcasts" -> hub.podcasts.fresh()
            id.startsWith("folder:") -> hub.state.folders.firstOrNull { it.id == id.drop(7) }?.songs ?: emptyList()
            else -> emptyList()
        }

        private fun children(id: String): List<MediaItem> = when (id) {
            "root" -> listOf(shelf("folders", "Folders"), shelf("liked", "Favourites"), shelf("all", "All songs"), shelf("podcasts", "Podcasts"))
            "folders" -> hub.state.folders.filter { it.id != Hub.LIKED }.map { shelf("folder:" + it.id, it.name, songs(it.count), it.songs.firstOrNull(), MediaMetadata.MEDIA_TYPE_PLAYLIST) }
            else -> list(id).map { entry(id, it) }
        }

        override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(LibraryResult.ofItem(shelf("root", "tntron"), params))

        override fun onGetChildren(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String, page: Int, pageSize: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = later {
            hub.ready()
            LibraryResult.ofItemList(children(parentId).drop(page * pageSize).take(pageSize), params)
        }

        override fun onGetItem(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String): ListenableFuture<LibraryResult<MediaItem>> = later {
            hub.ready()
            val s = hub.songById(mediaId.substringAfterLast('\n'))
            if (s != null) LibraryResult.ofItem(entry(mediaId.substringBeforeLast('\n', "all"), s), null) else (children("root") + children("folders")).firstOrNull { it.mediaId == mediaId }?.let { LibraryResult.ofItem(it, null) } ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        override fun onSearch(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?): ListenableFuture<LibraryResult<Void>> = later {
            hub.ready(); session.notifySearchResultChanged(browser, query, hub.find(query).size, params); LibraryResult.ofVoid(params)
        }

        override fun onGetSearchResult(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, page: Int, pageSize: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = later {
            hub.ready(); LibraryResult.ofItemList(hub.find(query).drop(page * pageSize).take(pageSize).map { entry("all", it) }, params)
        }

        override fun onSetMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = later {
            hub.ready()
            val one = mediaItems.singleOrNull(); val words = one?.requestMetadata?.searchQuery
            if (words != null) {
                // "Play something" without a name plays anything.
                val hit = if (words.isBlank()) hub.state.songs.shuffled() else hub.find(words).ifEmpty { throw UnsupportedOperationException("Nothing matches") }
                return@later MediaSession.MediaItemsWithStartPosition(hit.map { PhonePlayer.item(hub.app, it) }, 0, 0)
            }
            if (one != null && '\n' in one.mediaId) {
                val (where, id) = one.mediaId.substringBeforeLast('\n') to one.mediaId.substringAfterLast('\n'); val all = list(where); val at = all.indexOfFirst { it.id == id }
                if (at >= 0) return@later MediaSession.MediaItemsWithStartPosition(all.map { PhonePlayer.item(hub.app, it) }, at, hub.placeIn(all[at]))
            }
            MediaSession.MediaItemsWithStartPosition(resolve(mediaItems), startIndex, startPositionMs)
        }

        override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>): ListenableFuture<List<MediaItem>> = later { hub.ready(); resolve(mediaItems) }

        private fun resolve(items: List<MediaItem>) = items.mapNotNull { m -> hub.songById(m.mediaId.substringAfterLast('\n'))?.let { PhonePlayer.item(hub.app, it) } }

        /** Play was pressed on a headset or after a restart, before the app was opened. */
        override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = later {
            hub.ready()
            val q = hub.lastQueue() ?: throw UnsupportedOperationException("Nothing was playing")
            MediaSession.MediaItemsWithStartPosition(q.songs.map { PhonePlayer.item(hub.app, it) }, q.at, q.ms)
        }

        companion object { val TOP = listOf("folders", "liked", "all", "podcasts") }
    }
}
