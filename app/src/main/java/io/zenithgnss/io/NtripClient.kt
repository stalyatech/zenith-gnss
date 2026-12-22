package io.zenithgnss.io

import android.util.Base64
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket

data class NtripConfig(
    val host: String = "",
    val port: Int = 2101,
    val mount: String = "",
    val user: String = "",
    val pass: String = "",
    val sendGga: Boolean = true,
)

data class MountPoint(val name: String, val identifier: String, val format: String, val details: String, val nav: String, val country: String, val lat: Double, val lon: Double, val nmea: Boolean)

/**
 * NTRIP v1 client (Rev1 requests work with all common casters).
 * RTCM data is passed to the receiver as received.
 */
class NtripClient(private val cfg: NtripConfig) {
    @Volatile private var socket: Socket? = null
    @Volatile var running = false; private set

    private fun auth(): String? =
        if (cfg.user.isEmpty()) null
        else "Authorization: Basic " + Base64.encodeToString("${cfg.user}:${cfg.pass}".toByteArray(), Base64.NO_WRAP) + "\r\n"

    private fun request(path: String) = buildString {
        append("GET /$path HTTP/1.0\r\n")
        append("User-Agent: NTRIP ${io.zenithgnss.Brand.NAME}/0.2\r\n")
        append("Accept: */*\r\n")
        auth()?.let { append(it) }
        append("Connection: close\r\n\r\n")
    }

    /** Blocking: connects and forwards to onData until the stream ends or stop() is called. */
    fun run(onConnected: () -> Unit, onData: (ByteArray, Int) -> Unit) {
        running = true
        val s = Socket()
        socket = s
        try {
            s.connect(InetSocketAddress(cfg.host, cfg.port), 8000)
            s.soTimeout = 20000
            s.getOutputStream().apply { write(request(cfg.mount).toByteArray()); flush() }
            val input = BufferedInputStream(s.getInputStream())
            val status = readLine(input)
            if (!(status.startsWith("ICY 200") || status.contains(" 200"))) {
                throw IllegalStateException(
                    when {
                        status.contains("401") -> "Authentication failed (401)"
                        status.contains("404") -> "Mountpoint not found (404)"
                        status.startsWith("SOURCETABLE") -> "Invalid mountpoint, caster returned its sourcetable"
                        status.isEmpty() -> "No response from caster"
                        else -> "Caster response: $status"
                    },
                )
            }
            // Skip HTTP headers (an ICY response usually has none)
            if (!status.startsWith("ICY")) while (readLine(input).isNotEmpty()) { /* header */ }
            onConnected()
            val buf = ByteArray(4096)
            while (running) {
                val n = input.read(buf)
                if (n < 0) throw IllegalStateException("Caster closed the connection")
                if (n > 0) onData(buf, n)
            }
        } finally {
            running = false
            runCatching { s.close() }
        }
    }

    fun sendGga(sentence: String) {
        runCatching { socket?.getOutputStream()?.apply { write((sentence + "\r\n").toByteArray()); flush() } }
    }

    fun stop() {
        running = false
        runCatching { socket?.close() }
    }

    /** Downloads the sourcetable and parses its STR lines. */
    fun fetchSourceTable(): List<MountPoint> {
        Socket().use { s ->
            s.connect(InetSocketAddress(cfg.host, cfg.port), 8000)
            s.soTimeout = 10000
            s.getOutputStream().apply { write(request("").toByteArray()); flush() }
            val text = s.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
            if (text.contains("401 Unauthorized")) throw IllegalStateException("Sourcetable requires credentials (401)")
            return text.lineSequence().filter { it.startsWith("STR;") }.map { line ->
                val f = line.split(';')
                fun g(i: Int) = f.getOrElse(i) { "" }
                MountPoint(g(1), g(2), g(3), g(4), g(6), g(8), g(9).toDoubleOrNull() ?: 0.0, g(10).toDoubleOrNull() ?: 0.0, g(11) == "1")
            }.toList()
        }
    }

    private fun readLine(input: InputStream): String {
        val sb = StringBuilder()
        while (sb.length < 1024) {
            val c = input.read()
            if (c < 0 || c == '\n'.code) break
            if (c != '\r'.code) sb.append(c.toChar())
        }
        return sb.toString()
    }

    companion object {
        /** Builds a GGA sentence from NAV-PVT for VRS casters. */
        fun gga(lat: Double, lon: Double, alt: Double, quality: Int, sats: Int, hdop: Double, h: Int, m: Int, s: Double): String {
            val la = Math.abs(lat); val lo = Math.abs(lon)
            val latStr = "%02d%011.8f".format(java.util.Locale.US, la.toInt(), (la - la.toInt()) * 60)
            val lonStr = "%03d%011.8f".format(java.util.Locale.US, lo.toInt(), (lo - lo.toInt()) * 60)
            val body = "GPGGA,%02d%02d%05.2f,%s,%s,%s,%s,%d,%02d,%.1f,%.3f,M,0.0,M,,".format(
                java.util.Locale.US, h, m, s, latStr, if (lat >= 0) "N" else "S", lonStr, if (lon >= 0) "E" else "W",
                quality, sats.coerceAtMost(99), hdop, alt,
            )
            var cs = 0
            for (ch in body) cs = cs xor ch.code
            return "$" + body + "*%02X".format(cs)
        }
    }
}
