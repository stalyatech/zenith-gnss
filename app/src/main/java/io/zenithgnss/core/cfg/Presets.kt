package io.zenithgnss.core.cfg

/** One-tap bundles of matching settings. All target the USB port. */
data class Preset(val title: String, val summary: String, val values: List<Pair<String, Long>>) {
    fun resolve(): List<Pair<Long, Long>> = values.mapNotNull { (n, v) -> ConfigKeys.byName(n)?.let { it.id to v } }
}

object Presets {
    private val monitorUsb = listOf(
        "CFG-USBOUTPROT-UBX" to 1L,
        "CFG-USBINPROT-UBX" to 1L,
        "CFG-USBINPROT-RTCM3X" to 1L,
        "CFG-MSGOUT-UBX_NAV_PVT_USB" to 1L,
        "CFG-MSGOUT-UBX_NAV_HPPOSLLH_USB" to 1L,
        "CFG-MSGOUT-UBX_NAV_DOP_USB" to 1L,
        "CFG-MSGOUT-UBX_NAV_SAT_USB" to 1L,
        "CFG-MSGOUT-UBX_NAV_SIG_USB" to 1L,
        "CFG-MSGOUT-UBX_MON_RF_USB" to 1L,
        "CFG-MSGOUT-UBX_RXM_RTCM_USB" to 1L,
    )

    private val rtcmBase = listOf(
        "CFG-USBOUTPROT-RTCM3X" to 1L,
        "CFG-UART2OUTPROT-RTCM3X" to 1L,
        "CFG-MSGOUT-RTCM_3X_TYPE1005_USB" to 5L,
        "CFG-MSGOUT-RTCM_3X_TYPE1074_USB" to 1L,
        "CFG-MSGOUT-RTCM_3X_TYPE1084_USB" to 1L,
        "CFG-MSGOUT-RTCM_3X_TYPE1094_USB" to 1L,
        "CFG-MSGOUT-RTCM_3X_TYPE1124_USB" to 1L,
        "CFG-MSGOUT-RTCM_3X_TYPE1230_USB" to 5L,
        "CFG-MSGOUT-RTCM_3X_TYPE1005_UART2" to 5L,
        "CFG-MSGOUT-RTCM_3X_TYPE1074_UART2" to 1L,
        "CFG-MSGOUT-RTCM_3X_TYPE1084_UART2" to 1L,
        "CFG-MSGOUT-RTCM_3X_TYPE1094_UART2" to 1L,
        "CFG-MSGOUT-RTCM_3X_TYPE1124_UART2" to 1L,
        "CFG-MSGOUT-RTCM_3X_TYPE1230_UART2" to 5L,
        "CFG-MSGOUT-UBX_NAV_SVIN_USB" to 1L,
    )

    val all = listOf(
        Preset(
            "Monitor", "Enables the UBX messages that feed every screen of this app on USB at 1 Hz. NMEA output is left as it is.",
            monitorUsb + listOf("CFG-RATE-MEAS" to 1000L),
        ),
        Preset(
            "RTK rover", "5 Hz solution, RTCM3 input on, fixed ambiguity mode, pedestrian dynamic model.",
            monitorUsb + listOf(
                "CFG-RATE-MEAS" to 200L, "CFG-RATE-NAV" to 1L, "CFG-NAVHPG-DGNSSMODE" to 3L,
                "CFG-NAVSPG-DYNMODEL" to 3L, "CFG-TMODE-MODE" to 0L,
                "CFG-MSGOUT-UBX_NAV_SAT_USB" to 5L, "CFG-MSGOUT-UBX_NAV_SIG_USB" to 5L, "CFG-MSGOUT-UBX_MON_RF_USB" to 5L,
            ),
        ),
        Preset(
            "Base: survey-in", "Stationary model, 5 min / 2 m survey-in, MSM4 + 1005 + 1230 RTCM output (USB and UART2).",
            monitorUsb + rtcmBase + listOf(
                "CFG-RATE-MEAS" to 1000L, "CFG-NAVSPG-DYNMODEL" to 2L, "CFG-TMODE-MODE" to 1L,
                "CFG-TMODE-SVIN_MIN_DUR" to 300L, "CFG-TMODE-SVIN_ACC_LIMIT" to 20000L,
            ),
        ),
        Preset(
            "PPK raw logging", "RAWX and SFRBX on, 1 Hz. For post-processing together with a .ubx log.",
            monitorUsb + listOf("CFG-RATE-MEAS" to 1000L, "CFG-MSGOUT-UBX_RXM_RAWX_USB" to 1L, "CFG-MSGOUT-UBX_RXM_SFRBX_USB" to 1L),
        ),
    )
}
