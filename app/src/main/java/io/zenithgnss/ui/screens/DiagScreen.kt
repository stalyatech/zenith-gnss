package io.zenithgnss.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.zenithgnss.DiagState
import io.zenithgnss.LinkStatus
import io.zenithgnss.Receiver
import io.zenithgnss.ui.BtnKind
import io.zenithgnss.ui.Caps
import io.zenithgnss.ui.KButton
import io.zenithgnss.ui.Metric
import io.zenithgnss.ui.Panel
import io.zenithgnss.ui.Row2
import io.zenithgnss.ui.Segmented
import io.zenithgnss.ui.bytesText
import io.zenithgnss.ui.theme.K
import kotlinx.coroutines.delay

/** Diagnostics tab: link, protocol and event log as separate cards, plus report actions. */
@Composable
fun DiagScreen(receiver: Receiver, wide: Boolean) {
    val d by receiver.diag.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()
    // Cards come in pairs of equal height: counters, then log and raw bytes; the report spans the width.
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (wide) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LinkCard(d, Modifier.weight(1f).fillMaxHeight()); ProtocolCard(receiver, d, Modifier.weight(1f).fillMaxHeight())
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                EventLog(receiver, d, Modifier.weight(1f)); RawBytes(d, Modifier.weight(1f))
            }
        } else {
            LinkCard(d); ProtocolCard(receiver, d); EventLog(receiver, d); RawBytes(d)
        }
        ActionsCard(receiver)
    }
}

private val LOG_H = 420.dp

@Composable
private fun LinkCard(d: DiagState, modifier: Modifier = Modifier) {
    val p = K.p
    Panel(modifier, title = "USB link") {
        Row2 {
            Metric("Read", bytesText(d.readBytes), Modifier.weight(1f))
            Metric("Read calls", "${d.reads}", Modifier.weight(1f))
            Metric("Timeouts", "${d.readErrors}", Modifier.weight(1f), color = if (d.readErrors > 0) p.float else p.text)
        }
        Spacer(Modifier.height(10.dp))
        Row2 {
            Metric("Written", bytesText(d.writeBytes), Modifier.weight(1f))
            Metric("Write calls", "${d.writes}", Modifier.weight(1f))
            Metric("Write errors", "${d.writeFails}", Modifier.weight(1f), color = if (d.writeFails > 0) p.nofix else p.text)
        }
    }
}

@Composable
private fun ProtocolCard(receiver: Receiver, d: DiagState, modifier: Modifier = Modifier) {
    val p = K.p
    val nav by receiver.nav.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val badShare = if (d.packets + d.badFrames == 0L) 0.0 else d.badFrames * 100.0 / (d.packets + d.badFrames)
    Panel(modifier, title = "Protocol") {
        Row2 {
            Metric("Packets", "${d.packets}", Modifier.weight(1f))
            Metric("Bad frames", "${d.badFrames}", Modifier.weight(1f), color = if (badShare > 5) p.nofix else p.text)
            Metric("Bad share", "%.1f".format(badShare), Modifier.weight(1f), unit = "%")
        }
        Spacer(Modifier.height(10.dp))
        Row2 {
            Metric("Last NAV-PVT", if (nav.lastPvtAt == 0L) "never" else "%.0f".format(maxOf(0L, now - nav.lastPvtAt) / 1000.0), Modifier.weight(1f), unit = if (nav.lastPvtAt == 0L) "" else "s ago")
            Metric("Firmware", nav.version?.firmware ?: "–", Modifier.weight(1f))
            Metric("Module", nav.version?.module ?: "–", Modifier.weight(1f))
        }
    }
}

@Composable
private fun EventLog(receiver: Receiver, d: DiagState, modifier: Modifier = Modifier) {
    val p = K.p
    var filter by rememberSaveable { mutableStateOf("All") }
    val shown = d.lines.filter { l ->
        when (filter) {
            "Errors" -> listOf("ERROR", "fail", "NAK", "no ACK", "gap", "denied", "FAILED").any { l.contains(it, true) }
            "USB" -> listOf("USB", "usb", "claim", "endpoint", "openDevice", "Interface", "Device", "permission").any { l.contains(it) }
            else -> true
        }
    }
    Panel(modifier.height(LOG_H), title = "Event log · ${d.lines.size}", trailing = {
        Text("CLEAR", style = K.label, color = p.accent, modifier = Modifier.clickable { receiver.clearDiag() }.padding(4.dp))
    }) {
        Segmented(listOf("All", "Errors", "USB"), filter, { it }, { filter = it })
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().weight(1f).background(p.bg).padding(8.dp)) {
            val sc = rememberScrollState()
            LaunchedEffect(shown.size) { sc.scrollTo(sc.maxValue) }
            Column(Modifier.verticalScroll(sc).horizontalScroll(rememberScrollState())) {
                if (shown.isEmpty()) Text("Nothing logged.", style = K.small, color = p.faint)
                shown.forEach { l ->
                    val bad = filter != "Errors" && listOf("ERROR", "FAILED", "NAK", "gap").any { l.contains(it) }
                    Text(l, style = K.label.copy(fontFamily = K.mono, letterSpacing = K.small.letterSpacing), color = if (bad) p.float else p.dim)
                }
            }
        }
    }
}

@Composable
private fun RawBytes(d: DiagState, modifier: Modifier = Modifier) {
    val p = K.p
    Panel(modifier.height(LOG_H), title = "Last raw bytes received") {
        Text("${d.hex.count { it == '\n' } * 16} bytes, newest at the bottom", style = K.small, color = p.dim)
        Spacer(Modifier.height(8.dp))
        val sc = rememberScrollState()
        LaunchedEffect(d.hex) { sc.scrollTo(sc.maxValue) }
        Box(Modifier.fillMaxWidth().weight(1f).background(p.bg).padding(8.dp).verticalScroll(sc)) {
            Text(d.hex.ifEmpty { "– no data –" }, style = K.label.copy(fontFamily = K.mono, letterSpacing = K.small.letterSpacing), color = p.dim)
        }
    }
}

@Composable
private fun ActionsCard(receiver: Receiver) {
    val p = K.p
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val link by receiver.link.collectAsStateWithLifecycle()
    Panel(title = "Report") {
        Text("The report holds the counters, the event log and the last raw bytes. Send it when something looks wrong.", style = K.small, color = p.dim)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KButton("Share report", {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, receiver.diagReport())
                ctx.startActivity(Intent.createChooser(send, "Diagnostics report"))
            }, Modifier.weight(1f), BtnKind.PRIMARY)
            KButton("Copy", { clip.setText(AnnotatedString(receiver.diagReport())) }, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Caps("Write test")
        Spacer(Modifier.height(4.dp))
        Row {
            Text("Polls MON-VER and logs whether the receiver answered.", style = K.small, color = p.dim, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            KButton("Test write", { receiver.testPoll() }, enabled = link.status == LinkStatus.CONNECTED)
        }
    }
}
