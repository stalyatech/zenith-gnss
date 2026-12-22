package io.zenithgnss.core.ubx

enum class Gnss(val id: Int, val code: String, val label: String) {
    GPS(0, "G", "GPS"), SBAS(1, "S", "SBAS"), GALILEO(2, "E", "Galileo"), BEIDOU(3, "C", "BeiDou"),
    IMES(4, "I", "IMES"), QZSS(5, "J", "QZSS"), GLONASS(6, "R", "GLONASS"), NAVIC(7, "N", "NavIC");

    companion object {
        fun of(id: Int) = entries.firstOrNull { it.id == id } ?: GPS
    }
}

/** Signal ID -> name (u-blox F9 interface description, "Signal identifiers"). */
fun signalName(gnssId: Int, sigId: Int): String = when (gnssId) {
    0 -> when (sigId) { 0 -> "L1C/A"; 3 -> "L2CL"; 4 -> "L2CM"; 6 -> "L5I"; 7 -> "L5Q"; else -> "s$sigId" }
    1 -> "L1C/A"
    2 -> when (sigId) { 0 -> "E1C"; 1 -> "E1B"; 3 -> "E5aI"; 4 -> "E5aQ"; 5 -> "E5bI"; 6 -> "E5bQ"; else -> "s$sigId" }
    3 -> when (sigId) { 0 -> "B1I D1"; 1 -> "B1I D2"; 2 -> "B2I D1"; 3 -> "B2I D2"; 5 -> "B1C"; 7 -> "B2a"; else -> "s$sigId" }
    5 -> when (sigId) { 0 -> "L1C/A"; 1 -> "L1S"; 4 -> "L2CM"; 5 -> "L2CL"; 8 -> "L5I"; 9 -> "L5Q"; else -> "s$sigId" }
    6 -> when (sigId) { 0 -> "L1OF"; 2 -> "L2OF"; else -> "s$sigId" }
    else -> "s$sigId"
}

/** Signal band: 1 = L1/E1/B1, 2 = L2/E5b/B2, 5 = L5/E5a/B2a */
fun signalBand(gnssId: Int, sigId: Int): Int = when (gnssId) {
    0 -> when (sigId) { 0 -> 1; 3, 4 -> 2; else -> 5 }
    2 -> when (sigId) { 0, 1 -> 1; 5, 6 -> 2; else -> 5 }
    3 -> when (sigId) { 0, 1, 5 -> 1; 2, 3 -> 2; else -> 5 }
    5 -> when (sigId) { 0, 1 -> 1; 4, 5 -> 2; else -> 5 }
    6 -> if (sigId == 0) 1 else 2
    else -> 1
}

enum class Carrier { NONE, FLOAT, FIXED }

data class NavPvt(
    val iTow: Long,
    val year: Int, val month: Int, val day: Int, val hour: Int, val min: Int, val sec: Int,
    val nano: Int, val validDate: Boolean, val validTime: Boolean, val tAccNs: Long,
    val fixType: Int, val gnssFixOk: Boolean, val diffSoln: Boolean, val carrier: Carrier,
    val numSv: Int,
    val lat: Double, val lon: Double, val height: Double, val hMsl: Double,
    val hAcc: Double, val vAcc: Double,
    val velN: Double, val velE: Double, val velD: Double, val gSpeed: Double, val headMot: Double,
    val sAcc: Double, val pDop: Double, val corrAgeCode: Int,
) {
    companion object {
        fun parse(r: LeReader): NavPvt? {
            if (r.size < 92) return null
            val valid = r.u1(11)
            val flags = r.u1(21)
            return NavPvt(
                iTow = r.u4(0),
                year = r.u2(4), month = r.u1(6), day = r.u1(7), hour = r.u1(8), min = r.u1(9), sec = r.u1(10),
                nano = r.i4(16), validDate = valid and 1 != 0, validTime = valid and 2 != 0, tAccNs = r.u4(12),
                fixType = r.u1(20), gnssFixOk = flags and 1 != 0, diffSoln = flags and 2 != 0,
                carrier = when ((flags shr 6) and 3) { 1 -> Carrier.FLOAT; 2 -> Carrier.FIXED; else -> Carrier.NONE },
                numSv = r.u1(23),
                lon = r.i4(24) * 1e-7, lat = r.i4(28) * 1e-7, height = r.i4(32) / 1000.0, hMsl = r.i4(36) / 1000.0,
                hAcc = r.u4(40) / 1000.0, vAcc = r.u4(44) / 1000.0,
                velN = r.i4(48) / 1000.0, velE = r.i4(52) / 1000.0, velD = r.i4(56) / 1000.0,
                gSpeed = r.i4(60) / 1000.0, headMot = r.i4(64) * 1e-5, sAcc = r.u4(68) / 1000.0,
                pDop = r.u2(76) * 0.01, corrAgeCode = (r.u2(78) shr 1) and 0x0F,
            )
        }

        /** Maps flags3.lastCorrectionAge to its upper bound in seconds (null = none). */
        fun corrAgeLimit(code: Int): Int? = when (code) {
            1 -> 1; 2 -> 2; 3 -> 5; 4 -> 10; 5 -> 15; 6 -> 20; 7 -> 30; 8 -> 45; 9 -> 60; 10 -> 90; 11 -> 120; 12 -> 999
            else -> null
        }
    }
}

