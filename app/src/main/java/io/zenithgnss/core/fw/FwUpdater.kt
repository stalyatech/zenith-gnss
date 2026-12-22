package io.zenithgnss.core.fw

import io.zenithgnss.core.ubx.LeReader
import io.zenithgnss.core.ubx.MonVer
import io.zenithgnss.core.ubx.Packet
import io.zenithgnss.core.ubx.StreamParser
import io.zenithgnss.core.ubx.Ubx
import io.zenithgnss.core.ubx.UbxFrame

/** Byte link to the receiver. On USB the device disappears and comes back when the receiver resets. */
interface FwLink {
    fun write(b: ByteArray)
    /** Waits at most [timeoutMs]; returns the bytes received or an empty array. */
    fun read(timeoutMs: Long): ByteArray
    /** Reopens after the receiver reset itself; throws if it is not back within [waitMs]. */
    fun reconnect(waitMs: Long)
}

/** Update stages (for progress in the UI). */
enum class FwStage { IDENTIFY, SAFEBOOT, FLASH_ID, ERASE_WRITE, VERIFY, REBOOT, DONE }

data class FwProgress(val stage: FwStage, val message: String, val done: Int = 0, val total: Int = 0)

/**
 * u-blox F9 firmware update, in the order of u-blox's ubxfwupdate.exe (v21.04).
 * The protocol is not published; the sequence and fault handling are ported from
 * github.com/stevenlovegrove/ubx-fwupdate (MIT, Steven Lovegrove). That tool updated a real
 * ZED-F9P over USB from HPG 1.13 to 1.51.
 *
 * If a write is refused or the verify fails, the update stops and the receiver stays in its ROM,
 * where it can be flashed again.
 */
class FwUpdater(private val link: FwLink, private val log: (String) -> Unit, private val progress: (FwProgress) -> Unit) {

    var replyMs = 2000L
    var retries = 3
    var reconnectMs = 15000L
    var romSettleMs = 1050L
    var feedbackMs = 1500L
    var verifyMs = 20000L
    var window = 1

    private val inbox = ArrayDeque<UbxFrame>()
    private val parser = StreamParser { if (it is Packet.Ubx) inbox.addLast(it.frame) }

    // ---------------------------------------------------------------- basic I/O

    private fun send(cls: Int, id: Int, payload: ByteArray = ByteArray(0)) = link.write(Ubx.frame(cls, id, payload))

    private fun next(until: Long): UbxFrame? {
        while (true) {
            inbox.removeFirstOrNull()?.let { return it }
            val now = System.currentTimeMillis()
            if (now >= until) return null
            val b = link.read(minOf(50L, until - now))
            if (b.isNotEmpty()) parser.feed(b)
        }
    }

    private fun drain(ms: Long) {
        val until = System.currentTimeMillis() + ms
        try { while (next(until) != null) { /* drop */ } } catch (_: Exception) { /* a USB drop-out is expected here */ }
    }

    private fun <T> waitFor(timeoutMs: Long, want: (UbxFrame) -> T?): T? {
        val until = System.currentTimeMillis() + timeoutMs
        while (true) {
            val f = next(until) ?: return null
            want(f)?.let { return it }
        }
    }

    private fun UbxFrame.isAckOf(c: Int, i: Int): Boolean? =
        if (cls == Ubx.ACK && payload.size == 2 && (payload[0].toInt() and 0xFF) == c && (payload[1].toInt() and 0xFF) == i) id == 1 else null

    private fun poll(cls: Int, id: Int, payload: ByteArray = ByteArray(0)): ByteArray? {
        repeat(retries) {
            send(cls, id, payload)
            waitFor(replyMs) { f -> if (f.cls == cls && f.id == id) f.payload else null }?.let { return it }
        }
        return null
    }

    private fun pollThenAck(id: Int, payload: ByteArray = ByteArray(0)): ByteArray? {
        repeat(retries) {
            send(UPD, id, payload)
            var reply: ByteArray? = null
            var ack: Boolean? = null
            waitFor(replyMs) { f ->
                if (f.cls == UPD && f.id == id) reply = f.payload
                f.isAckOf(UPD, id)?.let { ack = it }
                if (reply != null && ack != null) Unit else null
            }
            if (ack == false) throw FwException("UPD-%02X was refused (NAK)".format(id))
            reply?.let { return it }
        }
        return null
    }

