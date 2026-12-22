package io.zenithgnss.io

import io.zenithgnss.core.cfg.CfgCodec
import io.zenithgnss.core.cfg.ConfigKeys
import io.zenithgnss.core.cfg.keySize
import io.zenithgnss.core.ubx.LeReader
import io.zenithgnss.core.ubx.LeWriter
import io.zenithgnss.core.ubx.StreamParser
import io.zenithgnss.core.ubx.Packet
import io.zenithgnss.core.ubx.Ubx
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.math.sin

/**
 * A virtual ZED-F9P for trying the UI without a receiver. It produces real UBX frames
 * and answers CFG-VALGET/VALSET, so the whole app pipeline is exercised.
 * Scenario: 3D → RTK float → RTK fixed, with an occasional short jamming burst.
 */
class Simulator : Transport {
    override val name = "Demo receiver · virtual ZED-F9P"

    private val rnd = Random(42)
    @Volatile private var running = false
    private var thread: Thread? = null
    private lateinit var sink: (ByteArray, Int) -> Unit
    private val cfg = java.util.concurrent.ConcurrentHashMap<Long, Long>()
    private val inbound = StreamParser { p -> if (p is Packet.Ubx) handle(p.frame.cls, p.frame.id, p.frame.payload) }
    private var rtcmBytes = 0L

    private data class Sv(val gnss: Int, val sv: Int, var az: Double, var el: Double, val dAz: Double, val dEl: Double, val l2: Boolean)

    private val svs = buildList {
        fun add(g: Int, ids: List<Int>, l2: Boolean = true) = ids.forEach { add(Sv(g, it, rnd.nextDouble(360.0), rnd.nextDouble(5.0, 85.0), rnd.nextDouble(-.02, .02), rnd.nextDouble(-.01, .01), l2)) }
        add(0, listOf(2, 5, 7, 9, 13, 15, 18, 20, 29, 30))
        add(6, listOf(1, 7, 8, 15, 16, 22))
        add(2, listOf(3, 5, 8, 13, 15, 26, 27, 30))
        add(3, listOf(6, 11, 19, 21, 24, 26, 29, 35))
        add(1, listOf(123, 136), l2 = false)
    }

    init {
        // Default settings (close to ZED-F9P HPG 1.32 factory values)
        ConfigKeys.all.forEach { cfg[it.id] = 0 }
        mapOf(
            "CFG-RATE-MEAS" to 1000L, "CFG-RATE-NAV" to 1L, "CFG-RATE-TIMEREF" to 1L, "CFG-NAVSPG-DYNMODEL" to 0L,
            "CFG-NAVSPG-FIXMODE" to 3L, "CFG-NAVSPG-INFIL_MINELEV" to 10L, "CFG-NAVSPG-INFIL_MINCNO" to 6L,
            "CFG-NAVSPG-INFIL_MINSVS" to 3L, "CFG-NAVSPG-INFIL_MAXSVS" to 32L, "CFG-NAVSPG-OUTFIL_PDOP" to 250L,
            "CFG-NAVSPG-OUTFIL_PACC" to 100L, "CFG-NAVHPG-DGNSSMODE" to 3L, "CFG-UART1-BAUDRATE" to 38400L,
            "CFG-UART2-BAUDRATE" to 38400L, "CFG-TMODE-SVIN_MIN_DUR" to 60L, "CFG-TMODE-SVIN_ACC_LIMIT" to 500000L,
            "CFG-TMODE-POS_TYPE" to 0L,
        ).forEach { (k, v) -> ConfigKeys.byName(k)?.let { cfg[it.id] = v } }
        ConfigKeys.all.filter { it.name.startsWith("CFG-SIGNAL") || it.name.contains("PROT-") }.forEach { cfg[it.id] = 1 }
        listOf("NAV_PVT", "NAV_HPPOSLLH", "NAV_SAT", "NAV_SIG", "NAV_DOP", "MON_RF", "RXM_RTCM").forEach { m ->
            ConfigKeys.byName("CFG-MSGOUT-UBX_${m}_USB")?.let { cfg[it.id] = 1 }
        }
    }

