package com.arcioth.tntron.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/** Writes title, artist and cover into the start of an .m4a file, so every player shows them. */
object M4a {
    /** [head] is the beginning of the file, with its table of contents. Returned unchanged if it looks different. */
    fun tag(head: ByteArray, title: String, artist: String, cover: ByteArray?): ByteArray {
        var at = 0
        while (at + 8 <= head.size) {
            val size = size(head, at)
            if (size < 8) return head
            if (name(head, at) == "moov") {
                if (at + size > head.size) return head
                val more = info(title, artist, cover)
                val out = head.copyOf(head.size + more.size)
                more.copyInto(out, at + size)
                System.arraycopy(head, at + size, out, at + size + more.size, head.size - at - size)
                ByteBuffer.wrap(out).putInt(at, size + more.size)
                adjust(out, at + 8, at + size, more.size)
                return out
            }
            if (name(head, at) == "mdat") return head
            at += size
        }
        return head
    }

    private fun size(b: ByteArray, at: Int) = ByteBuffer.wrap(b).getInt(at)
    private fun name(b: ByteArray, at: Int) = String(b, at + 4, 4, Charsets.ISO_8859_1)

    /** Files that are one piece list where their sound is, and that has moved; tags from before are switched off. */
    private fun adjust(b: ByteArray, from: Int, to: Int, by: Int) {
        var i = from; val v = ByteBuffer.wrap(b)
        while (i + 8 <= to) {
            val s = size(b, i); if (s < 8) return
            when (name(b, i)) {
                "trak", "mdia", "minf", "stbl" -> adjust(b, i + 8, i + s, by)
                "udta" -> "free".toByteArray().copyInto(b, i + 4)
                "stco" -> for (k in 0 until v.getInt(i + 12)) { val o = i + 16 + k * 4; v.putInt(o, v.getInt(o) + by) }
                "co64" -> for (k in 0 until v.getInt(i + 12)) { val o = i + 16 + k * 8; v.putLong(o, v.getLong(o) + by) }
            }
            i += s
        }
    }

    private fun box(name: String, vararg parts: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(ByteBuffer.allocate(4).putInt(8 + parts.sumOf { it.size }).array()); o.write(name.toByteArray(Charsets.ISO_8859_1)); parts.forEach { o.write(it) }
        return o.toByteArray()
    }

    private fun data(kind: Int, v: ByteArray) = box("data", ByteBuffer.allocate(8).putInt(kind).putInt(0).array(), v)

    private fun info(title: String, artist: String, cover: ByteArray?): ByteArray {
        val items = buildList {
            add(box("\u00A9nam", data(1, title.toByteArray())))
            if (artist.isNotEmpty()) add(box("\u00A9ART", data(1, artist.toByteArray())))
            if (cover != null && cover.size > 4) add(box("covr", data(if (cover[0] == 0x89.toByte()) 14 else 13, cover)))
        }
        val hdlr = box("hdlr", ByteArray(8), "mdirappl".toByteArray(), ByteArray(9))
        return box("udta", box("meta", ByteArray(4), hdlr, box("ilst", *items.toTypedArray())))
    }
}
