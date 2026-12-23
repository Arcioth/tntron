package com.arcioth.tntron.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Small web requests. Everything here blocks, so it is called away from the screen's thread. */
object Net {
    /** How the app introduces itself; the lyrics services ask for a name. */
    @Volatile var agent = "tntron"
    private const val LIMIT = 24 shl 20

    class Failed(val code: Int, url: String) : IOException("HTTP $code from ${URL(url).host}")

    fun open(url: String, headers: Map<String, String> = emptyMap(), timeout: Int = 12_000): HttpURLConnection {
        require(url.startsWith("https://") || url.startsWith("http://")) { "Not a web address" }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeout; readTimeout = timeout
            setRequestProperty("User-Agent", agent)
            for ((k, v) in headers) setRequestProperty(k, v)
        }
    }

    fun get(url: String, headers: Map<String, String> = emptyMap(), timeout: Int = 12_000): ByteArray = answer(url, open(url, headers, timeout), timeout, headers)

    fun post(url: String, body: ByteArray, type: String, headers: Map<String, String> = emptyMap(), timeout: Int = 12_000): ByteArray {
        val c = open(url, headers, timeout)
        c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", type)
        c.setFixedLengthStreamingMode(body.size)
        c.outputStream.use { it.write(body) }
        return answer(url, c, timeout, headers)
    }

    private fun answer(url: String, c: HttpURLConnection, timeout: Int, headers: Map<String, String>, hops: Int = 0): ByteArray {
        try {
            val code = c.responseCode
            // Java does not follow a redirect that changes between http and https; podcast hosts do that a lot.
            if (code in 301..308 && code != 304 && hops < 6) c.getHeaderField("Location")?.let { to ->
                val next = URL(URL(url), to).toString()
                return answer(next, open(next, headers, timeout), timeout, headers, hops + 1)
            }
            if (code !in 200..299) throw Failed(code, url)
            c.inputStream.use { s ->
                val out = ByteArrayOutputStream(); val buf = ByteArray(16_384)
                while (true) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > LIMIT) throw IOException("Answer too long") }
                return out.toByteArray()
            }
        } finally { c.disconnect() }
    }

    fun text(url: String, headers: Map<String, String> = emptyMap(), timeout: Int = 12_000): String = String(get(url, headers, timeout), Charsets.UTF_8)

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun query(vararg p: Pair<String, String>): String = p.joinToString("&") { enc(it.first) + "=" + enc(it.second) }
}
