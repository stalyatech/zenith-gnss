package io.zenithgnss.core.cfg

/** Configuration key value types (u-blox F9 interface description). */
enum class VType(val bytes: Int, val signed: Boolean = false) {
    L(1), U1(1), I1(1, true), E1(1), X1(1), U2(2), I2(2, true), E2(2), X2(2), U4(4), I4(4, true), E4(4), X4(4), R4(4), U8(8), I8(8, true), X8(8), R8(8);
}

/** The key ID's top bits carry the value size: 1=bit, 2=1B, 3=2B, 4=4B, 5=8B. */
fun keySize(id: Long): Int = when (((id shr 28) and 7).toInt()) { 1, 2 -> 1; 3 -> 2; 4 -> 4; 5 -> 8; else -> 1 }

data class CfgKey(
    val id: Long,
    val name: String,
    val type: VType,
    val group: String,
    val title: String,
    val unit: String = "",
    val scale: Double = 1.0,
    val options: List<Pair<Long, String>> = emptyList(),
    val hint: String = "",
) {
    fun decode(raw: Long): Long = when (type.bytes) {
        1 -> if (type.signed) raw.toByte().toLong() else raw and 0xFF
        2 -> if (type.signed) raw.toShort().toLong() else raw and 0xFFFF
        4 -> if (type.signed) raw.toInt().toLong() else raw and 0xFFFFFFFFL
        else -> raw
    }

    fun format(raw: Long): String {
        val v = decode(raw)
        options.firstOrNull { it.first == v }?.let { return it.second }
        return when (type) {
            VType.L -> if (v != 0L) "on" else "off"
            VType.X1, VType.X2, VType.X4, VType.X8 -> "0x" + java.lang.Long.toHexString(v).uppercase()
            VType.R4 -> trimNum(java.lang.Float.intBitsToFloat(v.toInt()).toDouble())
            VType.R8 -> trimNum(java.lang.Double.longBitsToDouble(v))
            else -> if (scale == 1.0) "$v${if (unit.isNotEmpty()) " $unit" else ""}"
            else "${trimNum(v * scale)}${if (unit.isNotEmpty()) " $unit" else ""}"
        }
    }

    companion object {
        fun trimNum(d: Double): String {
            val s = "%.9f".format(java.util.Locale.US, d).trimEnd('0').trimEnd('.')
            return if (s == "-0") "0" else s
        }
    }
}

object ConfigKeys {
    const val G_NAV = "Navigation"
    const val G_SIGNAL = "Constellations"
    const val G_PORT = "Ports"
    const val G_TMODE = "Base station"
    const val G_MSG = "Message output"
    const val G_OTHER = "Other"

    private val dyn = listOf(
        0L to "Portable", 2L to "Stationary", 3L to "Pedestrian", 4L to "Automotive", 5L to "Sea",
        6L to "Airborne <1g", 7L to "Airborne <2g", 8L to "Airborne <4g", 9L to "Wrist", 10L to "Bicycle",
        11L to "Lawn mower", 12L to "E-scooter",
    )
    private val bauds = listOf(9600L, 19200L, 38400L, 57600L, 115200L, 230400L, 460800L, 921600L).map { it to it.toString() }

