package io.zenithgnss.core.ubx

/** Packet types in the stream. The receiver may interleave UBX, NMEA and RTCM3 on one port. */
sealed interface Packet {
    class Ubx(val frame: UbxFrame) : Packet
    class Nmea(val sentence: String) : Packet
    class Rtcm(val type: Int, val raw: ByteArray) : Packet
}

/**
 * Byte-by-byte protocol splitter. Bad frames are dropped and sync is searched again.
 * No Android dependencies: plain Kotlin for unit tests and porting to other platforms.
 */
class StreamParser(private val sink: (Packet) -> Unit) {
    private enum class S { IDLE, UBX_SYNC2, UBX_HEAD, UBX_BODY, NMEA, RTCM_HEAD, RTCM_BODY }

    private var s = S.IDLE
    private val buf = ByteArray(MAX)
    private var n = 0
    private var need = 0

    var badFrames = 0L; private set

    fun feed(data: ByteArray, off: Int = 0, len: Int = data.size) {
        for (i in off until off + len) step(data[i].toInt() and 0xFF)
    }

    private fun reset() { s = S.IDLE; n = 0 }

    private fun put(b: Int) { buf[n++] = b.toByte() }

    private fun step(b: Int) {
        when (s) {
            S.IDLE -> when (b) {
                0xB5 -> { n = 0; put(b); s = S.UBX_SYNC2 }
                '$'.code -> { n = 0; put(b); s = S.NMEA }
                0xD3 -> { n = 0; put(b); s = S.RTCM_HEAD }
            }
            S.UBX_SYNC2 -> if (b == 0x62) { put(b); s = S.UBX_HEAD } else { reset(); step(b) }
            S.UBX_HEAD -> {
                put(b)
                if (n == 6) {
                    val len = (buf[4].toInt() and 0xFF) or ((buf[5].toInt() and 0xFF) shl 8)
                    if (len + 8 > MAX) { badFrames++; reset() } else { need = len + 8; s = S.UBX_BODY }
                }
            }
            S.UBX_BODY -> {
                put(b)
                if (n == need) {
                    var a = 0; var c = 0
                    for (i in 2 until n - 2) { a = (a + (buf[i].toInt() and 0xFF)) and 0xFF; c = (c + a) and 0xFF }
                    if (a == (buf[n - 2].toInt() and 0xFF) && c == (buf[n - 1].toInt() and 0xFF)) {
                        val payload = buf.copyOfRange(6, n - 2)
                        sink(Packet.Ubx(UbxFrame(buf[2].toInt() and 0xFF, buf[3].toInt() and 0xFF, payload)))
                    } else badFrames++
                    reset()
                }
            }
            S.NMEA -> {
                if (b == '\n'.code) {
                    val line = String(buf, 0, n, Charsets.US_ASCII).trimEnd('\r')
                    if (nmeaOk(line)) sink(Packet.Nmea(line)) else badFrames++
                    reset()
                } else if (n >= 160 || b == 0xB5 || b == 0xD3 || b == '$'.code) {
                    badFrames++; reset(); step(b)
                } else put(b)
            }
            S.RTCM_HEAD -> {
                put(b)
                if (n == 3) {
                    if (buf[1].toInt() and 0xFC != 0) { reset(); return }
                    val len = ((buf[1].toInt() and 0x03) shl 8) or (buf[2].toInt() and 0xFF)
                    need = len + 6
                    s = S.RTCM_BODY
                }
            }
            S.RTCM_BODY -> {
                put(b)
                if (n == need) {
                    val crc = crc24q(buf, 0, n - 3)
                    val got = ((buf[n - 3].toInt() and 0xFF) shl 16) or ((buf[n - 2].toInt() and 0xFF) shl 8) or (buf[n - 1].toInt() and 0xFF)
                    if (crc == got && n >= 8) {
                        val type = ((buf[3].toInt() and 0xFF) shl 4) or ((buf[4].toInt() and 0xFF) shr 4)
                        sink(Packet.Rtcm(type, buf.copyOf(n)))
                    } else badFrames++
                    reset()
                }
            }
        }
    }

    companion object {
        private const val MAX = 8200

        fun nmeaOk(line: String): Boolean {
            val star = line.lastIndexOf('*')
            if (star < 1 || star + 3 > line.length) return false
            var cs = 0
            for (i in 1 until star) cs = cs xor line[i].code
            return line.substring(star + 1, star + 3).toIntOrNull(16) == cs
        }

        private val CRC_TABLE = IntArray(256).also { t ->
            for (i in 0 until 256) {
                var c = i shl 16
                repeat(8) { c = c shl 1; if (c and 0x1000000 != 0) c = c xor 0x1864CFB }
                t[i] = c and 0xFFFFFF
            }
        }

        fun crc24q(b: ByteArray, off: Int, len: Int): Int {
            var crc = 0
            for (i in off until off + len) crc = ((crc shl 8) and 0xFFFFFF) xor CRC_TABLE[((crc shr 16) xor (b[i].toInt() and 0xFF)) and 0xFF]
            return crc
        }
    }
}
