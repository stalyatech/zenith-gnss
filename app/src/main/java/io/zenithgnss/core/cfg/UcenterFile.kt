package io.zenithgnss.core.cfg

import io.zenithgnss.core.ubx.MonVer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * u-center configuration files, both kinds:
 *
 *  - u-center 1 "Save configuration" (.txt): one UBX message per line as "NAME - CLS ID LEN_LO LEN_HI PAYLOAD…"
 *    in hex, no sync bytes or checksum. Generation 9 receivers store CFG-VALGET replies, so the file is a
 *    key/value dump of one layer (usually RAM). Older CFG-xxx messages (generation 8) are counted, not applied.
 *  - "Config changes format version 1.0" (u-center 1 Generation 9 config view and u-center 2): a [del] and a
 *    [set] section with lines like "  RAM CFG-RATE-MEAS 0x7d # comment" or "Flash CFG-UART1-BAUDRATE".
 *
 * Our own backup format ("0xKEY NAME VALUE") is read too.
 */
object UcenterFile {

    enum class Kind(val label: String) { UCENTER_DUMP("u-center configuration"), CHANGES("u-center config changes"), ZENITH("Zenith backup") }

    /** Layer bits as in CFG-VALSET / CFG-VALDEL: 1 RAM, 2 BBR, 4 Flash. */
    data class Parsed(
        val kind: Kind,
        val values: Map<Long, Long>,
        val layers: Int,
        val deletes: Map<Long, Int>,
        val unknownNames: List<String>,
        val skippedLegacy: Int,
        val receiver: String?,
    )

    private fun layerBits(name: String): Int? = when (name.lowercase(Locale.ROOT)) {
        "ram" -> 1; "bbr" -> 2; "flash" -> 4; else -> null
    }

    /** VALGET layer code to VALSET bits; a dump of the Default layer (7) is loaded as RAM values. */
    private fun valgetLayerBits(code: Int): Int = when (code) { 1 -> 2; 2 -> 4; else -> 1 }

    private fun parseNumber(s: String): Long? {
        val t = s.trim()
        return when {
            t.startsWith("0x", true) -> t.drop(2).toULongOrNull(16)?.toLong()
            t.startsWith("-") -> t.toLongOrNull()
            else -> t.toULongOrNull()?.toLong()
        }
    }

    fun keyId(name: String): Long? = name.takeIf { it.startsWith("0x", true) }?.drop(2)?.toLongOrNull(16)
        ?: ConfigKeys.idByName(name)

    fun parse(text: String): Parsed {
        val lines = text.lineSequence().map { it.trimEnd() }.toList()
        val body = lines.filter { it.isNotBlank() && !it.trimStart().startsWith("#") }
        return when {
            body.any { it.trim() == "[set]" || it.trim() == "[del]" } -> parseChanges(body)
            body.any { Regex("""^[A-Z]{3}-[A-Z0-9]+ - [0-9A-Fa-f]{2}""").containsMatchIn(it) } -> parseDump(body)
            else -> parseZenith(body)
        }
    }

    private fun parseDump(body: List<String>): Parsed {
        val values = LinkedHashMap<Long, Long>()
        var layers = 0
        var legacy = 0
        var receiver: String? = null
        for (line in body) {
            val name = line.substringBefore(" - ").trim()
            val bytes = line.substringAfter(" - ", "").trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                .mapNotNull { it.toIntOrNull(16) }
            if (bytes.size < 4) continue
            val cls = bytes[0]; val id = bytes[1]
            val len = bytes[2] or (bytes[3] shl 8)
            val p = bytes.drop(4).take(len)
            when {
                cls == 0x06 && id == 0x8B -> {
                    if (p.size < 4) continue
                    val bits = valgetLayerBits(p[1])
                    layers = layers or bits
                    var i = 4
                    while (i + 4 <= p.size) {
                        val key = (p[i].toLong()) or (p[i + 1].toLong() shl 8) or (p[i + 2].toLong() shl 16) or (p[i + 3].toLong() shl 24)
                        val n = keySize(key)
                        if (i + 4 + n > p.size) break
                        var v = 0L
                        for (k in 0 until n) v = v or (p[i + 4 + k].toLong() shl (8 * k))
                        values[key] = v
                        i += 4 + n
                    }
                }
                cls == 0x0A && id == 0x04 -> receiver = MonVer.parse(io.zenithgnss.core.ubx.LeReader(ByteArray(p.size) { p[it].toByte() }))
                    ?.let { listOfNotNull(it.module, it.firmware).joinToString(" ").ifEmpty { it.sw } }
                cls == 0x06 -> if (name != "CFG-VALGET") legacy++
            }
        }
        return Parsed(Kind.UCENTER_DUMP, values, layers.takeIf { it != 0 } ?: 1, emptyMap(), emptyList(), legacy, receiver)
    }