    override fun start(onData: (ByteArray, Int) -> Unit, onError: (String) -> Unit) {
        sink = onData
        running = true
        thread = Thread({
            var t = 0
            val t0 = System.currentTimeMillis()
            while (running) try {
                val rateMs = (cfg[0x30210001L] ?: 1000L).coerceIn(50L, 10000L)
                epoch(t++, (System.currentTimeMillis() - t0) / 1000.0)
                Thread.sleep(rateMs)
            } catch (_: InterruptedException) {
                break
            }
        }, "demo").apply { isDaemon = true; start() }
    }

    private fun emit(b: ByteArray) = synchronized(this) { if (running) sink(b, b.size) }

    private fun on(msg: String) = (cfg[ConfigKeys.byName("CFG-MSGOUT-UBX_${msg}_USB")?.id ?: 0L] ?: 0L) > 0L

    private fun epoch(n: Int, sec: Double) {
        val iTow = (345600000L + (sec * 1000).toLong())
        val stage = when { sec < 6 -> 0; sec < 18 -> 1; sec < 35 -> 2; else -> 3 } // 0: 3D, 1: DGNSS, 2: float, 3: fixed
        val jam = (sec.toInt() % 90) in 70..77
        svs.forEach { it.az = (it.az + it.dAz + 360) % 360; it.el = (it.el + it.dEl).coerceIn(2.0, 88.0) }

        val sigma = when (stage) { 0 -> 1.2; 1 -> 0.45; 2 -> 0.12; else -> 0.008 } * (if (jam) 2.5 else 1.0)
        val lat = 39.9254321 + rnd.nextGaussian() * sigma / 111000
        val lon = 32.8369876 + rnd.nextGaussian() * sigma / 85300
        val h = 938.512 + rnd.nextGaussian() * sigma * 1.6
        val carr = when (stage) { 2 -> 1; 3 -> 2; else -> 0 }
        val visible = svs.filter { it.el > 0 }
        val used = visible.count { it.el > 10 }

        if (on("NAV_PVT")) emit(Ubx.frame(1, 0x07, pvt(iTow, lat, lon, h, sigma, carr, stage >= 1, used)))
        if (on("NAV_HPPOSLLH")) emit(Ubx.frame(1, 0x14, hp(iTow, lat, lon, h, sigma)))
        if (on("NAV_DOP")) emit(Ubx.frame(1, 0x04, LeWriter().u4(iTow).u2(142).u2(118).u2(71).u2(98).u2(66).u2(51).u2(42).toByteArray()))
        if (on("NAV_SAT")) emit(Ubx.frame(1, 0x35, sat(iTow, visible, jam)))
        if (on("NAV_SIG")) emit(Ubx.frame(1, 0x43, sig(iTow, visible, jam, stage)))
        if (on("MON_RF")) emit(Ubx.frame(0x0A, 0x38, rf(jam)))
        if (stage >= 1 && on("RXM_RTCM")) listOf(1005, 1074, 1084, 1094, 1124).forEach { emit(Ubx.frame(2, 0x32, LeWriter().u1(2).u1(2).u2(0).u2(0).u2(it).toByteArray())) }
        if ((cfg[ConfigKeys.byName("CFG-TMODE-MODE")!!.id] ?: 0L) == 1L) emit(Ubx.frame(1, 0x3B, svin(iTow, sec)))
    }

    private fun pvt(iTow: Long, lat: Double, lon: Double, h: Double, sigma: Double, carr: Int, diff: Boolean, used: Int): ByteArray {
        val now = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
        val flags = 1 or (if (diff) 2 else 0) or (carr shl 6)
        return LeWriter().u4(iTow)
            .u2(now.get(java.util.Calendar.YEAR)).u1(now.get(java.util.Calendar.MONTH) + 1).u1(now.get(java.util.Calendar.DAY_OF_MONTH))
            .u1(now.get(java.util.Calendar.HOUR_OF_DAY)).u1(now.get(java.util.Calendar.MINUTE)).u1(now.get(java.util.Calendar.SECOND))
            .u1(0x37).u4(22).i4(now.get(java.util.Calendar.MILLISECOND) * 1_000_000)
            .u1(3).u1(flags).u1(0xE0).u1(used)
            .i4((lon * 1e7).roundToInt()).i4((lat * 1e7).roundToInt()).i4((h * 1000).roundToInt()).i4(((h - 36.4) * 1000).roundToInt())
            .u4((sigma * 1400).toLong()).u4((sigma * 2100).toLong())
            .i4(rnd.nextInt(-8, 8)).i4(rnd.nextInt(-8, 8)).i4(rnd.nextInt(-8, 8)).i4(rnd.nextInt(0, 12)).i4(0)
            .u4(60).u4(18000000).u2(118).u2(if (diff) 2 else 0).u4(0).i4(0).u2(0).u2(0)
            .toByteArray()
    }

