package io.zenithgnss.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.zenithgnss.NavState
import io.zenithgnss.Receiver
import io.zenithgnss.SessionQuality
import io.zenithgnss.core.ubx.RfBlock
import io.zenithgnss.ui.BtnKind
import io.zenithgnss.ui.Caps
import io.zenithgnss.ui.Hairline
import io.zenithgnss.ui.KButton
import io.zenithgnss.ui.Metric
import io.zenithgnss.ui.Panel
import io.zenithgnss.ui.PairRow
import io.zenithgnss.ui.Row2
import io.zenithgnss.ui.Tag
import io.zenithgnss.ui.theme.K
import io.zenithgnss.ui.theme.Palette
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

private fun Palette.fixClassColor(c: Int) = when (c) { 4 -> fixed; 3 -> float; 2 -> dgnss; 1 -> fix3d; else -> nofix }
private val fixNames = listOf("None", "3D", "DGNSS", "Float", "Fixed")

/** Formats metres in a readable unit. */
private fun len(m: Double): String = when {
    m < 0.01 -> "%.1f mm".format(m * 1000)
    m < 1 -> "%.1f cm".format(m * 100)
    else -> "%.2f m".format(m)
}

@Composable
fun QualityScreen(receiver: Receiver, wide: Boolean) {
    val q by receiver.quality.collectAsStateWithLifecycle()
    val nav by receiver.nav.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()
    val left = @Composable { Session(q) { receiver.resetSession() }; Scatter(q); Spread(q) }
    val right = @Composable { AccSeries(q); Rf(nav.rf); CnoHist(q) }
    if (wide) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PairRow({ Session(q) { receiver.resetSession() } }, { AccSeries(q) })
            PairRow({ Scatter(q) }, { Rf(nav.rf) })
            PairRow({ Spread(q) }, { CnoHist(q) })
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { left(); right() }
    }
}

@Composable
private fun Session(q: SessionQuality, onReset: () -> Unit) {
    val p = K.p
    val total = q.secondsByFix.sum().coerceAtLeast(1)
    Panel(title = "Session", trailing = { KButton("Reset", onReset, kind = BtnKind.GHOST) }) {
        Row2 {
            Metric("Duration", "%d:%02d".format(total / 60, total % 60), Modifier.weight(1f))
            Metric("First fix", q.ttffS?.let { "%.0f s".format(it) } ?: "–", Modifier.weight(1f))
            Metric("First RTK fix", q.ttRtkFixS?.let { "%.0f s".format(it) } ?: "–", Modifier.weight(1f))
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().height(14.dp)) {
            for (c in 4 downTo 0) {
                val s = q.secondsByFix[c]
                if (s > 0) Box(Modifier.weight(s.toFloat()).fillMaxHeight().background(p.fixClassColor(c)))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (c in 4 downTo 0) {
                val s = q.secondsByFix[c]
                if (s == 0) continue
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(8.dp).height(8.dp).background(p.fixClassColor(c)))
                    Spacer(Modifier.width(4.dp))
                    Text("${fixNames[c]} ${100 * s / total}%", style = K.small, color = p.dim)
                }
            }
        }
    }
}

@Composable
private fun Scatter(q: SessionQuality) {
    val p = K.p
    val st = q.stats
    val tm = rememberTextMeasurer()
    Panel(title = "Position scatter (east / north)") {
        if (st == null) {
            Text("Keep the receiver static; statistics build up as positions arrive.", style = K.small, color = p.dim)
            return@Panel
        }
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val c = Offset(size.width / 2, size.height / 2)
            val half = size.minDimension / 2 - 8.dp.toPx()
            val extent = niceCeil(max(st.cep95 * 1.6, st.points.maxOfOrNull { kotlin.math.hypot(it.e, it.n) } ?: 0.0).coerceAtLeast(0.002))
            val k = (half / extent).toFloat()
            drawLine(p.line, Offset(c.x - half, c.y), Offset(c.x + half, c.y), 1f)
            drawLine(p.line, Offset(c.x, c.y - half), Offset(c.x, c.y + half), 1f)
            for (i in 1..2) drawCircle(p.line, half * i / 2f, c, style = Stroke(1f))
            st.points.forEach { pt ->
                drawCircle(p.fixClassColor(pt.fix).copy(alpha = .75f), 2.2.dp.toPx(), Offset(c.x + (pt.e * k).toFloat(), c.y - (pt.n * k).toFloat()))
            }
            drawCircle(p.text, (st.cep50 * k).toFloat(), c, style = Stroke(1.5.dp.toPx()))
            drawCircle(p.accent, (st.cep95 * k).toFloat(), c, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))))
            val ls = TextStyle(color = p.faint, fontSize = 9.sp, fontFamily = K.mono)
            drawText(tm, len(extent / 2), Offset(c.x + half / 2 + 3, c.y - 14.dp.toPx()), ls)
            drawText(tm, len(extent), Offset(c.x + half - 50.dp.toPx(), c.y + 3), ls)
            drawText(tm, "N", Offset(c.x + 4, c.y - half), TextStyle(color = p.dim, fontSize = 10.sp, fontWeight = FontWeight.Bold))
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LegendLine(p.text, "CEP50 ${len(st.cep50)}")
            LegendLine(p.accent, "CEP95 ${len(st.cep95)}")
        }
    }
}