    val core: List<CfgKey> = listOf(
        // Navigasyon
        CfgKey(0x30210001, "CFG-RATE-MEAS", VType.U2, G_NAV, "Measurement period", "ms", hint = "1000 = 1 Hz, 100 = 10 Hz. ≤ 200 ms recommended for RTK."),
        CfgKey(0x30210002, "CFG-RATE-NAV", VType.U2, G_NAV, "Measurements per solution", "epochs"),
        CfgKey(0x20210003, "CFG-RATE-TIMEREF", VType.E1, G_NAV, "Time reference",
            options = listOf(0L to "UTC", 1L to "GPS", 2L to "GLONASS", 3L to "BeiDou", 4L to "Galileo")),
        CfgKey(0x20110021, "CFG-NAVSPG-DYNMODEL", VType.E1, G_NAV, "Dynamic model", options = dyn,
            hint = "'Stationary' for a fixed base, 'Automotive' for a vehicle rover."),
        CfgKey(0x20110011, "CFG-NAVSPG-FIXMODE", VType.E1, G_NAV, "Fix mode",
            options = listOf(1L to "2D only", 2L to "3D only", 3L to "Auto 2D/3D")),
        CfgKey(0x201100a4, "CFG-NAVSPG-INFIL_MINELEV", VType.I1, G_NAV, "Elevation mask", "°", hint = "Satellites below this angle are excluded from the solution."),
        CfgKey(0x201100a3, "CFG-NAVSPG-INFIL_MINCNO", VType.U1, G_NAV, "Min C/N0", "dBHz"),
        CfgKey(0x201100a1, "CFG-NAVSPG-INFIL_MINSVS", VType.U1, G_NAV, "Min satellites"),
        CfgKey(0x201100a2, "CFG-NAVSPG-INFIL_MAXSVS", VType.U1, G_NAV, "Max satellites"),
        CfgKey(0x201100aa, "CFG-NAVSPG-INFIL_NCNOTHRS", VType.U1, G_NAV, "Sats required above C/N0 threshold"),
        CfgKey(0x201100ab, "CFG-NAVSPG-INFIL_CNOTHRS", VType.U1, G_NAV, "C/N0 threshold", "dBHz"),
        CfgKey(0x301100b1, "CFG-NAVSPG-OUTFIL_PDOP", VType.U2, G_NAV, "PDOP mask", scale = 0.1),
        CfgKey(0x301100b3, "CFG-NAVSPG-OUTFIL_PACC", VType.U2, G_NAV, "Position accuracy mask", "m"),
        CfgKey(0x20140011, "CFG-NAVHPG-DGNSSMODE", VType.E1, G_NAV, "RTK solution mode",
            options = listOf(2L to "Float only", 3L to "Fixed (resolve ambiguities)")),

        // Uydu sistemleri
        CfgKey(0x1031001f, "CFG-SIGNAL-GPS_ENA", VType.L, G_SIGNAL, "GPS"),
        CfgKey(0x10310001, "CFG-SIGNAL-GPS_L1CA_ENA", VType.L, G_SIGNAL, "GPS L1C/A"),
        CfgKey(0x10310003, "CFG-SIGNAL-GPS_L2C_ENA", VType.L, G_SIGNAL, "GPS L2C"),
        CfgKey(0x10310025, "CFG-SIGNAL-GLO_ENA", VType.L, G_SIGNAL, "GLONASS"),
        CfgKey(0x10310018, "CFG-SIGNAL-GLO_L1_ENA", VType.L, G_SIGNAL, "GLONASS L1"),
        CfgKey(0x1031001a, "CFG-SIGNAL-GLO_L2_ENA", VType.L, G_SIGNAL, "GLONASS L2"),
        CfgKey(0x10310021, "CFG-SIGNAL-GAL_ENA", VType.L, G_SIGNAL, "Galileo"),
        CfgKey(0x10310007, "CFG-SIGNAL-GAL_E1_ENA", VType.L, G_SIGNAL, "Galileo E1"),
        CfgKey(0x1031000a, "CFG-SIGNAL-GAL_E5B_ENA", VType.L, G_SIGNAL, "Galileo E5b"),
        CfgKey(0x10310022, "CFG-SIGNAL-BDS_ENA", VType.L, G_SIGNAL, "BeiDou"),
        CfgKey(0x1031000d, "CFG-SIGNAL-BDS_B1_ENA", VType.L, G_SIGNAL, "BeiDou B1I"),
        CfgKey(0x1031000e, "CFG-SIGNAL-BDS_B2_ENA", VType.L, G_SIGNAL, "BeiDou B2I"),
        CfgKey(0x10310024, "CFG-SIGNAL-QZSS_ENA", VType.L, G_SIGNAL, "QZSS"),
        CfgKey(0x10310012, "CFG-SIGNAL-QZSS_L1CA_ENA", VType.L, G_SIGNAL, "QZSS L1C/A"),
        CfgKey(0x10310014, "CFG-SIGNAL-QZSS_L1S_ENA", VType.L, G_SIGNAL, "QZSS L1S"),
        CfgKey(0x10310015, "CFG-SIGNAL-QZSS_L2C_ENA", VType.L, G_SIGNAL, "QZSS L2C"),
        CfgKey(0x10310020, "CFG-SIGNAL-SBAS_ENA", VType.L, G_SIGNAL, "SBAS"),
        CfgKey(0x10310005, "CFG-SIGNAL-SBAS_L1CA_ENA", VType.L, G_SIGNAL, "SBAS L1C/A"),

        // Portlar
        CfgKey(0x10770001, "CFG-USBINPROT-UBX", VType.L, G_PORT, "USB input UBX"),
        CfgKey(0x10770002, "CFG-USBINPROT-NMEA", VType.L, G_PORT, "USB input NMEA"),
        CfgKey(0x10770004, "CFG-USBINPROT-RTCM3X", VType.L, G_PORT, "USB input RTCM3"),
        CfgKey(0x10780001, "CFG-USBOUTPROT-UBX", VType.L, G_PORT, "USB output UBX"),
        CfgKey(0x10780002, "CFG-USBOUTPROT-NMEA", VType.L, G_PORT, "USB output NMEA"),
        CfgKey(0x10780004, "CFG-USBOUTPROT-RTCM3X", VType.L, G_PORT, "USB output RTCM3"),
        CfgKey(0x40520001, "CFG-UART1-BAUDRATE", VType.U4, G_PORT, "UART1 baud rate", "bps", options = bauds),
        CfgKey(0x10730001, "CFG-UART1INPROT-UBX", VType.L, G_PORT, "UART1 input UBX"),
        CfgKey(0x10730002, "CFG-UART1INPROT-NMEA", VType.L, G_PORT, "UART1 input NMEA"),
        CfgKey(0x10730004, "CFG-UART1INPROT-RTCM3X", VType.L, G_PORT, "UART1 input RTCM3"),
        CfgKey(0x10740001, "CFG-UART1OUTPROT-UBX", VType.L, G_PORT, "UART1 output UBX"),
        CfgKey(0x10740002, "CFG-UART1OUTPROT-NMEA", VType.L, G_PORT, "UART1 output NMEA"),
        CfgKey(0x10740004, "CFG-UART1OUTPROT-RTCM3X", VType.L, G_PORT, "UART1 output RTCM3"),
        CfgKey(0x40530001, "CFG-UART2-BAUDRATE", VType.U4, G_PORT, "UART2 baud rate", "bps", options = bauds),
        CfgKey(0x10750001, "CFG-UART2INPROT-UBX", VType.L, G_PORT, "UART2 input UBX"),
        CfgKey(0x10750002, "CFG-UART2INPROT-NMEA", VType.L, G_PORT, "UART2 input NMEA"),
        CfgKey(0x10750004, "CFG-UART2INPROT-RTCM3X", VType.L, G_PORT, "UART2 input RTCM3"),
        CfgKey(0x10760001, "CFG-UART2OUTPROT-UBX", VType.L, G_PORT, "UART2 output UBX"),
        CfgKey(0x10760002, "CFG-UART2OUTPROT-NMEA", VType.L, G_PORT, "UART2 output NMEA"),
        CfgKey(0x10760004, "CFG-UART2OUTPROT-RTCM3X", VType.L, G_PORT, "UART2 output RTCM3"),

        // Baz istasyonu (TMODE)
        CfgKey(0x20030001, "CFG-TMODE-MODE", VType.E1, G_TMODE, "Base mode",
            options = listOf(0L to "Off (rover)", 1L to "Survey-in", 2L to "Fixed position")),
        CfgKey(0x20030002, "CFG-TMODE-POS_TYPE", VType.E1, G_TMODE, "Coordinate type", options = listOf(0L to "ECEF", 1L to "Lat/lon")),
        CfgKey(0x40030010, "CFG-TMODE-SVIN_MIN_DUR", VType.U4, G_TMODE, "Survey-in minimum duration", "s"),
        CfgKey(0x40030011, "CFG-TMODE-SVIN_ACC_LIMIT", VType.U4, G_TMODE, "Survey-in accuracy target", "m", scale = 0.0001),
        CfgKey(0x40030009, "CFG-TMODE-LAT", VType.I4, G_TMODE, "Latitude", "°", scale = 1e-7),
        CfgKey(0x2003000c, "CFG-TMODE-LAT_HP", VType.I1, G_TMODE, "Latitude (high precision)", "°", scale = 1e-9),
        CfgKey(0x4003000a, "CFG-TMODE-LON", VType.I4, G_TMODE, "Longitude", "°", scale = 1e-7),
        CfgKey(0x2003000d, "CFG-TMODE-LON_HP", VType.I1, G_TMODE, "Longitude (high precision)", "°", scale = 1e-9),
        CfgKey(0x4003000b, "CFG-TMODE-HEIGHT", VType.I4, G_TMODE, "Ellipsoid height", "m", scale = 0.01),
        CfgKey(0x2003000e, "CFG-TMODE-HEIGHT_HP", VType.I1, G_TMODE, "Height (high precision)", "m", scale = 0.0001),
        CfgKey(0x40030003, "CFG-TMODE-ECEF_X", VType.I4, G_TMODE, "ECEF X", "m", scale = 0.01),
        CfgKey(0x40030004, "CFG-TMODE-ECEF_Y", VType.I4, G_TMODE, "ECEF Y", "m", scale = 0.01),
        CfgKey(0x40030005, "CFG-TMODE-ECEF_Z", VType.I4, G_TMODE, "ECEF Z", "m", scale = 0.01),
        CfgKey(0x4003000f, "CFG-TMODE-FIXED_POS_ACC", VType.U4, G_TMODE, "Fixed position accuracy", "m", scale = 0.0001),
    )