    private fun hp(iTow: Long, lat: Double, lon: Double, h: Double, sigma: Double): ByteArray {
        val lonI = (lon * 1e7).toLong(); val latI = (lat * 1e7).toLong(); val hMm = (h * 1000).toLong()
        return LeWriter().u1(0).u1(0).u1(0).u1(0).u4(iTow)
            .i4(lonI.toInt()).i4(latI.toInt()).i4(hMm.toInt()).i4((hMm - 36400).toInt())
            .u1(((lon * 1e9).roundToLong() - lonI * 100).toInt()).u1(((lat * 1e9).roundToLong() - latI * 100).toInt())
            .u1(((h * 10000).roundToLong() - hMm * 10).toInt()).u1(((h * 10000).roundToLong() - hMm * 10).toInt())
            .u4((sigma * 14000).toLong()).u4((sigma * 21000).toLong()).toByteArray()
    }

    private fun Double.roundToLong() = Math.round(this)

    private fun cnoOf(s: Sv, jam: Boolean, band: Int): Int {
        val base = 28 + 22 * sin(Math.toRadians(s.el)) - (if (band == 2) 4 else 0)
        return (base + rnd.nextGaussian() * 1.2 - (if (jam) 9 else 0)).roundToInt().coerceIn(0, 55)
    }

    private fun sat(iTow: Long, v: List<Sv>, jam: Boolean): ByteArray {
        val w = LeWriter().u4(iTow).u1(1).u1(v.size).u2(0)
        v.forEach { s ->
            val used = s.el > 10
            val q = if (used) 7 else 4
            val flags = q or (if (used) 8 else 0) or (1 shl 4) or (if (used && s.gnss != 1) 0x40 else 0) or 0x800
            w.u1(s.gnss).u1(s.sv).u1(cnoOf(s, jam, 1)).u1(s.el.roundToInt()).u2(s.az.roundToInt()).u2(rnd.nextInt(-15, 15)).u4(flags.toLong())
        }
        return w.toByteArray()
    }

    private fun sig(iTow: Long, v: List<Sv>, jam: Boolean, stage: Int): ByteArray {
        val sigs = ArrayList<Triple<Sv, Int, Int>>()
        v.forEach { s ->
            val ids = when (s.gnss) { 0 -> listOf(0, 3); 2 -> listOf(0, 6); 3 -> listOf(0, 2); 6 -> listOf(0, 2); else -> listOf(0) }
            ids.forEachIndexed { i, id -> if (i == 0 || s.l2) sigs += Triple(s, id, if (i == 0) 1 else 2) }
        }
        val w = LeWriter().u4(iTow).u1(0).u1(sigs.size).u2(0)
        sigs.forEach { (s, id, band) ->
            val used = s.el > 10
            val flags = 1 or (if (used) 8 else 0) or (if (used && stage >= 2) 0x10 else 0) or (if (used) 0x20 else 0) or (if (used && stage >= 1) 0x40 else 0)
            w.u1(s.gnss).u1(s.sv).u1(id).u1(0).u2(rnd.nextInt(-10, 10)).u1(cnoOf(s, jam, band)).u1(if (used) 7 else 4)
                .u1(if (stage >= 1) 1 else 0).u1(if (stage >= 1) 0 else 1).u2(flags).u4(0)
        }
        return w.toByteArray()
    }

    private fun rf(jam: Boolean): ByteArray {
        val w = LeWriter().u1(0).u1(2).u2(0)
        for (b in 0..1) {
            val jamInd = if (jam) rnd.nextInt(95, 140) else rnd.nextInt(6, 16)
            w.u1(b).u1(if (jam) 2 else 1).u1(2).u1(1).u4(0).u4(0)
                .u2(80 + rnd.nextInt(10)).u2(if (jam) 2100 else 5600 + rnd.nextInt(200)).u1(jamInd)
                .u1(rnd.nextInt(-3, 3)).u1(140 + rnd.nextInt(10)).u1(rnd.nextInt(-3, 3)).u1(140 + rnd.nextInt(10))
                .u1(0).u1(0).u1(0)
        }
        return w.toByteArray()
    }