data class NavHpPos(val lat: Double, val lon: Double, val height: Double, val hMsl: Double, val hAcc: Double, val vAcc: Double, val valid: Boolean) {
    companion object {
        fun parse(r: LeReader): NavHpPos? {
            if (r.size < 36) return null
            return NavHpPos(
                lon = r.i4(8) * 1e-7 + r.i1(24) * 1e-9,
                lat = r.i4(12) * 1e-7 + r.i1(25) * 1e-9,
                height = r.i4(16) / 1000.0 + r.i1(26) / 10000.0,
                hMsl = r.i4(20) / 1000.0 + r.i1(27) / 10000.0,
                hAcc = r.u4(28) / 10000.0, vAcc = r.u4(32) / 10000.0,
                valid = r.u1(3) and 1 == 0,
            )
        }
    }
}

data class NavDop(val g: Double, val p: Double, val t: Double, val v: Double, val h: Double, val n: Double, val e: Double) {
    companion object {
        fun parse(r: LeReader): NavDop? = if (r.size < 18) null else
            NavDop(r.u2(4) * .01, r.u2(6) * .01, r.u2(8) * .01, r.u2(10) * .01, r.u2(12) * .01, r.u2(14) * .01, r.u2(16) * .01)
    }
}

data class SatInfo(
    val gnss: Gnss, val svId: Int, val cno: Int, val elev: Int, val azim: Int, val prRes: Double,
    val quality: Int, val used: Boolean, val health: Int, val diffCorr: Boolean, val ephAvail: Boolean,
) {
    val key get() = gnss.id * 256 + svId
    val label get() = gnss.code + svId.toString().padStart(2, '0')
}

object NavSat {
    fun parse(r: LeReader): List<SatInfo> {
        if (r.size < 8) return emptyList()
        val n = r.u1(5)
        return (0 until n).mapNotNull { i ->
            val o = 8 + 12 * i
            if (o + 12 > r.size) return@mapNotNull null
            val f = r.u4(o + 8).toInt()
            SatInfo(
                gnss = Gnss.of(r.u1(o)), svId = r.u1(o + 1), cno = r.u1(o + 2), elev = r.i1(o + 3), azim = r.i2(o + 4),
                prRes = r.i2(o + 6) / 10.0, quality = f and 7, used = f and 8 != 0, health = (f shr 4) and 3,
                diffCorr = f and 0x40 != 0, ephAvail = f and 0x800 != 0,
            )
        }
    }
}

data class SigInfo(
    val gnss: Gnss, val svId: Int, val sigId: Int, val freqId: Int, val prRes: Double, val cno: Int,
    val quality: Int, val corrSource: Int, val health: Int, val prUsed: Boolean, val crUsed: Boolean, val doUsed: Boolean,
    val corrUsed: Boolean,
) {
    val name get() = signalName(gnss.id, sigId)
    val band get() = signalBand(gnss.id, sigId)
    val satKey get() = gnss.id * 256 + svId
}

object NavSig {
    fun parse(r: LeReader): List<SigInfo> {
        if (r.size < 8) return emptyList()
        val n = r.u1(5)
        return (0 until n).mapNotNull { i ->
            val o = 8 + 16 * i
            if (o + 16 > r.size) return@mapNotNull null
            val f = r.u2(o + 10)
            SigInfo(
                gnss = Gnss.of(r.u1(o)), svId = r.u1(o + 1), sigId = r.u1(o + 2), freqId = r.u1(o + 3),
                prRes = r.i2(o + 4) / 10.0, cno = r.u1(o + 6), quality = r.u1(o + 7), corrSource = r.u1(o + 8),
                health = f and 3, prUsed = f and 8 != 0, crUsed = f and 0x10 != 0, doUsed = f and 0x20 != 0,
                corrUsed = f and (0x40 or 0x80 or 0x100) != 0,
            )
        }
    }
}

