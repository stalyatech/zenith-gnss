package io.zenithgnss.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.zenithgnss.LinkStatus
import io.zenithgnss.Receiver
import io.zenithgnss.ui.BtnKind
import io.zenithgnss.ui.Caps
import io.zenithgnss.ui.KButton
import io.zenithgnss.ui.Metric
import io.zenithgnss.ui.Panel
import io.zenithgnss.ui.Row2
import io.zenithgnss.ui.bytesText
import io.zenithgnss.ui.theme.K

/** Diagnostics panel: live view of the USB and protocol layers, report sharing. */
@Composable
fun DiagPanel(receiver: Receiver, modifier: Modifier = Modifier, collapsible: Boolean = false) {
    val p = K.p
    val d by receiver.diag.collectAsStateWithLifecycle()
    val link by receiver.link.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var showHex by rememberSaveable { mutableStateOf(true) }
    var open by rememberSaveable { mutableStateOf(!collapsible) }
    if (!open) {
        // Folded to one line; only opened when something looks wrong.
        val bad = d.writeFails > 0 || (d.badFrames > d.packets && d.badFrames > 5)
        Panel(modifier, title = "USB diagnostics", trailing = {
            Text("SHOW", style = K.label, color = p.accent, modifier = Modifier.clickable { open = true }.padding(4.dp))
        }) {
            Text(
                "${bytesText(d.readBytes)} in · ${d.packets} packets · ${d.writeFails} write errors",
                style = K.small.copy(fontFamily = K.mono), color = if (bad) p.nofix else p.dim,
            )
        }
        return
    }
    Panel(modifier, title = "Diagnostics", trailing = {
        if (collapsible) Text("HIDE", style = K.label, color = p.accent, modifier = Modifier.clickable { open = false }.padding(4.dp))
        Text("CLEAR", style = K.label, color = p.accent, modifier = Modifier.clickable { receiver.clearDiag() }.padding(4.dp))
    }) {
        Row2 {
            Metric("USB read", bytesText(d.readBytes), Modifier.weight(1f))
            Metric("Read calls", "${d.reads}", Modifier.weight(1f))
            Metric("Timeouts", "${d.readErrors}", Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row2 {
            Metric("USB write", bytesText(d.writeBytes), Modifier.weight(1f))
            Metric("Write errors", "${d.writeFails}", Modifier.weight(1f), color = if (d.writeFails > 0) p.nofix else p.text)
            Metric("Packets / bad", "${d.packets} / ${d.badFrames}", Modifier.weight(1f), color = if (d.badFrames > d.packets && d.badFrames > 5) p.nofix else p.text)
        }
        Spacer(Modifier.height(12.dp))
        Caps("Log")
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().heightIn(max = 260.dp).background(p.bg).padding(8.dp)) {
            val sc = rememberScrollState()
            LaunchedEffect(d.lines.size) { sc.scrollTo(sc.maxValue) }
            Column(Modifier.verticalScroll(sc).horizontalScroll(rememberScrollState())) {
                if (d.lines.isEmpty()) Text("Nothing logged yet. Try connecting.", style = K.small, color = p.faint)
                d.lines.forEach { l ->
                    Text(l, style = K.label.copy(fontFamily = K.mono, letterSpacing = K.small.letterSpacing),
                        color = when { l.contains("ERROR") || l.contains("failed") || l.contains("NAK") || l.contains("no ") || l.contains("missing") -> p.nofix; l.contains("First") || l.contains("reply received") -> p.fixed; else -> p.text })
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row {
            Caps("Last raw bytes received", Modifier.weight(1f))
            Text(if (showHex) "HIDE" else "SHOW", style = K.label, color = p.accent, modifier = Modifier.clickable { showHex = !showHex }.padding(4.dp))
        }
        if (showHex) {
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth().background(p.bg).padding(8.dp)) {
                Text(d.hex.ifEmpty { "– no data –" }, style = K.label.copy(fontFamily = K.mono, letterSpacing = K.small.letterSpacing), color = p.dim)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KButton("Share report", {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, receiver.diagReport())
                ctx.startActivity(Intent.createChooser(send, "Diagnostics report"))
            }, Modifier.weight(1f), BtnKind.PRIMARY)
            KButton("Copy", { clip.setText(AnnotatedString(receiver.diagReport())) }, Modifier.weight(1f))
            KButton("Test write", { receiver.testPoll() }, Modifier.weight(1f), enabled = link.status == LinkStatus.CONNECTED)
        }
    }
}