    private fun monVer(): MonVer {
        val p = poll(Ubx.MON, 0x04) ?: throw FwException("No MON-VER reply")
        return MonVer.parse(LeReader(p)) ?: throw FwException("MON-VER reply malformed")
    }

    // ---------------------------------------------------------------- check

    data class Check(val ok: Boolean, val notes: List<String>, val version: MonVer?)

    /** Read-only pre-check: module, ROM and image compatibility. */
    fun check(image: FwImage, romBases: List<Long> = HPG15_ROM_BASES): Check {
        val notes = ArrayList<String>()
        link.write(TRAINING)
        val v = runCatching { monVer() }.getOrElse { return Check(false, listOf(it.message ?: "No reply"), null) }
        if (v.sw.startsWith("ROM ")) {
            notes += "Receiver is running its ROM (${v.sw}): no firmware in flash, or in safeboot. It can be flashed."
            return Check(true, notes, v)
        }
        var ok = true
        val module = v.module
        if (module != "ZED-F9P") { ok = false; notes += "Receiver reports module '${module ?: "?"}', expected ZED-F9P" }
        image.name.product?.let { if (it.replace('_', '-') != module) { ok = false; notes += "The image is for $it, the receiver is a $module" } }
        val base = romBase(v)
        if (base == null) { ok = false; notes += "MON-VER has no ROM BASE: cannot identify the ROM" }
        else if (base !in romBases) { ok = false; notes += "ROM BASE 0x%08X is not one HPG 1.50/1.51 supports".format(base) }
        else notes += "ROM BASE 0x%08X: supported".format(base)
        if (image.name.fwver?.contains("L1L5") == true) { ok = false; notes += "L1/L5 images are not supported by this updater yet" }
        val have = v.firmware
        val new = image.name.fwver
        if (have != null && new != null) notes += if (have == new) "Already $have (re-flash)" else "$have → $new"
        return Check(ok, notes, v)
    }

    // ---------------------------------------------------------------- update

    private class Pending(val id: Int, val offset: Long, val frame: ByteArray, var sent: Long, var tries: Int, var again: Boolean = false)

    private val pending = ArrayDeque<Pending>()
    private var eraseRefusals = 0

    private fun take(f: UbxFrame) {
        if (f.cls == Ubx.ACK && f.payload.size == 2 && (f.payload[0].toInt() and 0xFF) == UPD) {
            val id = f.payload[1].toInt() and 0xFF
            if (f.id == 0) pending.firstOrNull { it.id == id && !it.again }?.let { p ->
                if (id == UPD_WRITE) throw FwException("The write at 0x%06X was refused (NAK): defect flash?".format(p.offset))
                p.again = true; eraseRefusals++
            }
        } else if (f.cls == UPD && (f.id == UPD_WRITE || f.id == UPD_ERASE) && f.payload.size == 5) {
            val r = LeReader(f.payload)
            val off = r.u4(0)
            val k = pending.indexOfFirst { it.id == f.id && it.offset == off }
            if (k >= 0) {
                if (r.u1(4) == 1) pending.removeAt(k)
                else {
                    if (f.id == UPD_WRITE) throw FwException("The write at 0x%06X failed (status %d): defect flash?".format(off, r.u1(4)))
                    if (!pending[k].again) { pending[k].again = true; eraseRefusals++ }
                }
            }
        }
    }

    private fun pump(until: Long) { while (true) take(next(until) ?: return) }

    private fun service() {
        val due = pending.minOfOrNull { it.sent + feedbackMs } ?: System.currentTimeMillis()
        pump(minOf(due, System.currentTimeMillis() + 20))
        val now = System.currentTimeMillis()
        for (p in pending) {
            if (p.again || now >= p.sent + feedbackMs) {
                val what = if (p.id == UPD_ERASE) "erase" else "write"
                if (p.tries >= retries) throw FwException("The $what at 0x%06X: %s after %d tries".format(p.offset, if (p.again) "refused" else "no answer", p.tries))
                p.tries++; p.sent = now; p.again = false
                log("$what at 0x%06X sent again (try %d)".format(p.offset, p.tries))
                link.write(p.frame)
            }
        }
    }

