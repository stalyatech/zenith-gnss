package io.zenithgnss.core.fw

import io.zenithgnss.core.ubx.LeReader
import io.zenithgnss.core.ubx.Packet
import io.zenithgnss.core.ubx.StreamParser
import io.zenithgnss.core.ubx.Ubx
import io.zenithgnss.core.ubx.UbxFrame
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Runs the whole update against a simulated ZED-F9P: application firmware, then its ROM after
 * safeboot, a 1 MiB flash chip, and the new firmware after the reboot.
 */
class FwUpdaterTest {

    private enum class Mode { APP, ROM, NEW }

    private class FakeF9P(val sectorSize: Int = 4096, val sectors: Int = 256, val nakWriteAt: Long = -1) : FwLink {
        var mode = Mode.APP
        val flash = ByteArray(sectorSize * sectors) { 0x5A }
        val erased = HashSet<Int>()
        var reconnects = 0
        var fisNaked = false
        private val out = ArrayDeque<ByteArray>()
        private var resetPending: Mode? = null
        private val parser = StreamParser { if (it is Packet.Ubx) handle(it.frame) }

        private fun reply(cls: Int, id: Int, p: ByteArray) { out.addLast(Ubx.frame(cls, id, p)) }
        private fun ack(cls: Int, id: Int, ok: Boolean = true) = reply(Ubx.ACK, if (ok) 1 else 0, byteArrayOf(cls.toByte(), id.toByte()))
        private fun str(s: String, n: Int) = s.toByteArray().copyOf(n)
        private fun le(v: Long) = ByteArray(4) { ((v ushr (8 * it)) and 0xFF).toByte() }

        private fun monVer() = when (mode) {
            Mode.APP -> str("EXT CORE 1.00 (a0e0e0)", 30) + str("00190000", 10) + str("ROM BASE 0x118B2060", 30) + str("FWVER=HPG 1.32", 30) + str("PROTVER=27.31", 30) + str("MOD=ZED-F9P", 30)
            Mode.ROM -> str("ROM CORE 1.00 (59842)", 30) + str("00190000", 10)
            Mode.NEW -> str("EXT CORE 1.00 (f1b2c3)", 30) + str("00190000", 10) + str("ROM BASE 0x118B2060", 30) + str("FWVER=HPG 1.51", 30) + str("PROTVER=27.50", 30) + str("MOD=ZED-F9P", 30)
        }

        private fun handle(f: UbxFrame) {
            val r = LeReader(f.payload)
            when {
                f.cls == Ubx.MON && f.id == 0x04 -> reply(Ubx.MON, 0x04, monVer())
                f.cls == Ubx.CFG && f.id == 0x00 && f.payload.isEmpty() -> { reply(Ubx.CFG, 0x00, ByteArray(20).also { it[0] = 3 }); ack(Ubx.CFG, 0) }
                f.cls == Ubx.CFG && f.id == 0x00 -> ack(Ubx.CFG, 0)
                f.cls != FwUpdater.UPD -> {}
                f.id == FwUpdater.UPD_ROM_CRC -> { reply(FwUpdater.UPD, f.id, ByteArray(8) + le(0x118B2060L)); ack(FwUpdater.UPD, f.id) }
                f.id == FwUpdater.UPD_SAFEBOOT -> resetPending = Mode.ROM
                mode != Mode.ROM -> ack(FwUpdater.UPD, f.id, false)
                f.id == FwUpdater.UPD_FLASH_ID -> { reply(FwUpdater.UPD, f.id, le(0) + byteArrayOf(0xEF.toByte(), 0, 0x16, 0x40)); ack(FwUpdater.UPD, f.id) }
                f.id == FwUpdater.UPD_FIS -> { fisNaked = true; ack(FwUpdater.UPD, f.id, false) }
                f.id == FwUpdater.UPD_ERASE -> {
                    val off = r.u4(0)
                    val s = (off / sectorSize).toInt()
                    flash.fill(0xFF.toByte(), s * sectorSize, (s + 1) * sectorSize)
                    erased += s
                    reply(FwUpdater.UPD, f.id, le(off) + byteArrayOf(1))
                }
                f.id == FwUpdater.UPD_WRITE -> {
                    val off = r.u4(0); val len = r.u4(4).toInt()
                    if (off == nakWriteAt) { ack(FwUpdater.UPD, f.id, false); return }
                    check((off / sectorSize).toInt() in erased) { "write before erase at $off" }
                    System.arraycopy(f.payload, 8, flash, off.toInt(), len)
                    reply(FwUpdater.UPD, f.id, le(off) + byteArrayOf(1))
                }
                f.id == FwUpdater.UPD_VERIFY -> {
                    val size = r.u4(6).toInt()
                    val (s1, s2) = FwImage.verifySums(flash.copyOf(size))
                    val ok = s1 == r.u4(10) && s2 == r.u4(14)
                    reply(FwUpdater.UPD, f.id, ByteArray(4) + byteArrayOf(if (ok) 1 else 0))
                }
                f.id == FwUpdater.UPD_REBOOT -> resetPending = Mode.NEW
            }
        }

