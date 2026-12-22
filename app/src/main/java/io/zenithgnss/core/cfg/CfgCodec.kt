package io.zenithgnss.core.cfg

import io.zenithgnss.core.ubx.LeReader
import io.zenithgnss.core.ubx.LeWriter
import io.zenithgnss.core.ubx.Ubx

/** Read layer (CFG-VALGET). */
enum class ReadLayer(val code: Int, val label: String) { RAM(0, "RAM"), BBR(1, "BBR"), FLASH(2, "Flash"), DEFAULT(7, "Default") }

/** Write layers (CFG-VALSET bit mask). */
enum class WriteLayers(val mask: Int, val label: String) {
    RAM(0x01, "RAM only"), RAM_BBR(0x03, "RAM + BBR"), ALL(0x07, "RAM + BBR + Flash"), FLASH(0x04, "Flash only");
}

object CfgCodec {
    const val VALSET = 0x8A
    const val VALGET = 0x8B
    const val VALDEL = 0x8C
    const val ALL_KEYS = 0x0FFFFFFFL
    const val MAX_PER_MSG = 64

    fun valGet(layer: ReadLayer, keys: List<Long>, position: Int = 0): ByteArray {
        val w = LeWriter().u1(0).u1(layer.code).u2(position)
        keys.forEach { w.u4(it) }
        return Ubx.frame(Ubx.CFG, VALGET, w.toByteArray())
    }

    /** transaction: 0 = single, 1 = begin, 2 = continue, 3 = apply and end. */
    fun valSet(layers: Int, values: List<Pair<Long, Long>>, transaction: Int = 0): ByteArray {
        val w = LeWriter().u1(if (transaction == 0) 0 else 1).u1(layers).u1(transaction).u1(0)
        values.forEach { (k, v) -> w.u4(k); w.sized(v, keySize(k)) }
        return Ubx.frame(Ubx.CFG, VALSET, w.toByteArray())
    }

    fun valDel(layers: Int, keys: List<Long>): ByteArray {
        val w = LeWriter().u1(0).u1(layers and 0x06).u2(0)
        keys.forEach { w.u4(it) }
        return Ubx.frame(Ubx.CFG, VALDEL, w.toByteArray())
    }

    /** Turns a CFG-VALGET reply into a list of (key, raw value). */
    fun parseValGet(payload: ByteArray): List<Pair<Long, Long>> {
        val r = LeReader(payload)
        val out = ArrayList<Pair<Long, Long>>()
        var o = 4
        while (o + 4 <= r.size) {
            val k = r.u4(o); o += 4
            val n = keySize(k)
            if (o + n > r.size) break
            val v = when (n) { 1 -> r.u1(o).toLong(); 2 -> r.u2(o).toLong(); 4 -> r.u4(o); else -> r.u8(o) }
            out += k to v; o += n
        }
        return out
    }

    /** CFG-CFG: save the RAM settings to the persistent layers. */
    fun saveToFlash(): ByteArray = Ubx.frame(Ubx.CFG, 0x09, LeWriter().u4(0).u4(0xFFFFFFFFL).u4(0).u1(0x17).toByteArray())

    /** CFG-CFG: clear persistent settings and load the defaults. */
    fun factoryDefaults(): ByteArray = Ubx.frame(Ubx.CFG, 0x09, LeWriter().u4(0xFFFFFFFFL).u4(0).u4(0xFFFFFFFFL).u1(0x17).toByteArray())

    enum class Reset(val bbr: Int, val label: String) { HOT(0x0000, "Hot"), WARM(0x0001, "Warm"), COLD(0xFFFF, "Cold") }

    /** CFG-RST: controlled software reset (resetMode 1). */
    fun reset(kind: Reset, hardware: Boolean = false): ByteArray =
        Ubx.frame(Ubx.CFG, 0x04, LeWriter().u2(kind.bbr).u1(if (hardware) 0x04 else 0x01).u1(0).toByteArray())

    fun pollMonVer(): ByteArray = Ubx.frame(Ubx.MON, 0x04)
}
