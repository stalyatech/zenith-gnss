package io.zenithgnss.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.zenithgnss.Receiver
import io.zenithgnss.core.cfg.ConfigKeys
import io.zenithgnss.core.ubx.Gnss
import io.zenithgnss.core.ubx.SatInfo
import io.zenithgnss.core.ubx.SigInfo
import io.zenithgnss.ui.Caps
import io.zenithgnss.ui.Panel
import io.zenithgnss.ui.PairRow
import androidx.compose.foundation.layout.fillMaxHeight
import io.zenithgnss.ui.Sharp
import io.zenithgnss.ui.gnss
import io.zenithgnss.ui.theme.K
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SkyScreen(receiver: Receiver, wide: Boolean) {
    val nav by receiver.nav.collectAsStateWithLifecycle()
    val trails by receiver.trails.collectAsStateWithLifecycle()
    val cfg by receiver.config.collectAsStateWithLifecycle()
    var hidden by rememberSaveable { mutableStateOf(setOf<Int>()) }
    var showTrails by rememberSaveable { mutableStateOf(true) }
    val mask = ConfigKeys.byName("CFG-NAVSPG-INFIL_MINELEV")?.let { k -> cfg.values[k.id]?.let { k.decode(it).toInt() } }
    val sats = nav.sats.filter { it.gnss.id !in hidden }
    val sigs = nav.sigs.filter { it.gnss.id !in hidden }

    val plot = @Composable { m: Modifier ->
        Panel(m, title = "Sky", trailing = {
            Text(if (showTrails) "TRAILS ON" else "TRAILS OFF", style = K.label, color = K.p.accent, modifier = Modifier.clickable { showTrails = !showTrails }.padding(4.dp))
        }) {
            SkyPlot(sats, if (showTrails) trails.filterKeys { (it shr 8) !in hidden } else emptyMap(), mask)
            Spacer(Modifier.height(10.dp))
            Legend(nav.sats, hidden) { id -> hidden = if (id in hidden) hidden - id else hidden + id }
        }
    }
    val bars = @Composable { m: Modifier ->
        Panel(m, title = "Signal strength (C/N0)") {
            SignalBars(sats, sigs)
            Spacer(Modifier.height(8.dp))
            Text("Solid bar L1/E1/B1, light bar L2/E5b/B2. Filled square below: used in the position solution.", style = K.small, color = K.p.dim)
        }
    }
    if (wide) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
            PairRow({ plot(Modifier) }, {
                // The signal table stretches so the right column ends level with the sky plot.
                Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    androidx.compose.runtime.CompositionLocalProvider(io.zenithgnss.ui.LocalPanelFill provides false) { bars(Modifier) }
                    io.zenithgnss.ui.Fill(Modifier.weight(1f)) { SignalTable(sigs) }
                }
            })
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            plot(Modifier); bars(Modifier); SignalTable(sigs)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(all: List<SatInfo>, hidden: Set<Int>, toggle: (Int) -> Unit) {
    val p = K.p
    val groups = all.groupBy { it.gnss }.toSortedMap(compareBy { it.id })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        groups.forEach { (g, list) ->
            val off = g.id in hidden
            Row(
                Modifier.border(1.dp, if (off) p.line else p.gnss(g), Sharp).clickable { toggle(g.id) }.padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(8.dp).height(8.dp).background(if (off) p.faint else p.gnss(g)))
                Spacer(Modifier.width(6.dp))
                Text(g.label, style = K.small, color = if (off) p.faint else p.text)
                Spacer(Modifier.width(6.dp))
                Text("${list.count { it.used }}/${list.size}", style = K.small.copy(fontFamily = K.mono), color = p.dim)
            }
        }
    }
}

