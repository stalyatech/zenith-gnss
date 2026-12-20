package io.kerteriz.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.kerteriz.NtripStatus
import io.kerteriz.Receiver
import io.kerteriz.ui.BtnKind
import io.kerteriz.ui.Caps
import io.kerteriz.ui.Dot
import io.kerteriz.ui.Hairline
import io.kerteriz.ui.KButton
import io.kerteriz.ui.KField
import io.kerteriz.ui.KSwitch
import io.kerteriz.ui.Metric
import io.kerteriz.ui.Panel
import io.kerteriz.ui.Row2
import io.kerteriz.ui.Segmented
import io.kerteriz.ui.Tag
import io.kerteriz.ui.bytesText
import io.kerteriz.ui.theme.K
import kotlinx.coroutines.delay

@Composable
fun StreamScreen(receiver: Receiver, wide: Boolean) {
    val scroll = rememberScrollState()
    if (wide) {
        Row(Modifier.fillMaxSize().verticalScroll(scroll).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { DiagPanel(receiver); Ntrip(receiver); Recording(receiver); Rates(receiver) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { Console(receiver) }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DiagPanel(receiver); Ntrip(receiver); Recording(receiver); Rates(receiver); Console(receiver)
        }
    }
}

@Composable
private fun Ntrip(receiver: Receiver) {
    val p = K.p
    val st by receiver.ntrip.collectAsStateWithLifecycle()
    val c = st.config
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val off = st.status == NtripStatus.OFF || st.status == NtripStatus.ERROR
    Panel(title = "NTRIP correction client", trailing = {
        when (st.status) {
            NtripStatus.STREAMING -> Tag("streaming", p.fixed, true)
            NtripStatus.CONNECTING -> Tag("connecting", p.float)
            NtripStatus.ERROR -> Tag("error", p.nofix)
            NtripStatus.OFF -> Tag("off", p.dim)
        }
    }) {
        Row2 {
            KField(c.host, { receiver.setNtripConfig(c.copy(host = it.trim())) }, Modifier.weight(3f), "Host", "e.g. rtk.example.net")
            KField(c.port.toString(), { v -> v.toIntOrNull()?.let { receiver.setNtripConfig(c.copy(port = it)) } }, Modifier.weight(1.2f), "Port", number = true)
        }
        Spacer(Modifier.height(10.dp))
        KField(c.mount, { receiver.setNtripConfig(c.copy(mount = it.trim())) }, label = "Mountpoint", placeholder = "MOUNT")
        Spacer(Modifier.height(10.dp))
        Row2 {
            KField(c.user, { receiver.setNtripConfig(c.copy(user = it)) }, Modifier.weight(1f), "User")
            KField(c.pass, { receiver.setNtripConfig(c.copy(pass = it)) }, Modifier.weight(1f), "Password", password = true)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Send position to caster (GGA)", style = K.body, color = p.text)
                Text("Needed for VRS and nearest-base networks. Every 10 s.", style = K.small, color = p.dim)
            }
            KSwitch(c.sendGga, { receiver.setNtripConfig(c.copy(sendGga = it)) })
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (off) KButton("Connect", { receiver.startNtrip() }, Modifier.weight(1f), BtnKind.PRIMARY)
            else KButton("Stop", { receiver.stopNtrip() }, Modifier.weight(1f), BtnKind.DANGER)
            KButton(if (st.mountsBusy) "Fetching…" else "Sourcetable", { receiver.fetchMounts() }, Modifier.weight(1f), enabled = !st.mountsBusy && c.host.isNotBlank())
        }
        st.error?.let { Spacer(Modifier.height(8.dp)); Text(it, style = K.small, color = p.nofix) }
        if (st.status != NtripStatus.OFF) {
            Spacer(Modifier.height(12.dp))
            Row2 {
                Metric("Received", bytesText(st.bytes), Modifier.weight(1f))
                Metric("Last data", if (st.lastDataAt == 0L) "–" else "%.0f s".format((now - st.lastDataAt) / 1000.0), Modifier.weight(1f))
                Metric("Last GGA", if (st.ggaSentAt == 0L) "–" else "%.0f s".format((now - st.ggaSentAt) / 1000.0), Modifier.weight(1f))
            }
        }
        if (st.mounts.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Caps("Mountpoints · ${st.mounts.size}")
            Spacer(Modifier.height(4.dp))
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                st.mounts.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().clickable { receiver.setNtripConfig(c.copy(mount = m.name)) }
                            .background(if (m.name == c.mount) p.panelHi else androidx.compose.ui.graphics.Color.Transparent)
                            .padding(vertical = 7.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(m.name, style = K.small.copy(fontFamily = K.mono, fontWeight = FontWeight.SemiBold), color = p.text)
                            Text("${m.format} · ${m.nav} · ${m.identifier}", style = K.label, color = p.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (m.nmea) Tag("GGA", p.dim)
                    }
                    Hairline()
                }
            }
        }
    }
}