    private fun parseChanges(body: List<String>): Parsed {
        val values = LinkedHashMap<Long, Long>()
        val deletes = LinkedHashMap<Long, Int>()
        val unknown = ArrayList<String>()
        var layers = 0
        var section = ""
        for (raw in body) {
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) continue
            if (line.startsWith("[")) { section = line; continue }
            val parts = line.split(Regex("\\s+"))
            val bits = layerBits(parts[0]) ?: continue
            val name = parts.getOrNull(1) ?: continue
            val key = keyId(name) ?: run { if (name !in unknown) unknown += name; null } ?: continue
            when (section) {
                "[set]" -> {
                    val v = parts.getOrNull(2)?.let(::parseNumber) ?: continue
                    // One value per key: a file normally writes the same value to each layer.
                    if (key !in values || bits == 1) values[key] = v
                    layers = layers or bits
                }
                "[del]" -> deletes[key] = (deletes[key] ?: 0) or bits
            }
        }
        return Parsed(Kind.CHANGES, values, layers.takeIf { it != 0 } ?: 1, deletes, unknown, 0, null)
    }

    private fun parseZenith(body: List<String>): Parsed {
        val values = body.mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+"))
            val key = parts.firstOrNull()?.removePrefix("0x")?.removePrefix("0X")?.toLongOrNull(16) ?: return@mapNotNull null
            val value = parts.lastOrNull()?.let(::parseNumber) ?: return@mapNotNull null
            key to value
        }.toMap()
        return Parsed(Kind.ZENITH, values, 1, emptyMap(), emptyList(), 0, null)
    }

    // ---------------------------------------------------------------- export

    private fun hex(b: List<Int>) = b.joinToString(" ") { "%02X".format(it) }

    private fun monVerPayload(v: MonVer): List<Int> {
        fun str(s: String, n: Int) = s.toByteArray(Charsets.US_ASCII).copyOf(n).map { it.toInt() and 0xFF }
        return str(v.sw, 30) + str(v.hw, 10) + v.ext.flatMap { str(it, 30) }
    }

    /** u-center 1 "Save configuration" file: MON-VER then CFG-VALGET lines of [layer]. Loads in u-center 1. */
    fun exportDump(values: Map<Long, Long>, layer: ReadLayer, version: MonVer?): String = buildString {
        version?.let { val p = monVerPayload(it); append("MON-VER - 0A 04 ${hex(listOf(p.size and 0xFF, p.size shr 8))} ${hex(p)}\r\n") }
        val keys = values.toSortedMap().entries.toList()
        keys.chunked(64).forEachIndexed { i, chunk ->
            val p = ArrayList<Int>()
            val pos = i * 64
            p += listOf(1, layer.code, pos and 0xFF, pos shr 8)
            for ((k, v) in chunk) {
                for (b in 0 until 4) p += ((k ushr (8 * b)) and 0xFF).toInt()
                for (b in 0 until keySize(k)) p += ((v ushr (8 * b)) and 0xFF).toInt()
            }
            append("CFG-VALGET - 06 8B ${hex(listOf(p.size and 0xFF, p.size shr 8))} ${hex(p)}\r\n")
        }
    }

    /** "Config changes format version 1.0": writes [values] to each layer in [layers]. Loads in u-center 1 (Gen 9 config view) and u-center 2. */
    fun exportChanges(values: Map<Long, Long>, layers: Int, appName: String): String = buildString {
        append("# Config changes format version 1.0\r\n")
        append("# created by $appName at ${SimpleDateFormat("HH:mm:ss 'on' EEEE, d MMMM yyyy", Locale.US).format(Date())}\r\n")
        append("[del]\r\n[set]\r\n")
        val names = values.keys.associateWith { ConfigKeys.describe(it).name }
        val w = (names.values.maxOfOrNull { it.length } ?: 20).coerceAtLeast(20)
        for ((k, v) in values.toSortedMap()) {
            for ((bit, ln) in listOf(1 to "  RAM", 2 to "  BBR", 4 to "Flash")) {
                if (layers and bit == 0) continue
                val vs = "0x" + java.lang.Long.toHexString(v)
                append("%s %-${w}s %-20s # write value %d  %s to item id 0x%08x in layer %d\r\n".format(Locale.US, ln, names[k], vs, v, vs, k, when (bit) { 1 -> 0; 2 -> 1; else -> 2 }))
            }
        }
    }
}
