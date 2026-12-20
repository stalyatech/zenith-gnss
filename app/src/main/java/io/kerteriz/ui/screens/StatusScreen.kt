package io.kerteriz.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.kerteriz.NavState
import io.kerteriz.Receiver
import io.kerteriz.core.quality.Grade
import io.kerteriz.core.quality.Scorecard
import io.kerteriz.core.ubx.NavPvt
import io.kerteriz.ui.Caps
import io.kerteriz.ui.Hairline
import io.kerteriz.ui.Metric
import io.kerteriz.ui.Panel
import io.kerteriz.ui.Row2
import io.kerteriz.ui.Tag
import io.kerteriz.ui.acc
import io.kerteriz.ui.dms
import io.kerteriz.ui.fixColor
import io.kerteriz.ui.fixLabel
import io.kerteriz.ui.grade
import io.kerteriz.ui.theme.K

@Composable
fun StatusScreen(receiver: Receiver, wide: Boolean) {
    val nav by receiver.nav.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()
    if (wide) {
        Row(Modifier.fillMaxSize().verticalScroll(scroll).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(12.dp)) { Position(nav); Accuracy(nav); Motion(nav) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { Card(nav); Base(nav); Device(nav) }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Position(nav); Accuracy(nav); Card(nav); Motion(nav); Base(nav); Device(nav)
        }
    }
}

@Composable
private fun Position(nav: NavState) {
    val p = K.p
    val pvt = nav.pvt
    val hp = nav.hp?.takeIf { it.valid }
    var dmsMode by rememberSaveable { mutableStateOf(false) }
    val clip = LocalClipboardManager.current
    val lat = hp?.lat ?: pvt?.lat
    val lon = hp?.lon ?: pvt?.lon
    Panel(pad = 0.dp) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(5.dp).fillMaxHeight().background(p.fixColor(pvt)))
            Column(Modifier.weight(1f).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fixLabel(pvt), style = K.title, color = p.fixColor(pvt))
                    Spacer(Modifier.weight(1f))
                    Text(if (dmsMode) "DMS" else "DEC", style = K.label, color = p.accent, modifier = Modifier.clickable { dmsMode = !dmsMode }.padding(6.dp))
                    Text("COPY", style = K.label, color = p.accent, modifier = Modifier.clickable {
                        if (lat != null && lon != null) clip.setText(AnnotatedString("%.9f, %.9f, %.4f".format(java.util.Locale.US, lat, lon, hp?.height ?: pvt?.height ?: 0.0)))
                    }.padding(6.dp))
                }
                Spacer(Modifier.height(10.dp))
                Caps("Latitude")
                Text(lat?.let { if (dmsMode) dms(it, true) else "%.9f°".format(it) } ?: "–", style = K.huge, color = p.text)
                Spacer(Modifier.height(6.dp))
                Caps("Longitude")
                Text(lon?.let { if (dmsMode) dms(it, false) else "%.9f°".format(it) } ?: "–", style = K.huge, color = p.text)
                Spacer(Modifier.height(12.dp))
                Row2 {
                    Metric("Ellipsoid height", (hp?.height ?: pvt?.height)?.let { "%.4f".format(it) } ?: "–", Modifier.weight(1f), "m")
                    Metric("Orthometric (MSL)", (hp?.hMsl ?: pvt?.hMsl)?.let { "%.4f".format(it) } ?: "–", Modifier.weight(1f), "m")
                }
                Spacer(Modifier.height(10.dp))
                Text(utc(pvt), style = K.small.copy(fontFamily = K.mono), color = p.dim)
            }
        }
    }
}

private fun utc(p: NavPvt?): String {
    if (p == null) return "UTC –"
    val t = "%04d-%02d-%02d  %02d:%02d:%02d UTC".format(p.year, p.month, p.day, p.hour, p.min, p.sec)
    return if (p.validTime) "$t · tAcc ${p.tAccNs} ns" else "$t · time not validated"
}

