package com.arcioth.tntron.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.arcioth.tntron.core.Youtube
import java.io.EOFException

/** Fetches the sound of videos part by part, see [Youtube.PART]. */
@UnstableApi
class InParts(private val from: DataSource, private val step: Long = Youtube.PART, private val dead: (Uri) -> Unit = {}) : DataSource by from {
    private var whole: DataSpec? = null
    private var at = 0L
    private var end = 0L
    private var partEnd = 0L

    override fun open(d: DataSpec): Long {
        val size = if (d.uri.host?.endsWith(".googlevideo.com") == true) d.uri.getQueryParameter("clen")?.toLongOrNull() else null
        if (size == null) { whole = null; return from.open(d) }
        if (d.position >= size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        whole = d; at = d.position; end = if (d.length == C.LENGTH_UNSET.toLong()) size else minOf(size, at + d.length)
        part(d)
        return end - at
    }

    private fun part(d: DataSpec) {
        partEnd = minOf(end, at + step)
        try { from.open(d.buildUpon().setPosition(at).setLength(partEnd - at).build()) }
        catch (e: HttpDataSource.InvalidResponseCodeException) { if (e.responseCode in 400..499) dead(d.uri); throw e }
    }

    override fun read(b: ByteArray, offset: Int, length: Int): Int {
        val d = whole ?: return from.read(b, offset, length)
        if (length == 0) return 0
        if (at >= end) return C.RESULT_END_OF_INPUT
        if (at >= partEnd) { from.close(); part(d) }
        val n = from.read(b, offset, minOf(length.toLong(), partEnd - at).toInt())
        if (n == C.RESULT_END_OF_INPUT) throw EOFException("The connection ended too early")
        at += n; return n
    }

    class Factory(private val from: DataSource.Factory, private val dead: (Uri) -> Unit) : DataSource.Factory { override fun createDataSource() = InParts(from.createDataSource(), dead = dead) }
}
