package io.zenithgnss.core

import io.zenithgnss.core.cfg.CfgCodec
import io.zenithgnss.core.cfg.ConfigKeys
import io.zenithgnss.core.cfg.Presets
import io.zenithgnss.core.cfg.ReadLayer
import io.zenithgnss.core.quality.PositionStats
import io.zenithgnss.core.ubx.LeReader
import io.zenithgnss.core.ubx.LeWriter
import io.zenithgnss.core.ubx.NavPvt
import io.zenithgnss.core.ubx.Packet
import io.zenithgnss.core.ubx.StreamParser
import io.zenithgnss.core.ubx.Ubx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    private fun hex(b: ByteArray) = b.joinToString(" ") { "%02X".format(it) }

    @Test fun monVerPollFrameMatchesSpec() {
        assertEquals("B5 62 0A 04 00 00 0E 34", hex(Ubx.frame(0x0A, 0x04)))
    }

    @Test fun valGetFrame() {
        // Reading CFG-RATE-MEAS from RAM
        assertTrue(hex(CfgCodec.valGet(ReadLayer.RAM, listOf(0x30210001L))).startsWith("B5 62 06 8B 08 00 00 00 00 00 01 00 21 30"))
    }

    @Test fun parserSplitsMixedStream() {
        val got = ArrayList<Packet>()
        val p = StreamParser { got += it }
        val nmea = "\$GNGGA,092725.00,4717.11399,N,00833.91590,E,1,08,1.01,499.6,M,48.0,M,,*45\r\n"
        val ubx = Ubx.frame(0x05, 0x01, byteArrayOf(0x06, 0x8A.toByte()))
        // A small RTCM 1005-like frame
        val body = byteArrayOf(0x3E.toByte(), 0xD0.toByte(), 0, 0)
        val head = byteArrayOf(0xD3.toByte(), 0, body.size.toByte())
        val crc = StreamParser.crc24q(head + body, 0, head.size + body.size)
        val rtcm = head + body + byteArrayOf((crc shr 16).toByte(), (crc shr 8).toByte(), crc.toByte())
        val stream = byteArrayOf(1, 2, 3) + nmea.toByteArray() + ubx + byteArrayOf(0x55) + rtcm
        stream.forEach { p.feed(byteArrayOf(it)) }
        assertEquals(3, got.size)
        assertTrue(got[0] is Packet.Nmea)
        assertEquals("ACK-ACK", (got[1] as Packet.Ubx).frame.name)
        assertEquals(1005, (got[2] as Packet.Rtcm).type)
    }

    @Test fun valGetResponseRoundTrip() {
        val payload = LeWriter().u1(1).u1(0).u2(0).u4(0x30210001).u2(200).u4(0x10310021).u1(1).u4(0x40520001).u4(115200).toByteArray()
        val v = CfgCodec.parseValGet(payload)
        assertEquals(listOf(0x30210001L to 200L, 0x10310021L to 1L, 0x40520001L to 115200L), v)
    }

    @Test fun presetsResolveAllKeys() {
        Presets.all.forEach { assertEquals(it.title, it.values.size, it.resolve().size) }
    }

    @Test fun keyIdsUnique() {
        assertEquals(ConfigKeys.all.size, ConfigKeys.all.map { it.id }.toSet().size)
        assertEquals(0x20910009L, ConfigKeys.byName("CFG-MSGOUT-UBX_NAV_PVT_USB")!!.id)
    }

    @Test fun pvtDecode() {
        val b = ByteArray(92)
        val w = LeWriter().u4(1000).u2(2026).u1(12).u1(20).u1(11).u1(30).u1(0).u1(7).u4(10).i4(0)
            .u1(3).u1(0x83).u1(0).u1(24).i4(328369876).i4(399254321).toByteArray()
        w.copyInto(b)
        val p = NavPvt.parse(LeReader(b))!!
        assertEquals(39.9254321, p.lat, 1e-9)
        assertEquals(io.zenithgnss.core.ubx.Carrier.FIXED, p.carrier)
        assertEquals(24, p.numSv)
    }

    @Test fun statsCircle() {
        val s = PositionStats()
        for (i in 0 until 360) {
            val a = Math.toRadians(i.toDouble())
            s.add(40 + 0.01 * Math.sin(a) / 111000, 30 + 0.01 * Math.cos(a) / 85000, 100.0, 4)
        }
        val snap = s.snapshot()!!
        assertTrue(snap.cep50 in 0.0085..0.0115)
    }

    @Test fun fullKeyCatalogNamesUnknownKeys() {
        val k = io.zenithgnss.core.cfg.ConfigKeys.describe(0x40240021L)
        org.junit.Assert.assertEquals("CFG-GEOFENCE-FENCE1_LAT", k.name)
        val dyn = io.zenithgnss.core.cfg.ConfigKeys.describe(0x20110021L)
        org.junit.Assert.assertEquals("CFG-NAVSPG-DYNMODEL", dyn.name)
        org.junit.Assert.assertTrue(io.zenithgnss.core.cfg.KeyNames.table.size > 1300)
    }
}
