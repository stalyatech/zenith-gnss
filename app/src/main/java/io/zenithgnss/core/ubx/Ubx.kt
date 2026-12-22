package io.zenithgnss.core.ubx

/** UBX binary protocol: framing, checksum and little-endian helpers. */
object Ubx {
    const val SYNC1 = 0xB5
    const val SYNC2 = 0x62

    const val NAV = 0x01
    const val RXM = 0x02
    const val INF = 0x04
    const val ACK = 0x05
    const val CFG = 0x06
    const val MON = 0x0A
    const val TIM = 0x0D

    fun frame(cls: Int, id: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val out = ByteArray(8 + payload.size)
        out[0] = SYNC1.toByte(); out[1] = SYNC2.toByte()
        out[2] = cls.toByte(); out[3] = id.toByte()
        out[4] = (payload.size and 0xFF).toByte(); out[5] = (payload.size shr 8 and 0xFF).toByte()
        payload.copyInto(out, 6)
        var a = 0; var b = 0
        for (i in 2 until 6 + payload.size) { a = (a + (out[i].toInt() and 0xFF)) and 0xFF; b = (b + a) and 0xFF }
        out[6 + payload.size] = a.toByte(); out[7 + payload.size] = b.toByte()
        return out
    }

    fun name(cls: Int, id: Int): String = NAMES[(cls shl 8) or id] ?: "%02X-%02X".format(cls, id)

    private val NAMES = mapOf(
        0x0101 to "NAV-POSECEF", 0x0102 to "NAV-POSLLH", 0x0103 to "NAV-STATUS", 0x0104 to "NAV-DOP",
        0x0107 to "NAV-PVT", 0x0111 to "NAV-VELECEF", 0x0112 to "NAV-VELNED", 0x0113 to "NAV-HPPOSECEF",
        0x0114 to "NAV-HPPOSLLH", 0x0120 to "NAV-TIMEGPS", 0x0121 to "NAV-TIMEUTC", 0x0122 to "NAV-CLOCK",
        0x0126 to "NAV-TIMELS", 0x0135 to "NAV-SAT", 0x013B to "NAV-SVIN", 0x013C to "NAV-RELPOSNED",
        0x0143 to "NAV-SIG", 0x0161 to "NAV-EOE", 0x0109 to "NAV-ODO", 0x0134 to "NAV-ORB", 0x0136 to "NAV-COV",
        0x0213 to "RXM-SFRBX", 0x0215 to "RXM-RAWX", 0x0232 to "RXM-RTCM", 0x0272 to "RXM-MEASX", 0x0259 to "RXM-RLM",
        0x0400 to "INF-ERROR", 0x0401 to "INF-WARNING", 0x0402 to "INF-NOTICE", 0x0403 to "INF-TEST", 0x0404 to "INF-DEBUG",
        0x0500 to "ACK-NAK", 0x0501 to "ACK-ACK",
        0x0604 to "CFG-RST", 0x0609 to "CFG-CFG", 0x068A to "CFG-VALSET", 0x068B to "CFG-VALGET", 0x068C to "CFG-VALDEL",
        0x0A04 to "MON-VER", 0x0A09 to "MON-HW", 0x0A0B to "MON-HW2", 0x0A36 to "MON-COMMS", 0x0A38 to "MON-RF",
        0x0A31 to "MON-SPAN", 0x0A28 to "MON-GNSS", 0x0A39 to "MON-SYS",
        0x0D03 to "TIM-TM2", 0x0D01 to "TIM-TP", 0x0D06 to "TIM-VRFY",
    )
}

class UbxFrame(val cls: Int, val id: Int, val payload: ByteArray) {
    val name: String get() = Ubx.name(cls, id)
    fun reader() = LeReader(payload)
}

/** Little-endian binary reader. */
class LeReader(private val b: ByteArray) {
    val size get() = b.size
    fun u1(o: Int) = b[o].toInt() and 0xFF
    fun i1(o: Int) = b[o].toInt()
    fun u2(o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    fun i2(o: Int) = u2(o).toShort().toInt()
    fun i4(o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
        ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)
    fun u4(o: Int) = i4(o).toLong() and 0xFFFFFFFFL
    fun u8(o: Int): Long = u4(o) or (u4(o + 4) shl 32)
    fun str(o: Int, len: Int): String {
        var end = o
        while (end < o + len && end < b.size && b[end] != 0.toByte()) end++
        return String(b, o, end - o, Charsets.US_ASCII)
    }
}

/** Little-endian binary writer. */
class LeWriter {
    private val buf = java.io.ByteArrayOutputStream()
    fun u1(v: Int) = apply { buf.write(v and 0xFF) }
    fun u2(v: Int) = apply { u1(v); u1(v shr 8) }
    fun u4(v: Long) = apply { u2((v and 0xFFFF).toInt()); u2(((v shr 16) and 0xFFFF).toInt()) }
    fun i4(v: Int) = u4(v.toLong() and 0xFFFFFFFFL)
    fun u8(v: Long) = apply { u4(v and 0xFFFFFFFFL); u4((v ushr 32) and 0xFFFFFFFFL) }
    fun bytes(b: ByteArray) = apply { buf.write(b) }
    fun sized(v: Long, n: Int) = apply { for (i in 0 until n) u1(((v ushr (8 * i)) and 0xFF).toInt()) }
    fun toByteArray(): ByteArray = buf.toByteArray()
}
