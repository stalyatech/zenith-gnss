package io.zenithgnss.core.quality

import io.zenithgnss.core.ubx.Carrier
import io.zenithgnss.core.ubx.NavPvt
import io.zenithgnss.core.ubx.RfBlock
import io.zenithgnss.core.ubx.SatInfo

enum class Grade { GOOD, FAIR, POOR, NONE }

data class ScoreItem(val title: String, val value: String, val grade: Grade, val note: String)

/**
 * Field report card: grades live data under five headings, following the questions a
 * surveyor asks in the field. Thresholds follow typical open-sky F9P behaviour.
 */
object Scorecard {
    fun evaluate(pvt: NavPvt?, sats: List<SatInfo>, rf: List<RfBlock>, corrAgeS: Double?): List<ScoreItem> {
        val used = sats.filter { it.used }
        val list = ArrayList<ScoreItem>()

        // 1. Sky visibility
        val nUsed = used.size
        val systems = used.map { it.gnss }.distinct().size
        list += ScoreItem(
            "Sky", "$nUsed sats · $systems systems",
            when { sats.isEmpty() -> Grade.NONE; nUsed >= 20 && systems >= 3 -> Grade.GOOD; nUsed >= 12 -> Grade.FAIR; else -> Grade.POOR },
            when { sats.isEmpty() -> "No satellite data"; nUsed < 12 -> "Obstruction or high elevation mask"; else -> "Enough satellites in solution" },
        )

        // 2. Signal strength (mean C/N0 of the best 8 satellites in the solution)
        val top = used.map { it.cno }.sortedDescending().take(8)
        val avg = if (top.isEmpty()) 0.0 else top.average()
        list += ScoreItem(
            "Signal", if (top.isEmpty()) "–" else "%.0f dBHz".format(avg),
            when { top.isEmpty() -> Grade.NONE; avg >= 44 -> Grade.GOOD; avg >= 38 -> Grade.FAIR; else -> Grade.POOR },
            when { top.isEmpty() -> "Not measured"; avg < 38 -> "Check antenna placement or cable loss"; avg < 44 -> "Acceptable"; else -> "Strong signal" },
        )

        // 3. Interference / RF
        val worstJam = rf.maxOfOrNull { it.jamInd } ?: -1
        val worstState = rf.maxOfOrNull { it.jammingState } ?: 0
        val antBad = rf.any { it.antStatus == 3 || it.antStatus == 4 }
        list += ScoreItem(
            "Interference", if (rf.isEmpty()) "–" else "jam ${worstJam}/255",
            when { rf.isEmpty() -> Grade.NONE; antBad || worstState >= 3 || worstJam > 100 -> Grade.POOR; worstState == 2 || worstJam > 40 -> Grade.FAIR; else -> Grade.GOOD },
            when { rf.isEmpty() -> "MON-RF not enabled"; antBad -> "Antenna line fault"; worstState >= 2 -> "Receiver reports interference"; worstJam > 40 -> "Narrow-band signal present"; else -> "Clean spectrum" },
        )

        // 4. Geometry
        val pdop = pvt?.takeIf { it.fixType >= 2 }?.pDop
        list += ScoreItem(
            "Geometry", pdop?.let { "PDOP %.2f".format(it) } ?: "–",
            when { pdop == null -> Grade.NONE; pdop <= 1.5 -> Grade.GOOD; pdop <= 3.0 -> Grade.FAIR; else -> Grade.POOR },
            when { pdop == null -> "No solution"; pdop > 3 -> "Weak satellite geometry"; else -> "Good satellite geometry" },
        )

        // 5. Solution
        val sol = when {
            pvt == null || pvt.fixType == 0 -> ScoreItem("Solution", "no fix", Grade.NONE, "Receiver has no position")
            pvt.carrier == Carrier.FIXED -> ScoreItem("Solution", "RTK fixed", if (pvt.hAcc < 0.05) Grade.GOOD else Grade.FAIR, "Centimetre level")
            pvt.carrier == Carrier.FLOAT -> ScoreItem("Solution", "RTK float", Grade.FAIR,
                if (corrAgeS != null && corrAgeS > 10) "Corrections are late" else "Resolving integer ambiguities")
            pvt.diffSoln -> ScoreItem("Solution", "DGNSS", Grade.FAIR, "Code-corrected solution")
            else -> ScoreItem("Solution", if (pvt.fixType == 3) "3D" else "${pvt.fixType}", if (pvt.hAcc < 2) Grade.FAIR else Grade.POOR,
                "No corrections, connect NTRIP")
        }
        list += sol
        return list
    }
}