    private var svinStart = -1.0
    private fun svin(iTow: Long, sec: Double): ByteArray {
        if (svinStart < 0) svinStart = sec
        val dur = (sec - svinStart).toLong()
        val minDur = cfg[ConfigKeys.byName("CFG-TMODE-SVIN_MIN_DUR")!!.id] ?: 60L
        val limit = cfg[ConfigKeys.byName("CFG-TMODE-SVIN_ACC_LIMIT")!!.id] ?: 50000L
        val acc = (30000.0 / (1 + dur / 8.0)).toLong()
        val valid = dur >= minDur && acc <= limit
        return LeWriter().u1(0).u1(0).u2(0).u4(iTow).u4(dur)
            .i4(411932154).i4(265621847).i4(408113246).u1(12).u1(-7).u1(3).u1(0)
            .u4(acc).u4(dur).u1(if (valid) 1 else 0).u1(if (valid) 0 else 1).u2(0).toByteArray()
    }

    override fun write(data: ByteArray) {
        // Count RTCM corrections, handle UBX commands
        rtcmBytes += data.size
        inbound.feed(data)
    }

    private fun handle(cls: Int, id: Int, p: ByteArray) {
        val r = LeReader(p)
        when {
            cls == Ubx.CFG && id == CfgCodec.VALGET -> {
                val layer = r.u1(1)
                val pos = r.u2(2)
                val keys = (4 until p.size step 4).map { r.u4(it) }
                val values = if (keys == listOf(CfgCodec.ALL_KEYS)) cfg.entries.sortedBy { it.key }.map { it.key to it.value }
                else keys.mapNotNull { k ->
                    if (k and 0xFFF == 0xFFFL) cfg.entries.filter { (it.key and 0x0FFF0000) == (k and 0x0FFF0000) }.map { it.key to it.value }
                    else cfg[k]?.let { listOf(k to it) }
                }.flatten()
                val page = values.drop(pos).take(CfgCodec.MAX_PER_MSG)
                if (page.isEmpty()) { ack(cls, id, false); return }
                val w = LeWriter().u1(1).u1(layer).u2(pos)
                page.forEach { (k, v) -> w.u4(k).sized(v, keySize(k)) }
                emit(Ubx.frame(Ubx.CFG, CfgCodec.VALGET, w.toByteArray()))
                ack(cls, id, true)
            }
            cls == Ubx.CFG && id == CfgCodec.VALSET -> {
                val layers = r.u1(1)
                var o = 4
                while (o + 4 <= p.size) {
                    val k = r.u4(o); o += 4
                    val n = keySize(k)
                    val v = when (n) { 1 -> r.u1(o).toLong(); 2 -> r.u2(o).toLong(); 4 -> r.u4(o); else -> r.u8(o) }
                    o += n
                    if (layers and 1 != 0) cfg[k] = v
                }
                if ((cfg[ConfigKeys.byName("CFG-TMODE-MODE")!!.id] ?: 0L) != 1L) svinStart = -1.0
                ack(cls, id, true)
            }
            cls == Ubx.CFG -> ack(cls, id, true)
            cls == Ubx.MON && id == 0x04 -> {
                val w = LeWriter()
                fun s(t: String, n: Int) = w.bytes(t.toByteArray().copyOf(n))
                s("EXT CORE 1.00 (sim)", 30); s("00190000", 10)
                listOf("ROM BASE 0x118B2060", "FWVER=HPG 1.32", "PROTVER=27.31", "MOD=ZED-F9P", "GPS;GLO;GAL;BDS", "SBAS;QZSS").forEach { s(it, 30) }
                emit(Ubx.frame(Ubx.MON, 0x04, w.toByteArray()))
            }
        }
    }

    private fun ack(cls: Int, id: Int, ok: Boolean) = emit(Ubx.frame(Ubx.ACK, if (ok) 1 else 0, byteArrayOf(cls.toByte(), id.toByte())))

    override fun close() { running = false; thread?.interrupt() }

}

/** Standard normal random number (Box-Muller). */
private fun Random.nextGaussian(): Double {
    val u = nextDouble().coerceAtLeast(1e-12)
    return kotlin.math.sqrt(-2 * kotlin.math.ln(u)) * kotlin.math.cos(2 * Math.PI * nextDouble())
}