    /** Message output keys: I2C base ID; UART1 = +1, UART2 = +2, USB = +3, SPI = +4. */
    data class MsgOut(val name: String, val i2cBase: Long, val kind: String, val hint: String = "") {
        fun keyFor(port: Port) = i2cBase + port.offset
    }

    enum class Port(val offset: Int, val label: String) { I2C(0, "I2C"), UART1(1, "UART1"), UART2(2, "UART2"), USB(3, "USB"), SPI(4, "SPI") }

    val messages: List<MsgOut> = listOf(
        MsgOut("NAV-PVT", 0x20910006, "UBX", "Position, velocity, time. The app's main source."),
        MsgOut("NAV-HPPOSLLH", 0x20910033, "UBX", "Millimetre-resolution position."),
        MsgOut("NAV-SAT", 0x20910015, "UBX", "Satellite positions and C/N0."),
        MsgOut("NAV-SIG", 0x20910345, "UBX", "Per-signal quality."),
        MsgOut("NAV-DOP", 0x20910038, "UBX"),
        MsgOut("NAV-STATUS", 0x2091001a, "UBX"),
        MsgOut("NAV-RELPOSNED", 0x2091008d, "UBX", "Position / heading relative to base."),
        MsgOut("NAV-SVIN", 0x20910088, "UBX", "Survey-in progress."),
        MsgOut("NAV-POSLLH", 0x20910029, "UBX"),
        MsgOut("NAV-HPPOSECEF", 0x2091002e, "UBX"),
        MsgOut("NAV-VELNED", 0x20910042, "UBX"),
        MsgOut("NAV-TIMEUTC", 0x2091005b, "UBX"),
        MsgOut("NAV-CLOCK", 0x20910065, "UBX"),
        MsgOut("MON-RF", 0x20910359, "UBX", "Antenna, AGC and jamming indicator."),
        MsgOut("MON-COMMS", 0x2091034f, "UBX"),
        MsgOut("MON-HW", 0x209101b4, "UBX"),
        MsgOut("RXM-RTCM", 0x20910268, "UBX", "Status of incoming correction messages."),
        MsgOut("RXM-RAWX", 0x209102a4, "UBX", "Raw measurements (for PPK)."),
        MsgOut("RXM-SFRBX", 0x20910231, "UBX", "Broadcast navigation data (for PPK)."),
        MsgOut("TIM-TM2", 0x20910178, "UBX"),
        MsgOut("GGA", 0x209100ba, "NMEA"),
        MsgOut("GLL", 0x209100c9, "NMEA"),
        MsgOut("GSA", 0x209100bf, "NMEA"),
        MsgOut("GSV", 0x209100c4, "NMEA"),
        MsgOut("RMC", 0x209100ab, "NMEA"),
        MsgOut("VTG", 0x209100b0, "NMEA"),
        MsgOut("GST", 0x209100d3, "NMEA"),
        MsgOut("ZDA", 0x209100d8, "NMEA"),
        MsgOut("RTCM 1005", 0x209102bd, "RTCM", "Base coordinates."),
        MsgOut("RTCM 1074", 0x2091035e, "RTCM", "GPS MSM4"),
        MsgOut("RTCM 1077", 0x209102cc, "RTCM", "GPS MSM7"),
        MsgOut("RTCM 1084", 0x20910363, "RTCM", "GLONASS MSM4"),
        MsgOut("RTCM 1087", 0x209102d1, "RTCM", "GLONASS MSM7"),
        MsgOut("RTCM 1094", 0x20910368, "RTCM", "Galileo MSM4"),
        MsgOut("RTCM 1097", 0x20910318, "RTCM", "Galileo MSM7"),
        MsgOut("RTCM 1124", 0x2091036d, "RTCM", "BeiDou MSM4"),
        MsgOut("RTCM 1127", 0x209102d6, "RTCM", "BeiDou MSM7"),
        MsgOut("RTCM 1230", 0x20910303, "RTCM", "GLONASS code-phase biases."),
        MsgOut("RTCM 4072.0", 0x209102fe, "RTCM", "u-blox moving base."),
    )

