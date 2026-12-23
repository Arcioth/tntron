package com.arcioth.tntron.core

import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException

/** Finds tntron on PCs in the same network and links with them. Everything here blocks. */
object Lan {
    const val PORT = 26263
    private const val CALL = "tntron?"

    /** A PC that answered. [can] names what it offers; it is empty for versions from before the phone app. */
    data class Pc(val id: String, val name: String, val host: String, val port: Int, val needsCode: Boolean, val can: Set<String> = emptySet())

    class Refused(why: String) : IOException(why)

    fun read(o: JSONObject, host: String): Pc = Pc(o.optString("id"), o.optString("name"), host, o.optInt("port", PORT), o.optBoolean("needs_code"), o.optJSONArray("can")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet())

    /** Every address that reaches a whole network this device is in. */
    fun everyone(): List<InetAddress> {
        val all = ArrayList<InetAddress>()
        try {
            for (n in NetworkInterface.getNetworkInterfaces()) if (n.isUp && !n.isLoopback) for (a in n.interfaceAddresses) a.broadcast?.let { all.add(it) }
        } catch (e: IOException) { }
        all.add(InetAddress.getByAddress(byteArrayOf(-1, -1, -1, -1)))
        return all.distinct()
    }

    /** Calls out for [ms] milliseconds; [found] is told about each PC once. */
    fun search(ms: Int, to: List<InetAddress> = everyone(), port: Int = PORT, found: (Pc) -> Unit) {
        DatagramSocket().use { s ->
            s.broadcast = true
            val call = CALL.toByteArray(); val seen = HashSet<String>(); val buf = ByteArray(2048)
            val end = System.nanoTime() + ms * 1_000_000L; var next = 0L
            while (!Thread.interrupted()) {
                val now = System.nanoTime(); if (now >= end) return
                // Wi-Fi drops broadcasts now and then, so it is asked a few times.
                if (now >= next) { next = now + 700_000_000L; for (a in to) try { s.send(DatagramPacket(call, call.size, a, port)) } catch (e: IOException) { } }
                s.soTimeout = 200
                val p = DatagramPacket(buf, buf.size)
                try { s.receive(p) } catch (e: SocketTimeoutException) { continue }
                val o = try { JSONObject(String(p.data, 0, p.length, Charsets.UTF_8)) } catch (e: JSONException) { continue }
                if (!o.has("tntron")) continue
                val pc = read(o, p.address.hostAddress ?: continue)
                if (seen.add(pc.id.ifEmpty { pc.host })) found(pc)
            }
        }
    }

    private fun <T> talk(host: String, port: Int, ms: Int, work: ((JSONObject) -> JSONObject) -> T): T = Socket().use { s ->
        s.connect(InetSocketAddress(host, port), ms); s.soTimeout = ms; s.tcpNoDelay = true
        val r: BufferedReader = s.getInputStream().bufferedReader(); val w = s.getOutputStream()
        work { q ->
            w.write((q.toString() + "\n").toByteArray()); w.flush()
            val line = r.readLine() ?: throw IOException("The PC closed the connection")
            try { JSONObject(line) } catch (e: JSONException) { throw IOException("Something else than tntron answers there") }
        }
    }

    /** Who is at this address? Null when nobody answers. */
    fun ask(host: String, port: Int = PORT, ms: Int = 2500): Pc? = try {
        talk(host, port, ms) { say ->
            val a = say(JSONObject().put("cmd", "hello"))
            a.optJSONObject("hello")?.let { read(it, host).copy(port = port) } ?: Pc("", "", host, port, a.optString("error") == "authentication required")
        }
    } catch (e: IOException) { null }

    /** Makes the PC show a code. */
    fun pair(host: String, port: Int, id: String, name: String) = talk(host, port, 4000) { say -> say(JSONObject().put("cmd", "pair").put("id", id).put("name", name)).let { if (!it.optBoolean("ok")) throw Refused(it.optString("error", "The PC does not link phones right now")) } }

    /** Hands over the code and gets the key this phone uses from now on. */
    fun code(host: String, port: Int, id: String, code: String): String = talk(host, port, 4000) { say ->
        val a = say(JSONObject().put("cmd", "pair_code").put("id", id).put("code", code))
        a.optString("token").ifEmpty { throw Refused(a.optString("error", "This is not the code")) }
    }

    /** The PC may throw this phone's key away. */
    fun leave(host: String, port: Int, key: String) = try {
        talk(host, port, 3000) { say -> say(JSONObject().put("cmd", "auth").put("token", key)); say(JSONObject().put("cmd", "unlink")) }; true
    } catch (e: IOException) { false }
}