    private fun settle(left: Int) { while (pending.size > left) service() }

    private fun pipelined(id: Int, offset: Long, payload: ByteArray) {
        settle(maxOf(0, window - 1))
        val frame = Ubx.frame(UPD, id, payload)
        link.write(frame)
        pending.addLast(Pending(id, offset, frame, System.currentTimeMillis(), 1))
        pump(System.currentTimeMillis())
    }

    private fun waitErased(offset: Long) { while (pending.any { it.id == UPD_ERASE && it.offset <= offset }) service() }

    private fun le(v: Long) = ByteArray(4) { ((v ushr (8 * it)) and 0xFF).toByte() }

    /** The whole update. [check] must have been run and confirmed first. Returns the new firmware's MON-VER. */
    fun update(image: FwImage, db: FlashDb): MonVer {
        progress(FwProgress(FwStage.IDENTIFY, "Identifying the receiver"))
        link.write(TRAINING)
        val first = monVer()
        log("Running: ${first.sw} ${first.firmware ?: ""}")

        val crc = pollThenAck(UPD_ROM_CRC) ?: throw FwException("No ROM CRC reply (UPD-25)")
        if (crc.size != 12) throw FwException("ROM CRC reply of ${crc.size} bytes")
        val romCrc = LeReader(crc).u4(8)
        romBase(first)?.let { if (it != romCrc) throw FwException("UPD-25 says ROM 0x%08X, MON-VER 0x%08X".format(romCrc, it)) }
        log("ROM CRC 0x%08X".format(romCrc))

        val prt = poll(Ubx.CFG, 0x00) ?: throw FwException("No CFG-PRT reply")
        log("Connected to port ${prt.firstOrNull()?.toInt() ?: -1}")

        progress(FwProgress(FwStage.SAFEBOOT, "Entering safeboot (the receiver resets into its ROM)"))
        send(UPD, UPD_SAFEBOOT)
        drain(100)
        link.reconnect(reconnectMs)
        Thread.sleep(romSettleMs)
        link.write(TRAINING)
        val rom = monVer()
        log("Now running: ${rom.sw}")
        if (!rom.sw.startsWith("ROM ")) throw FwException("After safeboot the receiver still runs '${rom.sw}', not its ROM")

        progress(FwProgress(FwStage.FLASH_ID, "Reading the flash chip"))
        val idp = pollThenAck(UPD_FLASH_ID, le(FLASH_ID_ARG)) ?: throw FwException("No flash ID reply (UPD-08)")
        if (idp.size != 8) throw FwException("Flash ID reply of ${idp.size} bytes")
        val r = LeReader(idp)
        if (r.u4(0) != 0L) throw FwException("Flash ID status ${r.u4(0)}")
        val man = r.u2(4); val dev = r.u2(6)
        val fis = db.fisFor(man, dev)
        log("Flash 0x%02X 0x%04X (%s): %d × %d bytes".format(man, dev, fis.device.cmdset, fis.sectorCount, fis.sectorSize))

        // FIS + image, in 512-byte blocks from offset 0
        val content = fis.header + image.bytes
        val ss = fis.sectorSize
        val sectorsNeeded = (content.size + ss - 1) / ss + 1
        if (sectorsNeeded > fis.sectorCount) throw FwException("Image needs $sectorsNeeded sectors, the flash has ${fis.sectorCount}")
        val sums = FwImage.verifySums(content)

        // Set UART1 to the update rate (on USB too, even unchanged); 1024 × FF; MON-VER, as ubxfwupdate.exe does
        send(Ubx.CFG, 0x00, cfgPrt(1, 9600))
        drain(100)
        Thread.sleep(200)
        link.write(ByteArray(1024) { 0xFF.toByte() } + Ubx.frame(Ubx.MON, 0x04))
        waitFor(replyMs) { f -> if (f.cls == Ubx.MON && f.id == 0x04) Unit else null } ?: throw FwException("No MON-VER after the port set-up")

        send(UPD, UPD_FIS, fis.header)
        when (waitFor(feedbackMs) { it.isAckOf(UPD, UPD_FIS) }) {
            true -> log("FIS accepted")
            false -> log("The ROM NAKed the FIS: going on, as u-blox's tool does")
            null -> throw FwException("The FIS (UPD-19) got no answer")
        }

        val blocks = (content.indices step BLOCK).map { it.toLong() to content.copyOfRange(it, minOf(it + BLOCK, content.size)) }
        val lastSector = fis.sectorCount - 1
        var erased = 0L
        fun eraseTo(sector: Long) {
            while (erased <= minOf(sector, lastSector)) {
                pipelined(UPD_ERASE, erased * ss, le(erased * ss))
                erased++
            }
        }
        pending.clear(); eraseRefusals = 0
        blocks.forEachIndexed { k, (off, data) ->
            val endSector = (off + data.size - 1) / ss
            eraseTo(endSector + ERASE_AHEAD)
            waitErased(endSector * ss)
            pipelined(UPD_WRITE, off, le(off) + le(data.size.toLong()) + data)
            if (k % 16 == 0 || k == blocks.lastIndex) progress(FwProgress(FwStage.ERASE_WRITE, "Writing", k + 1, blocks.size))
        }
        if (erased < fis.sectorCount) {
            log("Erasing the rest: sectors $erased..${fis.sectorCount - 1}")
            eraseTo(lastSector)
        }
        settle(0)
        pump(System.currentTimeMillis() + 300)
        if (eraseRefusals > 0) log("Note: $eraseRefusals erase(s) were refused and sent again (the flash may be wearing)")

        progress(FwProgress(FwStage.VERIFY, "Verifying"))
        pump(System.currentTimeMillis() + 300)
        send(UPD, UPD_VERIFY, byteArrayOf(1, 1, 0, 0, 0, 0) + le(content.size.toLong()) + le(sums.first) + le(sums.second))
        val vr = waitFor(verifyMs) { f -> if (f.cls == UPD && f.id == UPD_VERIFY) f.payload else null } ?: throw FwException("No verify reply (UPD-0D)")
        if (vr.size != 5 || vr[4].toInt() != 1) throw FwException("Verify FAILED: the flash does not hold the image. The receiver stays in its ROM and can be flashed again.")
        log("Verified")

        progress(FwProgress(FwStage.REBOOT, "Rebooting into the new firmware"))
        send(UPD, UPD_REBOOT)
        drain(100)
        var lastErr: Exception? = null
        for (k in 0 until 5) {
            try {
                link.reconnect(reconnectMs)
                Thread.sleep(500)
                val v = monVer()
                progress(FwProgress(FwStage.DONE, "Running ${v.firmware ?: v.sw}"))
                return v
            } catch (e: Exception) { lastErr = e }
        }
        throw FwException("Verified and rebooted, but no MON-VER since (${lastErr?.message}). Reconnect in a few seconds.")
    }