        override fun write(b: ByteArray) { if (resetPending == null) parser.feed(b) }
        override fun read(timeoutMs: Long): ByteArray = out.removeFirstOrNull() ?: ByteArray(0).also { Thread.sleep(minOf(timeoutMs, 2)) }
        override fun reconnect(waitMs: Long) {
            reconnects++
            resetPending?.let { mode = it }
            resetPending = null
            out.clear()
        }
    }

    private val flashXml = """
        <?xml version="1.0"?>
        <!-- test database -->
        <flash fisVersion="0x2" revision="r17">
          <category cmd="SPI_W25" supply="1.8V">
            <sectorSize>4096</sectorSize>
            <device jedec="0xEF4016"><sectorCount>256</sectorCount></device>
          </category>
          <cmdset name="SPI_W25"><length>128</length><code>${"0001" + "4800" + "00".repeat(68)}</code></cmdset>
        </flash>
    """.trimIndent()

    private fun image(payload: Int = 20_000): Pair<ByteArray, String> {
        val body = ByteArray(payload) { (it * 31 + 7).toByte() }
        val t = ByteArray(FwImage.TRAILER_LEN)
        fun put(w: Int, v: Long) { for (i in 0 until 4) t[4 * w + i] = ((v ushr (8 * i)) and 0xFF).toByte() }
        put(3, payload.toLong()); put(5, 1)
        "UBFL".toByteArray().copyInto(t, FwImage.TRAILER_LEN - 4)
        return body + t to "UBX_F9_100_HPG151_ZED_F9P.bin"
    }

    private fun updater(link: FwLink, log: MutableList<String> = ArrayList()) = FwUpdater(link, { log += it }, {}).apply {
        replyMs = 200; feedbackMs = 200; verifyMs = 500; romSettleMs = 0; reconnectMs = 100
    }

    @Test fun parsesImageAndName() {
        val (b, n) = image()
        val img = FwImage.parse(b, n)
        assertEquals("HPG 1.51", img.name.fwver)
        assertEquals("ZED_F9P", img.name.product)
        assertEquals(listOf(20_000L), img.imageSizes)
    }

    @Test fun precheckAcceptsSupportedRom() {
        val (b, n) = image()
        val c = updater(FakeF9P()).check(FwImage.parse(b, n))
        assertTrue(c.notes.joinToString(), c.ok)
        assertTrue(c.notes.any { it.contains("HPG 1.32 → HPG 1.51") })
    }

    @Test fun fullUpdateWritesFisAndImage() {
        val (b, n) = image()
        val img = FwImage.parse(b, n)
        val db = FlashDb.parse(flashXml)
        val dev = FakeF9P()
        val v = updater(dev).update(img, db)
        assertEquals("HPG 1.51", v.firmware)
        assertEquals(2, dev.reconnects)
        assertTrue(dev.fisNaked)
        val fis = db.fisFor(0xEF, 0x4016)
        assertArrayEquals(fis.header, dev.flash.copyOf(FlashDb.FIS_HEADER_LEN))
        assertArrayEquals(img.bytes, dev.flash.copyOfRange(FlashDb.FIS_HEADER_LEN, FlashDb.FIS_HEADER_LEN + img.bytes.size))
        assertEquals("every sector erased", 256, dev.erased.size)
        // FIS fields: JEDEC, sector size and count, 1.8 V supply, revision
        val r = LeReader(fis.header)
        assertEquals(0x1640EFL, r.u4(4)); assertEquals(4096L, r.u4(8)); assertEquals(256L, r.u4(12)); assertEquals(1L, r.u4(16)); assertEquals(17L, r.u4(60))
    }

    @Test fun refusedWriteStopsTheUpdate() {
        val (b, n) = image()
        val dev = FakeF9P(nakWriteAt = 1024)
        try {
            updater(dev).update(FwImage.parse(b, n), FlashDb.parse(flashXml))
            fail("expected a failure")
        } catch (e: FwException) {
            assertTrue(e.message, e.message!!.contains("refused"))
        }
        assertEquals(Mode.ROM, dev.mode)
        assertFalse(dev.erased.isEmpty())
    }

    @Test fun parsesRealFlashXml() {
        // u-blox's flash.xml is not redistributed here; drop a copy into src/test/resources to run this.
        val res = javaClass.classLoader!!.getResourceAsStream("flash_sample.xml")
        org.junit.Assume.assumeTrue("flash_sample.xml not present", res != null)
        val text = res!!.readBytes().toString(Charsets.UTF_8)
        val db = FlashDb.parse(text)
        assertTrue(db.devices.size > 50)
        // Every device must resolve to a well-formed 72-byte FIS header
        for (d in db.devices) {
            val fis = db.fisFor(((d.jedec shr 16) and 0xFF).toInt(), (d.jedec and 0xFFFF).toInt())
            assertEquals(FlashDb.FIS_HEADER_LEN, fis.header.size)
        }
    }

    @Test fun damagedImageIsRejected() {
        val (b, _) = image()
        try { FwImage.parse(b, "UBX_F9_100_HPG151_ZED_F9P.00112233445566778899aabbccddeeff.bin"); fail() } catch (e: FwException) { assertTrue(e.message!!.contains("MD5")) }
        try { FwImage.parse(b.copyOf(b.size - 1), "x.bin"); fail() } catch (_: FwException) {}
    }
}