@Composable
private fun LegendLine(c: Color, t: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(14.dp).height(2.dp).background(c))
        Spacer(Modifier.width(6.dp))
        Text(t, style = K.small.copy(fontFamily = K.mono), color = K.p.text)
    }
}

private fun niceCeil(x: Double): Double {
    val e = 10.0.pow(kotlin.math.floor(log10(x)))
    val m = x / e
    val n = when { m <= 1 -> 1.0; m <= 2 -> 2.0; m <= 5 -> 5.0; else -> 10.0 }
    return n * e
}

@Composable
private fun Spread(q: SessionQuality) {
    val st = q.stats ?: return
    Panel(title = "Repeatability · ${st.count} samples") {
        Row2 {
            Metric("Std east", len(st.sdE), Modifier.weight(1f))
            Metric("Std north", len(st.sdN), Modifier.weight(1f))
            Metric("Std up", len(st.sdU), Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Row2 {
            Metric("2DRMS", len(st.drms2), Modifier.weight(1f))
            Metric("CEP95", len(st.cep95), Modifier.weight(1f))
            Metric("Max", len(st.maxH), Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Mean: %.9f, %.9f, %.4f m".format(java.util.Locale.US, st.meanLat, st.meanLon, st.meanH),
            style = K.small.copy(fontFamily = K.mono), color = K.p.dim,
        )
    }
}

@Composable
private fun AccSeries(q: SessionQuality) {
    val p = K.p
    val tm = rememberTextMeasurer()
    Panel(title = "Estimated accuracy · last ${q.hAccSeries.size} s") {
        if (q.hAccSeries.size < 2) { Text("Waiting for data…", style = K.small, color = p.dim); return@Panel }
        Canvas(Modifier.fillMaxWidth().height(150.dp)) {
            // Logarithmic axis: metres down to millimetres on one chart.
            val lo = -3.0; val hi = 1.5
            fun y(v: Float) = (size.height * (1 - ((log10(v.coerceAtLeast(0.001f).toDouble()) - lo) / (hi - lo)))).toFloat()
            listOf(0.001f to "1 mm", 0.01f to "1 cm", 0.1f to "10 cm", 1f to "1 m", 10f to "10 m").forEach { (v, t) ->
                drawLine(p.line, Offset(0f, y(v)), Offset(size.width, y(v)), 1f)
                drawText(tm, t, Offset(2f, y(v) - 12.dp.toPx()), TextStyle(color = p.faint, fontSize = 9.sp, fontFamily = K.mono))
            }
            fun series(s: List<Float>, col: Color) {
                val n = s.size
                val path = Path()
                s.forEachIndexed { i, v -> val x = size.width * i / (n - 1).coerceAtLeast(1); if (i == 0) path.moveTo(x, y(v)) else path.lineTo(x, y(v)) }
                drawPath(path, col, style = Stroke(1.6.dp.toPx()))
            }
            series(q.vAccSeries, p.dim)
            series(q.hAccSeries, p.accent)
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { LegendLine(p.accent, "Horizontal"); LegendLine(p.dim, "Vertical") }
    }
}

@Composable
private fun Rf(blocks: List<RfBlock>) {
    val p = K.p
    Panel(title = "RF and interference (MON-RF)") {
        if (blocks.isEmpty()) { Text("No MON-RF messages. Enable them in Config > Messages.", style = K.small, color = p.dim); return@Panel }
        blocks.forEachIndexed { i, b ->
            if (i > 0) Hairline(Modifier.padding(vertical = 12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(b.bandLabel, style = K.body.copy(fontWeight = FontWeight.SemiBold), color = p.text, modifier = Modifier.weight(1f))
                Tag("antenna ${b.antStatusText}", if (b.antStatus == 2) p.fixed else if (b.antStatus >= 3) p.nofix else p.dim)
                Spacer(Modifier.width(6.dp))
                Tag(b.jammingText, when (b.jammingState) { 1 -> p.fixed; 2 -> p.float; 3 -> p.nofix; else -> p.dim })
            }
            Spacer(Modifier.height(10.dp))
            Meter("CW jamming indicator", b.jamInd / 255f, "${b.jamInd}", if (b.jamInd > 100) p.nofix else if (b.jamInd > 40) p.float else p.fixed)
            Spacer(Modifier.height(8.dp))
            Meter("AGC", (b.agcPercent / 100).toFloat(), "%.0f%%".format(b.agcPercent), p.dgnss)
            Spacer(Modifier.height(8.dp))
            Row2 {
                Metric("Noise", "${b.noisePerMs}", Modifier.weight(1f), "/ms")
                Metric("I offset/mag", "${b.ofsI} / ${b.magI}", Modifier.weight(1f))
                Metric("Q offset/mag", "${b.ofsQ} / ${b.magQ}", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Meter(label: String, f: Float, value: String, color: Color) {
    val p = K.p
    Column {
        Row { Caps(label, Modifier.weight(1f)); Text(value, style = K.small.copy(fontFamily = K.mono), color = p.text) }
        Spacer(Modifier.height(4.dp))
        Canvas(Modifier.fillMaxWidth().height(8.dp)) {
            drawRect(p.panelHi)
            drawRect(color, size = Size(size.width * f.coerceIn(0f, 1f), size.height))
            for (i in 1 until 10) drawLine(p.panel, Offset(size.width * i / 10, 0f), Offset(size.width * i / 10, size.height), 1.dp.toPx())
        }
    }
}

@Composable
private fun CnoHist(q: SessionQuality) {
    val p = K.p
    val tm = rememberTextMeasurer()
    if (q.cnoL1.isEmpty() && q.cnoL2.isEmpty()) return
    Panel(title = "C/N0 distribution") {
        val bins = (15..54 step 3).toList()
        fun hist(v: List<Int>) = bins.map { b -> v.count { it in b until b + 3 } }
        val h1 = hist(q.cnoL1); val h2 = hist(q.cnoL2)
        val mx = max(h1.maxOrNull() ?: 1, h2.maxOrNull() ?: 1).coerceAtLeast(1)
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val bottom = size.height - 14.dp.toPx()
            val w = size.width / bins.size
            bins.forEachIndexed { i, b ->
                val x = i * w
                val a = bottom * h1[i] / mx; val c = bottom * h2[i] / mx
                drawRect(p.accent, Offset(x + 2, bottom - a), Size(w / 2 - 3, a))
                drawRect(p.dgnss, Offset(x + w / 2, bottom - c), Size(w / 2 - 3, c))
                if (i % 2 == 0) drawText(tm, "$b", Offset(x, bottom + 2), TextStyle(color = p.faint, fontSize = 9.sp, fontFamily = K.mono))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LegendLine(p.accent, "L1 band · avg %.1f".format(q.cnoL1.average().takeIf { !it.isNaN() } ?: 0.0))
            LegendLine(p.dgnss, "L2/L5 band · avg %.1f".format(q.cnoL2.average().takeIf { !it.isNaN() } ?: 0.0))
        }
    }
}

@Composable
internal fun Corrections(nav: NavState) {
    val p = K.p
    if (nav.rtcmIn.isEmpty()) return
    val now = System.currentTimeMillis()
    Panel(title = "Corrections received (RXM-RTCM)") {
        Row(Modifier.padding(bottom = 4.dp)) { Caps("Message", Modifier.weight(1f)); Caps("Count", Modifier.weight(1f)); Caps("Age", Modifier.weight(1f)); Caps("Status", Modifier.weight(1f)) }
        nav.rtcmIn.toSortedMap().forEach { (t, s) ->
            Row(Modifier.padding(vertical = 3.dp)) {
                Text("$t", style = K.small.copy(fontFamily = K.mono), color = p.text, modifier = Modifier.weight(1f))
                Text("${s.count}", style = K.small.copy(fontFamily = K.mono), color = p.text, modifier = Modifier.weight(1f))
                Text("%.0f s".format((now - s.lastAt) / 1000.0), style = K.small.copy(fontFamily = K.mono), color = p.text, modifier = Modifier.weight(1f))
                Text(if (s.crcFailed > 0) "CRC ${s.crcFailed}" else if (s.used) "in use" else "received",
                    style = K.small, color = if (s.crcFailed > 0) p.nofix else if (s.used) p.fixed else p.dim, modifier = Modifier.weight(1f))
            }
        }
    }
}