    companion object {
        const val UPD = 0x09
        const val UPD_SAFEBOOT = 0x07
        const val UPD_FLASH_ID = 0x08
        const val UPD_ERASE = 0x0B
        const val UPD_WRITE = 0x0C
        const val UPD_VERIFY = 0x0D
        const val UPD_REBOOT = 0x0E
        const val UPD_FIS = 0x19
        const val UPD_ROM_CRC = 0x25
        const val FLASH_ID_ARG = 0x48L
        const val BLOCK = 512
        const val ERASE_AHEAD = 4L
        val TRAINING = byteArrayOf(0x55, 0x55)

        /** ROMs supported per the HPG 1.50 / 1.51 release notes (ROM 1.02, 1.01, 0.40). */
        val HPG15_ROM_BASES = listOf(0x118B2060L, 0xDD3FE36CL, 0xCAAF619CL)

        fun romBase(v: MonVer): Long? = (v.ext + v.sw).firstNotNullOfOrNull { e ->
            e.removePrefix("ROM BASE ").takeIf { it != e }?.trim()?.removePrefix("0x")?.removePrefix("0X")?.toLongOrNull(16)
        }

        fun cfgPrt(portId: Int, baud: Long): ByteArray {
            val b = ByteArray(20)
            b[0] = portId.toByte()
            val mode = 0x000008C0L
            for (i in 0 until 4) { b[4 + i] = ((mode ushr (8 * i)) and 0xFF).toByte(); b[8 + i] = ((baud ushr (8 * i)) and 0xFF).toByte() }
            b[12] = 1; b[14] = 1
            return b
        }
    }
}