@Composable
private fun Recording(receiver: Receiver) {
    val p = K.p
    val r by receiver.record.collectAsStateWithLifecycle()
    Panel(title = "Raw logging (.ubx)") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (r.active) { Dot(p.nofix, 10.dp); Spacer(Modifier.width(8.dp)) }
            Column(Modifier.weight(1f)) {
                Text(if (r.active) "Recording · ${bytesText(r.bytes)}" else if (r.path != null) "Last log · ${bytesText(r.bytes)}" else "Not recording", style = K.body, color = p.text)
                r.path?.let { Text(it, style = K.small.copy(fontFamily = K.mono), color = p.dim) }
            }
            if (r.active) KButton("Stop", { receiver.stopRecording() }, kind = BtnKind.DANGER)
            else KButton("Record", { receiver.startRecording() }, kind = BtnKind.PRIMARY)
        }
        Spacer(Modifier.height(8.dp))
        Text("Every byte from the receiver is written as-is; opens in u-center, RTKLIB and Emlid Studio. Use the 'PPK raw logging' profile for PPK.", style = K.small, color = p.dim)
    }
}

@Composable
private fun Rates(receiver: Receiver) {
    val p = K.p
    val msgs by receiver.msgs.collectAsStateWithLifecycle()
    val link by receiver.link.collectAsStateWithLifecycle()
    Panel(title = "Message traffic") {
        Row2 {
            Metric("In", bytesText(link.bytesIn), Modifier.weight(1f))
            Metric("Out", bytesText(link.bytesOut), Modifier.weight(1f))
            Metric("Types", "${msgs.size}", Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.padding(bottom = 4.dp)) { Caps("Message", Modifier.weight(1.6f)); Caps("Hz", Modifier.weight(0.7f)); Caps("Count", Modifier.weight(1f)); Caps("Size", Modifier.weight(0.8f)) }
        msgs.forEach { m ->
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1.6f), verticalAlignment = Alignment.CenterVertically) {
                    Text(m.kind.take(1), style = K.label.copy(fontFamily = K.mono), color = when (m.kind) { "UBX" -> p.accent; "NMEA" -> p.dgnss; else -> p.float })
                    Spacer(Modifier.width(6.dp))
                    Text(m.name, style = K.small.copy(fontFamily = K.mono), color = p.text)
                }
                Text("%.0f".format(m.hz), style = K.small.copy(fontFamily = K.mono), color = if (m.hz > 0) p.text else p.faint, modifier = Modifier.weight(0.7f))
                Text("${m.count}", style = K.small.copy(fontFamily = K.mono), color = p.dim, modifier = Modifier.weight(1f))
                Text("${m.lastLen}", style = K.small.copy(fontFamily = K.mono), color = p.dim, modifier = Modifier.weight(0.8f))
            }
        }
    }
}

@Composable
private fun Console(receiver: Receiver) {
    val p = K.p
    val lines by receiver.console.collectAsStateWithLifecycle()
    val paused by receiver.consolePaused.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf("All") }
    var raw by rememberSaveable { mutableStateOf("") }
    var reply by remember { mutableStateOf<String?>(null) }
    val shown = lines.filter {
        when (filter) { "UBX" -> it.kind == 'U'; "NMEA" -> it.kind == 'N'; "Commands" -> it.kind in ">AXI"; else -> true }
    }.takeLast(150)
    Panel(title = "Console", trailing = {
        Text(if (paused) "RESUME" else "PAUSE", style = K.label, color = p.accent, modifier = Modifier.clickable { receiver.consolePaused.value = !paused }.padding(4.dp))
        Spacer(Modifier.width(8.dp))
        Text("CLEAR", style = K.label, color = p.accent, modifier = Modifier.clickable { receiver.clearConsole() }.padding(4.dp))
    }) {
        Segmented(listOf("All", "UBX", "NMEA", "Commands"), filter, { it }, { filter = it })
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(320.dp).background(p.bg).padding(8.dp)) {
            val sc = rememberScrollState()
            LaunchedEffect(shown.size, shown.lastOrNull()) { sc.scrollTo(sc.maxValue) }
            Column(Modifier.verticalScroll(sc)) {
                shown.forEach { l ->
                    Row {
                        Text(l.time, style = K.label.copy(fontFamily = K.mono), color = p.faint)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            l.text, style = K.small.copy(fontFamily = K.mono),
                            color = when (l.kind) { 'A' -> p.fixed; 'X' -> p.nofix; '>' -> p.accent; 'N' -> p.dgnss; 'I' -> p.float; else -> p.text },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Caps("Send raw UBX (class id payload, hex)")
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            KField(raw, { raw = it }, Modifier.weight(1f), placeholder = "0A 04", mono = true)
            Spacer(Modifier.width(8.dp))
            KButton("Send", { reply = runCatching { receiver.sendRawUbx(raw) }.getOrElse { "Invalid hex value" } })
        }
        reply?.let { Spacer(Modifier.height(4.dp)); Text(it, style = K.label.copy(fontFamily = K.mono), color = p.dim) }
    }
}
