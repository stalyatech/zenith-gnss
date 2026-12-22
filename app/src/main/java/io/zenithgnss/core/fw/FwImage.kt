package io.zenithgnss.core.fw

import java.security.MessageDigest

/**
 * A u-blox F9 firmware file (UBX_F9_100_HPG151_ZED_F9P.<md5>.bin): encrypted content plus a 36-byte
 * "UBFL" trailer. Ported from ubx-fwupdate (MIT) image.rs.
 */
class FwImage private constructor(val bytes: ByteArray, val imageSizes: List<Long>, val md5: String, val name: NameInfo) {

    data class NameInfo(val product: String? = null, val fwver: String? = null, val md5: String? = null)

    companion object {
        const val TRAILER_LEN = 36

        fun parseName(name: String): NameInfo {
            val parts = name.split('.')
            val md5 = parts.firstOrNull { it.length == 32 && it.all { c -> c.isDigit() || c.lowercaseChar() in 'a'..'f' } }?.lowercase()
            val stem = parts[0]
            val product = listOf("ZED_F9P", "ZED_F9T", "ZED_F9R", "NEO_F9P", "ZED_F9H").lastOrNull { stem.contains(it) }
            var fw: String? = null
            for (fam in listOf("HPG", "HPS", "TIM", "HDG", "LAP")) {
                val pos = stem.indexOf(fam)
                if (pos < 0) continue
                val rest = stem.substring(pos + fam.length).trimStart('_')
                if (rest.startsWith("L1L5")) {
                    val d = rest.removePrefix("L1L5").trimStart('_').takeWhile { it.isDigit() }
                    if (d.length == 3) fw = "$fam L1L5 ${d[0]}.${d.substring(1)}"
                } else {
                    val d = rest.takeWhile { it.isDigit() }
                    if (d.length == 3) fw = "$fam ${d[0]}.${d.substring(1)}"
                }
            }
            return NameInfo(product, fw, md5)
        }

        fun parse(bytes: ByteArray, fileName: String): FwImage {
            if (bytes.size < TRAILER_LEN) throw FwException("File too short for a u-blox firmware image")
            val t = bytes.size - TRAILER_LEN
            if (String(bytes, bytes.size - 4, 4, Charsets.US_ASCII) != "UBFL") throw FwException("No UBFL trailer: not a u-blox F9 firmware file")
            fun word(k: Int): Long = (0 until 4).fold(0L) { a, i -> a or ((bytes[t + 4 * k + i].toLong() and 0xFF) shl (8 * i)) }
            val count = word(5).toInt()
            if (count !in 1..3) throw FwException("UBFL trailer: image count $count")
            val sizes = (0 until count).map { word(3 + it) }
            if (sizes.sum() != t.toLong() || sizes.any { it <= 0 }) throw FwException("UBFL trailer: image sizes do not match the file")
            if (bytes.size % 4 != 0) throw FwException("File length is not a multiple of 4")
            val md5 = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
            val name = parseName(fileName)
            if (name.md5 != null && name.md5 != md5) throw FwException("MD5 does not match the one in the file name: the file is damaged or renamed")
            return FwImage(bytes, sizes, md5, name)
        }

        /** Verify sums (UPD-0D): over little-endian 32-bit words, s1 += w; s2 += s1. */
        fun verifySums(b: ByteArray): Pair<Long, Long> {
            require(b.size % 4 == 0)
            var s1 = 0; var s2 = 0
            var i = 0
            while (i < b.size) {
                val w = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8) or ((b[i + 2].toInt() and 0xFF) shl 16) or ((b[i + 3].toInt() and 0xFF) shl 24)
                s1 += w; s2 += s1; i += 4
            }
            return (s1.toLong() and 0xFFFFFFFFL) to (s2.toLong() and 0xFFFFFFFFL)
        }
    }
}
