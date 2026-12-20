package io.kerteriz.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import io.kerteriz.NavState
import io.kerteriz.NtripStatus
import io.kerteriz.Receiver
import io.kerteriz.core.ubx.NavPvt
import io.kerteriz.ui.BtnKind
import io.kerteriz.ui.Caps
import io.kerteriz.ui.Hairline
import io.kerteriz.ui.KButton
import io.kerteriz.ui.KField
import io.kerteriz.ui.KSwitch
import io.kerteriz.ui.Metric
import io.kerteriz.ui.Panel
import io.kerteriz.ui.Row2
import io.kerteriz.ui.Tag
import io.kerteriz.ui.acc
import io.kerteriz.ui.bytesText
import io.kerteriz.ui.fixColor
import io.kerteriz.ui.fixLabel
import io.kerteriz.ui.theme.K
import kotlinx.coroutines.delay

/** Everything needed while working RTK: solution state, the NTRIP client and the corrections arriving. */
@Composable
fun RtkScreen(receiver: Receiver, wide: Boolean) {
    val nav by receiver.nav.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()
    if (wide) {
        Row(Modifier.fillMaxSize().verticalScroll(scroll).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { Solution(nav); Ntrip(receiver) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { CorrectionsOrHint(nav) }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Solution(nav); Ntrip(receiver); CorrectionsOrHint(nav)
        }
    }
}

@Composable
private fun Solution(nav: NavState) {
    val p = K.p
    val pvt = nav.pvt
    val c = p.fixColor(pvt)
    val hp = nav.hp?.takeIf { it.valid }
    val (h, hu) = acc(hp?.hAcc ?: pvt?.hAcc)
    val (v, vu) = acc(hp?.vAcc ?: pvt?.vAcc)
    val age = pvt?.corrAgeCode?.let { NavPvt.corrAgeLimit(it) }
    Panel(pad = 0.dp) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(Modifier.width(6.dp).fillMaxHeight().background(c))
            Column(Modifier.weight(1f).padding(14.dp)) {
                Caps("Solution")
                Text(fixLabel(pvt), style = K.huge, color = c)
                Spacer(Modifier.height(10.dp))
                Row2 {
                    Metric("Horizontal", h, Modifier.weight(1f), hu)
                    Metric("Vertical", v, Modifier.weight(1f), vu)
                    Metric("Corr. age", age?.let { if (it >= 999) ">120 s" else "<$it s" } ?: "none", Modifier.weight(1f),
                        color = if (age == null || age > 10) p.float else p.text)
                }
            }
        }
    }
}

@Composable
private fun CorrectionsOrHint(nav: NavState) {
    val p = K.p
    if (nav.rtcmIn.isNotEmpty()) { Corrections(nav); return }
    Panel(title = "Corrections received (RXM-RTCM)") {
        Text("No RTCM has reached the receiver yet. Connect to a caster above, or feed corrections into another port.", style = K.small, color = p.dim)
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
    var edit by rememberSaveable { mutableStateOf(false) }
    val showFields = off || edit
    Panel(title = "NTRIP correction client", trailing = {
        when (st.status) {
            NtripStatus.STREAMING -> Tag("streaming", p.fixed, true)
            NtripStatus.CONNECTING -> Tag("connecting", p.float)
            NtripStatus.ERROR -> Tag("error", p.nofix)
            NtripStatus.OFF -> Tag("off", p.dim)
        }
    }) {
        if (!showFields) {
            // While connected the rarely-changed fields fold into one line.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${c.host}:${c.port}/${c.mount}", style = K.body.copy(fontFamily = K.mono), color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text((if (c.user.isNotBlank()) "user ${c.user} · " else "") + if (c.sendGga) "GGA every 10 s" else "no GGA", style = K.small, color = p.dim)
                }
                Text("EDIT", style = K.label, color = p.accent, modifier = Modifier.clickable { edit = true }.padding(4.dp))
            }
        } else {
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
        if (!off) {
            Spacer(Modifier.height(6.dp))
            Text("DONE", style = K.label, color = p.accent, modifier = Modifier.clickable { edit = false }.padding(4.dp))
        }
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