    private val msgKeys: List<CfgKey> = messages.flatMap { m ->
        Port.entries.map { p ->
            val n = m.name.replace(' ', '_').replace('.', '_').replace('-', '_')
            val prefix = when (m.kind) { "NMEA" -> "NMEA_ID_"; "RTCM" -> ""; else -> "UBX_" }
            val full = if (m.kind == "RTCM") "RTCM_3X_TYPE" + n.removePrefix("RTCM_") else prefix + n
            CfgKey(m.keyFor(p), "CFG-MSGOUT-${full}_${p.label}", VType.U1, G_MSG, "${m.name} @ ${p.label}", "/epoch")
        }
    }

    val all: List<CfgKey> = core + msgKeys
    private val byId: Map<Long, CfgKey> = all.associateBy { it.id }

    fun find(id: Long): CfgKey? = byId[id]

    fun describe(id: Long): CfgKey = byId[id] ?: KeyNames.table[id]?.let { (name, type) ->
        // Explicit mapping: release builds are minified, so enum names are not relied on.
        val t = when (type) {
            "L1" -> VType.L; "U1" -> VType.U1; "I1" -> VType.I1; "E1" -> VType.E1; "X1" -> VType.X1
            "U2" -> VType.U2; "I2" -> VType.I2; "E2" -> VType.E2; "X2" -> VType.X2
            "U4" -> VType.U4; "I4" -> VType.I4; "E4" -> VType.E4; "X4" -> VType.X4; "R4" -> VType.R4
            "U8" -> VType.U8; "I8" -> VType.I8; "X8" -> VType.X8; "R8" -> VType.R8
            else -> null
        }
            ?.takeIf { it.bytes == keySize(id) } ?: VType.X8.takeIf { keySize(id) == 8 } ?: VType.U1
        CfgKey(id, name, t, G_OTHER, name.removePrefix("CFG-").substringBefore('-') + " group")
    } ?: run {
        val t = when (keySize(id)) { 2 -> VType.X2; 4 -> VType.X4; 8 -> VType.X8; else -> if ((id shr 28) and 7 == 1L) VType.L else VType.X1 }
        CfgKey(id, "0x%08X".format(id), t, G_OTHER, "Not in catalog")
    }

    fun byName(name: String) = all.firstOrNull { it.name == name }

    private val idsByName: Map<String, Long> by lazy {
        KeyNames.table.entries.associate { (id, nt) -> nt.first.uppercase() to id } + all.associate { it.name.uppercase() to it.id }
    }

    /** Key ID for a u-blox key name such as CFG-RATE-MEAS (pyubx2-style CFG_RATE_MEAS works too). */
    fun idByName(name: String): Long? {
        val n = name.trim().uppercase()
        return idsByName[n] ?: idsByName[n.replaceFirst('_', '-').replaceFirst('_', '-')]
    }
}
