package io.zenithgnss.core.fw

/**
 * u-blox flash database (flash.xml, shipped with u-center). The user supplies it; the app bundles no u-blox data.
 * Format and FIS fields ported from github.com/stevenlovegrove/ubx-fwupdate (MIT) flashdb.rs.
 */
class FlashDb(val fisVersion: Long, val revision: Long, val devices: List<Device>, val cmdsets: List<Cmdset>) {

    data class Device(
        val jedec: Long, val cmdset: String, val sectorSize: Long?, val sectorCount: Long?,
        val supply: String?, val cfg: Long?, val minEraseSuspend: Long?,
    )

    class Cmdset(val name: String, val length: Int, val code: ByteArray)

    class Fis(val device: Device, val header: ByteArray, val sectorSize: Long, val sectorCount: Long)

    fun fisFor(man: Int, dev: Int): Fis {
        val key = ((man.toLong() and 0xFF) shl 16) or (dev.toLong() and 0xFFFF)
        val d = devices.firstOrNull { it.jedec == key }
            ?: throw FwException("Flash chip 0x%06X is not in flash.xml".format(key))
        val cs = cmdsets.firstOrNull { it.name == d.cmdset } ?: throw FwException("flash.xml: cmdset ${d.cmdset} missing")
        val full = cs.code.copyOf()
        fun put(word: Int, v: Long) { for (i in 0 until 4) full[4 * word + i] = ((v ushr (8 * i)) and 0xFF).toByte() }
        fun get(word: Int): Long = (0 until 4).fold(0L) { acc, i -> acc or ((full[4 * word + i].toLong() and 0xFF) shl (8 * i)) }
        val jedec = (man.toLong() and 0xFF) or (((dev.toLong() shr 8) and 0xFF) shl 8) or ((dev.toLong() and 0xFF) shl 16)
        put(1, jedec)
        d.sectorSize?.let { put(2, it) }
        d.sectorCount?.let { put(3, it) }
        when (d.supply) {
            null -> {}
            "3V" -> put(4, 2)
            "1.8V" -> put(4, 1)
            else -> throw FwException("flash.xml: unknown supply ${d.supply}")
        }
        d.cfg?.let { put(5, it) }
        d.minEraseSuspend?.let { put(6, it) }
        put(15, revision)
        val ss = get(2); val sc = get(3)
        if (ss < 256 || ss and (ss - 1) != 0L) throw FwException("flash.xml: sector size $ss")
        return Fis(d, full.copyOf(FIS_HEADER_LEN), ss, sc)
    }

    companion object {
        const val FIS_HEADER_LEN = 72

        private fun num(s: String): Long {
            val t = s.trim().trimEnd('/')
            return if (t.startsWith("0x", true)) t.substring(2).toLong(16) else t.toLong()
        }

        private fun attr(tag: String, name: String): String? =
            Regex("""\b$name\s*=\s*"([^"]*)"""").find(tag)?.groupValues?.get(1)

        private fun child(body: String, name: String): Long? =
            Regex("""<$name>\s*([^<]*?)\s*</$name>""").find(body)?.groupValues?.get(1)?.let(::num)

        /** Lightweight parser: flash.xml is simple and flat (no external DTD is loaded). */
        fun parse(xml: String): FlashDb {
            val text = xml.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
            val root = Regex("""<flash\b([^>]*)>""").find(text) ?: throw FwException("flash.xml: no <flash> root")
            val fisVersion = attr(root.value, "fisVersion")?.let(::num) ?: 0
            val revision = attr(root.value, "revision")?.let { Regex("\\d+").find(it)?.value?.toLong() } ?: 0
            val devices = ArrayList<Device>()
            Regex("""<category\b([^>]*)>(.*?)</category>""", RegexOption.DOT_MATCHES_ALL).findAll(text).forEach { cat ->
                val ctag = cat.groupValues[1]
                val ccmd = attr(ctag, "cmd") ?: throw FwException("flash.xml: <category> without cmd")
                // Category-level fields: the body with device elements removed
                val devRe = Regex("""<device\b([^>]*?)(/>|>(.*?)</device>)""", RegexOption.DOT_MATCHES_ALL)
                val catBody = devRe.replace(cat.groupValues[2], "")
                devRe.findAll(cat.groupValues[2]).forEach { dm ->
                    val dtag = dm.groupValues[1]
                    val dbody = dm.groupValues[3]
                    val j = attr(dtag, "jedec") ?: throw FwException("flash.xml: <device> without jedec")
                    devices += Device(
                        jedec = j.trim().removePrefix("0").trimStart('x', 'X').toLong(16),
                        cmdset = attr(dtag, "cmd") ?: ccmd,
                        sectorSize = child(dbody, "sectorSize") ?: child(catBody, "sectorSize"),
                        sectorCount = child(dbody, "sectorCount") ?: child(catBody, "sectorCount"),
                        supply = attr(dtag, "supply") ?: attr(ctag, "supply"),
                        cfg = child(dbody, "cfg") ?: child(catBody, "cfg"),
                        minEraseSuspend = child(dbody, "minEraseSuspend") ?: child(catBody, "minEraseSuspend"),
                    )
                }
            }
            val cmdsets = Regex("""<cmdset\b([^>]*)>(.*?)</cmdset>""", RegexOption.DOT_MATCHES_ALL).findAll(text).map { m ->
                val name = attr(m.groupValues[1], "name") ?: throw FwException("flash.xml: <cmdset> without name")
                val body = m.groupValues[2]
                val length = child(body, "length")?.toInt() ?: throw FwException("cmdset $name: no length")
                val hex = Regex("""<code>(.*?)</code>""", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1)
                    ?.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' } ?: throw FwException("cmdset $name: no code")
                if (hex.length % 2 != 0) throw FwException("cmdset $name: odd hex")
                val code = ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
                if (code.size < FIS_HEADER_LEN || code.size > length) throw FwException("cmdset $name: code of ${code.size} bytes")
                val declared = ((code[2].toInt() and 0xFF) or ((code[3].toInt() and 0xFF) shl 8))
                if (declared != code.size) throw FwException("cmdset $name: header says $declared bytes, code is ${code.size}")
                Cmdset(name, length, code)
            }.toList()
            if (devices.isEmpty() || cmdsets.isEmpty()) throw FwException("flash.xml: no devices or no cmdsets")
            return FlashDb(fisVersion, revision, devices, cmdsets)
        }
    }
}

class FwException(msg: String) : Exception(msg)