@Composable
private fun Accuracy(nav: NavState) {
    val pvt = nav.pvt
    val hp = nav.hp?.takeIf { it.valid }
    val (h, hu) = acc(hp?.hAcc ?: pvt?.hAcc)
    val (v, vu) = acc(hp?.vAcc ?: pvt?.vAcc)
    val used = nav.sats.count { it.used }
    val age = pvt?.corrAgeCode?.let { NavPvt.corrAgeLimit(it) }
    Panel(title = "Accuracy") {
        Row2 {
            Metric("Horizontal", h, Modifier.weight(1f), hu, style = K.big)
            Metric("Vertical", v, Modifier.weight(1f), vu, style = K.big)
        }
        Spacer(Modifier.height(14.dp))
        Row2 {
            Metric("PDOP", pvt?.let { "%.2f".format(it.pDop) } ?: "–", Modifier.weight(1f))
            Metric("HDOP", nav.dop?.let { "%.2f".format(it.h) } ?: "–", Modifier.weight(1f))
            Metric("In solution", "$used/${nav.sats.size}", Modifier.weight(1f))
            Metric("Corr. age", age?.let { if (it >= 999) ">120 s" else "<$it s" } ?: "none", Modifier.weight(1f))
        }
    }
}

@Composable
private fun Card(nav: NavState) {
    val p = K.p
    val age = nav.pvt?.corrAgeCode?.let { NavPvt.corrAgeLimit(it)?.toDouble() }
    val items = Scorecard.evaluate(nav.pvt, nav.sats, nav.rf, age)
    Panel(title = "Field report card") {
        items.forEachIndexed { i, it ->
            if (i > 0) Hairline(Modifier.padding(vertical = 9.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(92.dp)) {
                    Text(it.title, style = K.body.copy(fontWeight = FontWeight.SemiBold), color = p.text)
                }
                Column(Modifier.weight(1f)) {
                    Text(it.value, style = K.small.copy(fontFamily = K.mono), color = p.text)
                    Text(it.note, style = K.small, color = p.dim)
                }
                GradeBar(it.grade)
            }
        }
    }
}

/** Three-segment gauge: the number of filled segments shows the grade. */
@Composable
private fun GradeBar(g: Grade) {
    val p = K.p
    val filled = when (g) { Grade.GOOD -> 3; Grade.FAIR -> 2; Grade.POOR -> 1; Grade.NONE -> 0 }
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(3) { i ->
            Box(Modifier.width(10.dp).height(18.dp).background(if (i < filled) p.grade(g) else p.panelHi))
        }
    }
}

@Composable
private fun Motion(nav: NavState) {
    val pvt = nav.pvt
    Panel(title = "Motion") {
        Row2 {
            Metric("Ground speed", pvt?.let { "%.2f".format(it.gSpeed * 3.6) } ?: "–", Modifier.weight(1f), "km/s")
            Metric("Heading", pvt?.let { "%.1f°".format(it.headMot) } ?: "–", Modifier.weight(1f))
            Metric("Vertical speed", pvt?.let { "%.2f".format(-it.velD) } ?: "–", Modifier.weight(1f), "m/s")
        }
    }
}

@Composable
private fun Base(nav: NavState) {
    val p = K.p
    val s = nav.svin
    val r = nav.relPos
    if (s == null && r == null) return
    Panel(title = "Base / relative position") {
        if (s != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Survey-in", style = K.body.copy(fontWeight = FontWeight.SemiBold), color = p.text)
                Spacer(Modifier.width(8.dp))
                when {
                    s.valid -> Tag("done", p.fixed, true)
                    s.active -> Tag("running", p.float)
                    else -> Tag("inactive", p.dim)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row2 {
                Metric("Duration", "${s.durS}", Modifier.weight(1f), "s")
                Metric("Mean accuracy", "%.3f".format(s.meanAccM), Modifier.weight(1f), "m")
                Metric("Observations", "${s.obs}", Modifier.weight(1f))
            }
        }
        if (r != null) {
            if (s != null) Hairline(Modifier.padding(vertical = 12.dp))
            Row2 {
                Metric("Baseline length", "%.4f".format(r.length), Modifier.weight(1f), "m")
                Metric("Heading", "%.2f°".format(r.heading), Modifier.weight(1f))
                Metric("N / E / D", "%.3f %.3f %.3f".format(r.n, r.e, r.d), Modifier.weight(1.4f))
            }
        }
    }
}

@Composable
private fun Device(nav: NavState) {
    val p = K.p
    val v = nav.version ?: return
    Panel(title = "Receiver") {
        Row2 {
            Metric("Module", v.module ?: "–", Modifier.weight(1f))
            Metric("Firmware", v.firmware ?: v.sw, Modifier.weight(1f))
            Metric("Protocol", v.protocol ?: "–", Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Text(v.ext.filter { !it.startsWith("FWVER") && !it.startsWith("PROTVER") && !it.startsWith("MOD") }.joinToString(" · "), style = K.small.copy(fontFamily = K.mono), color = p.dim)
    }
}