@Composable
private fun SkyPlot(sats: List<SatInfo>, trails: Map<Int, List<Pair<Float, Float>>>, mask: Int?) {
    val p = K.p
    val tm = rememberTextMeasurer()
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
        val r = size.minDimension / 2f - 18.dp.toPx()
        val c = Offset(size.width / 2f, size.height / 2f)
        fun pos(az: Float, el: Float): Offset {
            val rr = r * (90f - el) / 90f
            val a = Math.toRadians(az.toDouble())
            return Offset(c.x + rr * sin(a).toFloat(), c.y - rr * cos(a).toFloat())
        }
        // grid
        listOf(0f, 30f, 60f).forEach { el -> drawCircle(p.line, r * (90f - el) / 90f, c, style = Stroke(1.dp.toPx())) }
        for (az in 0 until 360 step 30) drawLine(p.line, c, pos(az.toFloat(), 0f), 1.dp.toPx())
        if (mask != null && mask > 0) drawCircle(p.accent.copy(alpha = .7f), r * (90f - mask) / 90f, c,
            style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))))
        val lbl = TextStyle(color = p.dim, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        listOf("N" to 0f, "E" to 90f, "S" to 180f, "W" to 270f).forEach { (t, az) ->
            val o = pos(az, -11f)
            centerText(tm, t, o, lbl)
        }
        listOf(30, 60).forEach { el -> drawText(tm, "$el°", Offset(c.x + 4f, c.y - r * (90f - el) / 90f + 2f), TextStyle(color = p.faint, fontSize = 9.sp)) }

        // trails
        trails.forEach { (key, pts) ->
            if (pts.size < 2) return@forEach
            val col = p.gnss(Gnss.of(key shr 8)).copy(alpha = .35f)
            val path = Path()
            pts.forEachIndexed { i, (az, el) -> val o = pos(az, el); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
            drawPath(path, col, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }

        // satellites
        val rad = 11.dp.toPx()
        sats.filter { it.elev >= 0 && it.azim >= 0 }.sortedBy { it.used }.forEach { s ->
            val o = pos(s.azim.toFloat(), s.elev.toFloat())
            val col = p.gnss(s.gnss)
            if (s.used) drawCircle(col, rad, o) else {
                drawCircle(p.panel, rad, o); drawCircle(col, rad, o, style = Stroke(1.5.dp.toPx()))
            }
            centerText(tm, s.svId.toString(), o, TextStyle(color = if (s.used) (if (p.dark) p.bg else androidx.compose.ui.graphics.Color.White) else col, fontSize = 9.sp, fontWeight = FontWeight.Bold))
        }
    }
}

private fun DrawScope.centerText(tm: TextMeasurer, t: String, o: Offset, style: TextStyle) {
    val l = tm.measure(t, style)
    drawText(l, topLeft = Offset(o.x - l.size.width / 2f, o.y - l.size.height / 2f))
}

@Composable
private fun SignalBars(sats: List<SatInfo>, sigs: List<SigInfo>) {
    val p = K.p
    val tm = rememberTextMeasurer()
    val bySat = remember(sigs) { sigs.groupBy { it.satKey } }
    val list = sats.sortedWith(compareBy({ it.gnss.id }, { it.svId }))
    val colW = 30.dp
    Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Canvas(Modifier.width(colW * maxOf(list.size, 8) + 28.dp).height(190.dp)) {
            val left = 28.dp.toPx()
            val top = 6.dp.toPx()
            val bottom = size.height - 34.dp.toPx()
            val h = bottom - top
            fun y(cno: Int) = bottom - h * (cno.coerceIn(0, 55) / 55f)
            listOf(20, 30, 40, 50).forEach { v ->
                drawLine(p.line, Offset(left, y(v)), Offset(size.width, y(v)), 1f)
                drawText(tm, "$v", Offset(0f, y(v) - 7.dp.toPx()), TextStyle(color = p.faint, fontSize = 9.sp, fontFamily = K.mono))
            }
            val cw = colW.toPx()
            list.forEachIndexed { i, s ->
                val x0 = left + i * cw + 3.dp.toPx()
                val bw = (cw - 8.dp.toPx()) / 2f
                val col = p.gnss(s.gnss)
                val ss = bySat[s.key].orEmpty()
                val l1 = ss.filter { it.band == 1 }.maxOfOrNull { it.cno } ?: s.cno
                val l2 = ss.filter { it.band != 1 }.maxOfOrNull { it.cno } ?: 0
                drawRect(col, Offset(x0, y(l1)), Size(bw, bottom - y(l1)))
                if (l2 > 0) drawRect(col.copy(alpha = .45f), Offset(x0 + bw + 2.dp.toPx(), y(l2)), Size(bw, bottom - y(l2)))
                val mark = 6.dp.toPx()
                val my = bottom + 5.dp.toPx()
                if (s.used) drawRect(p.text, Offset(x0 + bw - mark / 2, my), Size(mark, mark))
                else drawRect(p.faint, Offset(x0 + bw - mark / 2, my), Size(mark, mark), style = Stroke(1f))
                val l = tm.measure(s.label, TextStyle(color = p.dim, fontSize = 8.5.sp, fontFamily = K.mono))
                drawText(l, topLeft = Offset(x0 + bw - l.size.width / 2f, my + mark + 3.dp.toPx()))
            }
        }
    }
}

@Composable
private fun SignalTable(sigs: List<SigInfo>) {
    val p = K.p
    if (sigs.isEmpty()) return
    val bands = sigs.groupBy { it.gnss to it.name }.toSortedMap(compareBy({ it.first.id }, { it.second }))
    Panel(title = "Signal summary") {
        Row(Modifier.padding(bottom = 6.dp)) {
            Caps("Signal", Modifier.weight(1.4f)); Caps("Tracked", Modifier.weight(1f)); Caps("Code/phase", Modifier.weight(1f)); Caps("Avg C/N0", Modifier.weight(1f))
        }
        bands.forEach { (k, l) ->
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1.4f), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(3.dp).height(14.dp).background(p.gnss(k.first)))
                    Spacer(Modifier.width(6.dp))
                    Text("${k.first.label} ${k.second}", style = K.small, color = p.text)
                }
                Text("${l.size}", style = K.small.copy(fontFamily = K.mono), color = p.text, modifier = Modifier.weight(1f))
                Text("${l.count { it.prUsed }}/${l.count { it.crUsed }}", style = K.small.copy(fontFamily = K.mono), color = p.text, modifier = Modifier.weight(1f))
                val avg = l.filter { it.cno > 0 }.map { it.cno }.average().takeIf { !it.isNaN() }
                Text(avg?.let { "%.1f".format(it) } ?: "–", style = K.small.copy(fontFamily = K.mono), color = p.text, modifier = Modifier.weight(1f))
            }
        }
    }
}
