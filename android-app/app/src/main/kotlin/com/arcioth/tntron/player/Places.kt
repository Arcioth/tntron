package com.arcioth.tntron.player

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.arcioth.tntron.core.Song
import com.arcioth.tntron.core.Source
import com.arcioth.tntron.core.Youtube
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Knows where the sound of a song really is. Asked at the last moment, because web addresses run out. */
class Places : ResolvingDataSource.Resolver {
    /** A reason the person can understand. When it is [final], asking again right away changes nothing. */
    class Refused(why: String, val final: Boolean = true) : IOException(why)

    /** Files that were saved on this phone, by the web address they came from. */
    val saved = ConcurrentHashMap<String, String>()
    /** Where a song of the PC can be fetched from, or null without a link that can carry it. */
    @Volatile var pc: (String) -> String? = { null }
    private val found = ConcurrentHashMap<String, Youtube.Stream>()

    init { Youtube.tell = { Log.w("tntron", "YouTube, $it") } }

    override fun resolveDataSpec(d: DataSpec): DataSpec {
        val u = d.uri; if (u.scheme != "tntron") return d
        val id = u.getQueryParameter("id") ?: ""
        saved[id]?.let { f -> if (File(f).exists()) return d.withUri(Uri.fromFile(File(f))) }
        return when (u.host) {
            "youtube" -> {
                val s = found[id]?.takeIf { it.untilMs > System.currentTimeMillis() } ?: try { Youtube.stream(Youtube.id(id) ?: throw Refused("This is not a YouTube video")) } catch (e: Refused) { throw e } catch (e: Exception) { throw Refused(e.message ?: "YouTube does not answer") }
                found[id] = s
                d.withUri(Uri.parse(s.url)).withAdditionalHeaders(mapOf("User-Agent" to s.agent))
            }
            "pc" -> d.withUri(Uri.parse(pc(id) ?: throw Refused("Your PC is not reachable over Wi-Fi or USB right now", final = false)))
            else -> d.withUri(Uri.parse(id))
        }
    }

    /** The next time, the address of this song is asked for again. */
    fun forget(id: String) { found.remove(id) }
    /** An address stopped working. YouTube's count for one network only, so this happens on the way from Wi-Fi to mobile data. */
    fun dead(address: Uri) { val a = address.toString(); found.entries.removeIf { it.value.url == a } }

    /** Tries again after a break in the connection, but not when the answer was no. */
    class Patience : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(i: LoadErrorHandlingPolicy.LoadErrorInfo): Long = if (refusal(i.exception)?.final == true) C.TIME_UNSET else super.getRetryDelayMsFor(i)
    }

    companion object {
        fun refusal(e: Throwable): Refused? = generateSequence(e) { it.cause }.filterIsInstance<Refused>().firstOrNull()

        fun uri(s: Song): Uri = when (s.source) {
            Source.PHONE -> Uri.parse(s.id)
            Source.PC -> build("pc", s.id)
            Source.YOUTUBE -> build("youtube", s.id)
            Source.PODCAST -> build("web", s.id)
        }
        private fun build(host: String, id: String) = Uri.Builder().scheme("tntron").authority(host).appendQueryParameter("id", id).build()
    }
}
