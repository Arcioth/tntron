package com.arcioth.tntron

import android.content.ComponentName
import android.media.MediaDescription
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arcioth.tntron.player.PlayerService
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Does what the screen of a car does: looks through the music, starts a song, skips, and gets the cover. Needs the songs of try/music.sh. */
@RunWith(AndroidJUnit4::class)
class CarTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var browser: MediaBrowser

    private fun onMain(work: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(work)

    private fun connect() {
        val done = CountDownLatch(1); var why = "no answer"
        onMain {
            browser = MediaBrowser(app, ComponentName(app, PlayerService::class.java), object : MediaBrowser.ConnectionCallback() {
                override fun onConnected() { why = ""; done.countDown() }
                override fun onConnectionFailed() { why = "refused"; done.countDown() }
            }, null)
            browser.connect()
        }
        done.await(20, TimeUnit.SECONDS); assertEquals("", why)
    }

    private fun inside(id: String): List<MediaBrowser.MediaItem> {
        val done = CountDownLatch(1); var all: List<MediaBrowser.MediaItem>? = null
        val cb = object : MediaBrowser.SubscriptionCallback() {
            override fun onChildrenLoaded(parentId: String, children: MutableList<MediaBrowser.MediaItem>) { all = children.toList(); done.countDown() }
            override fun onError(parentId: String) { done.countDown() }
        }
        onMain { browser.subscribe(id, cb) }
        done.await(20, TimeUnit.SECONDS); onMain { browser.unsubscribe(id, cb) }
        return all ?: throw AssertionError("'$id' cannot be opened")
    }

    private fun until(what: String, ready: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 15_000
        while (SystemClock.elapsedRealtime() < end) { if (ready()) return; SystemClock.sleep(200) }
        fail(what)
    }

    private val MediaBrowser.MediaItem.name get() = description.title.toString()
    private val MediaDescription.words get() = "$title, $subtitle"

    @Test fun aCarBrowsesAndPlays() {
        connect()
        val top = inside(browser.root)
        assertEquals(listOf("Folders", "Favourites", "All songs", "Podcasts"), top.map { it.name }); assertTrue(top.all { it.isBrowsable && !it.isPlayable })
        val folders = inside(top[0].mediaId!!)
        assertTrue("the folders are there: ${folders.map { it.name }}", folders.map { it.name }.containsAll(listOf("Gym", "Night drive", "Slow Sunday")))
        val songs = inside(folders.first { it.name == "Night drive" }.mediaId!!)
        assertEquals(listOf("Last Tram Home", "Low Orbit", "Static Bloom"), songs.map { it.name }); assertTrue(songs.all { it.isPlayable && !it.isBrowsable })
        assertEquals("Last Tram Home, Paper Satellites", songs[0].description.words)
        assertTrue("songs have covers", app.contentResolver.openInputStream(songs[0].description.iconUri!!)!!.use { it.readBytes().size } > 500)

        val car = MediaController(app, browser.sessionToken)
        fun now() = car.metadata?.description?.title?.toString() ?: ""
        fun plays() = car.playbackState?.state == PlaybackState.STATE_PLAYING
        car.transportControls.playFromMediaId(songs[1].mediaId!!, null)
        until("the song starts: ${car.playbackState}") { plays() && now() == "Low Orbit" }
        // The rest of the folder follows.
        car.transportControls.skipToNext()
        until("the next song of the folder comes, not ${now()}") { plays() && now() == "Static Bloom" }
        car.transportControls.pause(); until("it stops") { !plays() }

        // "Play Salt Flats", spoken.
        car.transportControls.playFromSearch("salt flats", null)
        until("it is found by its name, not ${now()}") { plays() && now() == "Salt Flats" }
        val star = car.playbackState!!.customActions.firstOrNull { it.action == "like" } ?: throw AssertionError("there is no star: ${car.playbackState!!.customActions}")
        car.transportControls.sendCustomAction(star, null)
        until("the star keeps the song") { inside("liked").map { it.name } == listOf("Salt Flats") }
        car.transportControls.sendCustomAction(star, null)
        until("and lets it go again") { inside("liked").isEmpty() }
        car.transportControls.pause(); until("it stops") { !plays() }
        onMain { browser.disconnect() }
    }
}
