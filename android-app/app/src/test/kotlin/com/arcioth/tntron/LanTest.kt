package com.arcioth.tntron

import com.arcioth.tntron.core.Lan
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import kotlin.concurrent.thread

/** Finding a PC and linking with it, against a small stand-in for the PC. */
class LanTest {
    private val here: InetAddress = InetAddress.getLoopbackAddress()

    /** Answers every line with what [say] makes of it, on a free port. */
    private fun pc(say: (JSONObject) -> String, work: (Int) -> Unit) = ServerSocket(0, 5, here).use { s ->
        val t = thread(isDaemon = true) { try { while (true) s.accept().use { c -> val w = c.getOutputStream(); c.getInputStream().bufferedReader().forEachLine { l -> w.write((say(JSONObject(l)) + "\n").toByteArray()); w.flush() } } } catch (e: java.io.IOException) { } }
        work(s.localPort); s.close(); t.join(1000)
    }

    @Test fun findsEachPcOnce() {
        DatagramSocket(0, here).use { u ->
            val asked = Collections.synchronizedList(ArrayList<String>())
            thread(isDaemon = true) {
                try {
                    val b = DatagramPacket(ByteArray(100), 100)
                    while (true) {
                        u.receive(b); asked.add(String(b.data, 0, b.length))
                        for (a in listOf("noise", "{}", """{"tntron":1,"id":"p1","name":"desk","port":26270,"needs_code":true,"can":["pair","files"]}""", """{"tntron":1,"id":"p2","name":"laptop"}""")) { val x = a.toByteArray(); u.send(DatagramPacket(x, x.size, b.address, b.port)) }
                    }
                } catch (e: java.io.IOException) { }
            }
            val found = ArrayList<Lan.Pc>(); Lan.search(1000, listOf(here), u.localPort) { found.add(it) }
            assertEquals(listOf(Lan.Pc("p1", "desk", "127.0.0.1", 26270, true, setOf("pair", "files")), Lan.Pc("p2", "laptop", "127.0.0.1", Lan.PORT, false)), found)
            assertEquals("asks again, in case the first call got lost", listOf("tntron?", "tntron?"), asked.toList())
        }
    }

    @Test fun linksWithACode() = pc({ q ->
        when (q.getString("cmd")) {
            "hello" -> """{"ok":true,"hello":{"tntron":1,"id":"p1","name":"desk","port":1,"needs_code":true}}"""
            "pair" -> if (q.getString("name") == "S21" && q.getString("id") == "me") """{"ok":true}""" else """{"ok":false,"error":"Wait half a minute"}"""
            "pair_code" -> if (q.getString("code") == "123456") """{"ok":true,"token":"secret"}""" else """{"ok":false,"error":"This is not the code"}"""
            else -> "{}"
        }
    }) { port ->
        val p = Lan.ask("127.0.0.1", port)!!
        assertTrue(p.needsCode); assertEquals("the port that was reached counts, not the one the PC thinks it has", port, p.port)
        Lan.pair(p.host, p.port, "me", "S21")
        try { Lan.pair(p.host, p.port, "me", "other"); fail() } catch (e: Lan.Refused) { assertEquals("Wait half a minute", e.message) }
        try { Lan.code(p.host, p.port, "me", "000000"); fail() } catch (e: Lan.Refused) { assertEquals("This is not the code", e.message) }
        assertEquals("secret", Lan.code(p.host, p.port, "me", "123456"))
    }

    @Test fun olderVersionsAndOtherProgramsAreNoSurprise() {
        pc({ """{"ok":false,"error":"authentication required"}""" }) { assertTrue(Lan.ask("127.0.0.1", it)!!.needsCode) }
        pc({ """{"ok":false,"error":"unknown command"}""" }) { val p = Lan.ask("127.0.0.1", it)!!; assertFalse(p.needsCode); assertTrue(p.can.isEmpty()) }
        pc({ "HTTP/1.1 400 Bad Request" }) { assertNull(Lan.ask("127.0.0.1", it)) }
        val free = ServerSocket(0, 1, here).use { it.localPort }; assertNull(Lan.ask("127.0.0.1", free)); assertFalse(Lan.leave("127.0.0.1", free, "k"))
    }

    @Test fun leavesWithItsKey() {
        val said = Collections.synchronizedList(ArrayList<String>())
        pc({ said.add(it.toString()); """{"ok":true}""" }) { assertTrue(Lan.leave("127.0.0.1", it, "secret")) }
        assertEquals(listOf("auth", "unlink"), said.map { JSONObject(it).getString("cmd") }); assertEquals("secret", JSONObject(said[0]).getString("token"))
    }
}