data class RfBlock(
    val blockId: Int, val jammingState: Int, val antStatus: Int, val antPower: Int,
    val noisePerMs: Int, val agcCnt: Int, val jamInd: Int, val ofsI: Int, val magI: Int, val ofsQ: Int, val magQ: Int,
) {
    val agcPercent get() = agcCnt * 100.0 / 8191.0
    val antStatusText get() = when (antStatus) { 0 -> "INIT"; 2 -> "OK"; 3 -> "SHORT"; 4 -> "OPEN"; else -> "UNKNOWN" }
    val jammingText get() = when (jammingState) { 1 -> "CLEAN"; 2 -> "WARNING"; 3 -> "CRITICAL"; else -> "UNKNOWN" }
    val bandLabel get() = when (blockId) { 0 -> "L1 block"; 1 -> "L2/L5 block"; else -> "Block $blockId" }
}

object MonRf {
    fun parse(r: LeReader): List<RfBlock> {
        if (r.size < 4) return emptyList()
        val n = r.u1(1)
        return (0 until n).mapNotNull { i ->
            val o = 4 + 24 * i
            if (o + 24 > r.size) return@mapNotNull null
            RfBlock(
                blockId = r.u1(o), jammingState = r.u1(o + 1) and 3, antStatus = r.u1(o + 2), antPower = r.u1(o + 3),
                noisePerMs = r.u2(o + 12), agcCnt = r.u2(o + 14), jamInd = r.u1(o + 16),
                ofsI = r.i1(o + 17), magI = r.u1(o + 18), ofsQ = r.i1(o + 19), magQ = r.u1(o + 20),
            )
        }
    }
}

data class MonVer(val sw: String, val hw: String, val ext: List<String>) {
    val firmware get() = ext.firstOrNull { it.startsWith("FWVER=") }?.removePrefix("FWVER=")
    val module get() = ext.firstOrNull { it.startsWith("MOD=") }?.removePrefix("MOD=")
    val protocol get() = ext.firstOrNull { it.startsWith("PROTVER=") }?.removePrefix("PROTVER=")

    companion object {
        fun parse(r: LeReader): MonVer? {
            if (r.size < 40) return null
            val ext = (40 until r.size step 30).filter { it + 30 <= r.size }.map { r.str(it, 30) }
            return MonVer(r.str(0, 30), r.str(30, 10), ext)
        }
    }
}

data class NavSvin(val durS: Long, val meanAccM: Double, val obs: Long, val valid: Boolean, val active: Boolean, val ecef: Triple<Double, Double, Double>) {
    companion object {
        fun parse(r: LeReader): NavSvin? = if (r.size < 40) null else NavSvin(
            durS = r.u4(8), meanAccM = r.u4(28) / 10000.0, obs = r.u4(32), valid = r.u1(36) == 1, active = r.u1(37) == 1,
            ecef = Triple(r.i4(12) / 100.0 + r.i1(24) / 10000.0, r.i4(16) / 100.0 + r.i1(25) / 10000.0, r.i4(20) / 100.0 + r.i1(26) / 10000.0),
        )
    }
}

data class RelPos(val n: Double, val e: Double, val d: Double, val length: Double, val heading: Double, val accLength: Double, val accHeading: Double, val valid: Boolean, val carrier: Carrier) {
    companion object {
        fun parse(r: LeReader): RelPos? {
            if (r.size < 64) return null
            val f = r.u4(60).toInt()
            return RelPos(
                n = r.i4(8) / 100.0 + r.i1(32) / 10000.0, e = r.i4(12) / 100.0 + r.i1(33) / 10000.0,
                d = r.i4(16) / 100.0 + r.i1(34) / 10000.0, length = r.i4(20) / 100.0 + r.i1(35) / 10000.0,
                heading = r.i4(24) * 1e-5, accLength = r.u4(48) / 10000.0, accHeading = r.u4(52) * 1e-5,
                valid = f and 4 != 0,
                carrier = when ((f shr 3) and 3) { 1 -> Carrier.FLOAT; 2 -> Carrier.FIXED; else -> Carrier.NONE },
            )
        }
    }
}

data class RxmRtcm(val crcFailed: Boolean, val used: Int, val refStation: Int, val msgType: Int) {
    companion object {
        fun parse(r: LeReader): RxmRtcm? = if (r.size < 8) null else {
            val f = r.u1(1)
            RxmRtcm(f and 1 != 0, (f shr 1) and 3, r.u2(4), r.u2(6))
        }
    }
}
