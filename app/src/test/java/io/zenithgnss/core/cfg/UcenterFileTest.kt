package io.zenithgnss.core.cfg

import io.zenithgnss.core.ubx.MonVer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UcenterFileTest {
    private val values = mapOf(
        0x30210001L to 125L,          // CFG-RATE-MEAS (U2)
        0x40520001L to 460800L,       // CFG-UART1-BAUDRATE (U4)
        0x20110021L to 4L,            // CFG-NAVSPG-DYNMODEL (E1)
        0x10310021L to 1L,            // a bit (L) key
    ) + (0 until 150).associate { (0x20910100L + it) to (it % 3).toLong() }

    @Test fun dumpRoundTrip() {
        val v = MonVer("EXT CORE 1.00 (9e1716)", "00190000", listOf("ROM BASE 0x118B2060", "FWVER=HPG 1.51", "MOD=ZED-F9P"))
        val text = UcenterFile.exportDump(values, ReadLayer.RAM, v)
        assertTrue(text.startsWith("MON-VER - 0A 04 "))
        val p = UcenterFile.parse(text)
        assertEquals(UcenterFile.Kind.UCENTER_DUMP, p.kind)
        assertEquals(values, p.values)
        assertEquals(1, p.layers)
        assertEquals("ZED-F9P HPG 1.51", p.receiver)
    }

    @Test fun changesRoundTrip() {
        val named = values.filterKeys { !ConfigKeys.describe(it).name.startsWith("0x") }
        val text = UcenterFile.exportChanges(named, 0x05, "Zenith")
        assertTrue(text.contains("Flash CFG-RATE-MEAS"))
        val p = UcenterFile.parse(text)
        assertEquals(UcenterFile.Kind.CHANGES, p.kind)
        assertEquals(named, p.values)
        assertEquals(0x05, p.layers)
    }

    @Test fun readsUcenterChangesSyntax() {
        val text = """
            # Config changes format version 1.0
            # created by u-center version 22.02 at 19:14:30 on Friday, 20 May 2022
            [del]
            Flash CFG-UART2-BAUDRATE
            [set]
              RAM CFG-RATE-MEAS        0x7d                 # write value 125  0x7d            to item id 0x30210001 in layer 0
            Flash CFG-RATE-MEAS        0x7d                 # write value 125  0x7d            to item id 0x30210001 in layer 2
              RAM CFG-MSGOUT-UBX_NAV_RELPOSNED_UART1 0x1    # comment
              RAM CFG-NOT-A-KEY 0x1
        """.trimIndent()
        val p = UcenterFile.parse(text)
        assertEquals(125L, p.values[0x30210001L])
        assertEquals(1L, p.values[0x2091008eL])
        assertEquals(mapOf(0x40530001L to 4), p.deletes)
        assertEquals(listOf("CFG-NOT-A-KEY"), p.unknownNames)
        assertEquals(5, p.layers)
    }

    @Test fun readsLocalSamplesIfPresent() {
        // Real u-center files are not redistributed; set UCENTER_SAMPLES to a folder of them to run this.
        val dir = System.getenv("UCENTER_SAMPLES")?.let { File(it) } ?: return
        dir.listFiles { f: File -> f.name.endsWith(".txt") }!!.forEach { f ->
            val p = UcenterFile.parse(f.readText())
            println("SAMPLE ${f.name}: ${p.kind} ${p.values.size} keys, layers ${p.layers}, deletes ${p.deletes.size}, unknown ${p.unknownNames}, legacy ${p.skippedLegacy}, rx ${p.receiver}")
            assertTrue(f.name, p.values.isNotEmpty())
            // Full u-center dumps include ~40 % undocumented internal keys, so only check that most are named.
            val named = p.values.keys.count { ConfigKeys.describe(it).name.startsWith("CFG-") }
            println("SAMPLE ${f.name}: $named named")
            assertTrue(f.name, named >= p.values.size * 0.5)
        }
    }
}
