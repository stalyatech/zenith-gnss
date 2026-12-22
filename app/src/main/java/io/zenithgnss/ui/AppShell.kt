package io.zenithgnss.ui

import android.hardware.usb.UsbDevice
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.zenithgnss.LinkStatus
import io.zenithgnss.NtripStatus
import io.zenithgnss.Receiver
import io.zenithgnss.core.cfg.Presets
import io.zenithgnss.core.cfg.WriteLayers
import io.zenithgnss.ui.screens.ConfigScreen
import io.zenithgnss.ui.screens.ConnectScreen
import io.zenithgnss.ui.screens.QualityScreen
import io.zenithgnss.ui.screens.SkyScreen
import io.zenithgnss.ui.screens.StatusScreen
import io.zenithgnss.ui.screens.StreamScreen
import io.zenithgnss.ui.theme.K
import io.zenithgnss.ui.theme.ZenithTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

enum class Tab(val label: String) { STATUS("Status"), SKY("Sky"), QUALITY("Quality"), RTK("RTK"), CONFIG("Config"), STREAM("Streams"), DIAG("Diag") }

@Composable
fun AppShell(
    receiver: Receiver,
    devices: StateFlow<List<UsbDevice>>,
    baud: kotlinx.coroutines.flow.MutableStateFlow<Int>,
    onRefresh: () -> Unit,
    onConnect: (UsbDevice) -> Unit,
    onDemo: () -> Unit,
) {
    val dark by receiver.darkTheme.collectAsStateWithLifecycle()
    ZenithTheme(dark) {
        val p = K.p
        val link by receiver.link.collectAsStateWithLifecycle()
        val flash by receiver.flasher.state.collectAsStateWithLifecycle()
        Box(Modifier.fillMaxSize().background(p.bg).statusBarsPadding().navigationBarsPadding()) {
            if (flash.phase != io.zenithgnss.FlashPhase.IDLE) {
                io.zenithgnss.ui.screens.FlashScreen(receiver.flasher, flash)
            } else if (link.status != LinkStatus.CONNECTED) {
                val devs by devices.collectAsStateWithLifecycle()
                val b by baud.collectAsStateWithLifecycle()
                ConnectScreen(link, devs, b, { baud.value = it }, onRefresh, onConnect, onDemo, dark, { receiver.setDark(!dark) }) { io.zenithgnss.ui.screens.DiagPanel(receiver) }
            } else {
                Connected(receiver)
            }
        }
    }
}

@Composable
private fun Connected(receiver: Receiver) {
    val p = K.p
    var tab by rememberSaveable { mutableStateOf(Tab.STATUS) }
    var help by rememberSaveable { mutableStateOf(false) }
    if (help) { io.zenithgnss.ui.screens.HelpScreen(receiver) { help = false }; return }
    BackHandler(tab != Tab.STATUS) { tab = Tab.STATUS }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        Column(Modifier.fillMaxSize()) {
            StatusStrip(receiver, onNtrip = { tab = Tab.RTK }, onHelp = { help = true })
            NoUbxBanner(receiver)
            Row(Modifier.weight(1f)) {
                if (wide) {
                    Column(Modifier.width(132.dp).fillMaxHeight().background(p.panel).padding(top = 8.dp)) {
                        Tab.entries.forEachIndexed { i, t -> RailItem(i, t, t == tab) { tab = t } }
                    }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(p.line))
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when (tab) {
                        Tab.STATUS -> StatusScreen(receiver, wide)
                        Tab.SKY -> SkyScreen(receiver, wide)
                        Tab.QUALITY -> QualityScreen(receiver, wide)
                        Tab.RTK -> io.zenithgnss.ui.screens.RtkScreen(receiver, wide)
                        Tab.CONFIG -> ConfigScreen(receiver, wide)
                        Tab.STREAM -> StreamScreen(receiver, wide)
                        Tab.DIAG -> io.zenithgnss.ui.screens.DiagScreen(receiver, wide)
                    }
                }
            }
            if (!wide) BottomTabs(tab) { tab = it }
        }
    }
}

@Composable
private fun RailItem(i: Int, t: Tab, on: Boolean, onClick: () -> Unit) {
    val p = K.p
    Row(
        Modifier.fillMaxWidth().height(52.dp).clickable(onClick = onClick).background(if (on) p.panelHi else Color.Transparent),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(if (on) p.accent else Color.Transparent))
        Spacer(Modifier.width(12.dp))
        Text("0${i + 1}", style = K.label.copy(fontFamily = K.mono), color = if (on) p.accent else p.faint)
        Spacer(Modifier.width(8.dp))
        Text(t.label, style = K.body.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal), color = if (on) p.text else p.dim)
    }
}

@Composable
private fun BottomTabs(tab: Tab, onSelect: (Tab) -> Unit) {
    val p = K.p
    Column(Modifier.fillMaxWidth().background(p.panel)) {
        Hairline()
        Row(Modifier.fillMaxWidth().height(56.dp)) {
            Tab.entries.forEachIndexed { i, t ->
                val on = t == tab
                Box(Modifier.weight(1f).fillMaxHeight().clickable { onSelect(t) }) {
                    Box(Modifier.fillMaxWidth().height(2.dp).background(if (on) p.accent else Color.Transparent))
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("0${i + 1}", style = K.label.copy(fontFamily = K.mono), color = if (on) p.accent else p.faint)
                        Text(t.label, style = K.small.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal), color = if (on) p.text else p.dim, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusStrip(receiver: Receiver, onNtrip: () -> Unit, onHelp: () -> Unit) {
    val p = K.p
    val nav by receiver.nav.collectAsStateWithLifecycle()
    val link by receiver.link.collectAsStateWithLifecycle()
    val ntrip by receiver.ntrip.collectAsStateWithLifecycle()
    val rec by receiver.record.collectAsStateWithLifecycle()
    val dark by receiver.darkTheme.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    val pvt = nav.pvt
    val fc = p.fixColor(pvt)

    Row(
        Modifier.fillMaxWidth().height(48.dp).background(p.panel),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.fillMaxHeight().background(fc).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(fixLabel(pvt), style = K.label.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp), color = if (p.dark) p.bg else Color.White)
        }
        Spacer(Modifier.width(12.dp))
        Text("${pvt?.numSv ?: 0}", style = K.value, color = p.text)
        Text(" SV", style = K.label, color = p.dim)
        Spacer(Modifier.width(12.dp))
        val (a, u) = acc(nav.hp?.takeIf { it.valid }?.hAcc ?: pvt?.hAcc)
        Text("±$a", style = K.value, color = p.text)
        Text(" $u", style = K.label, color = p.dim)
        Spacer(Modifier.weight(1f))
        if (ntrip.status != NtripStatus.OFF) {
            val c = when (ntrip.status) { NtripStatus.STREAMING -> p.fixed; NtripStatus.CONNECTING -> p.float; else -> p.nofix }
            Tag("NTRIP", c, modifier = Modifier.clickable(onClick = onNtrip))
            Spacer(Modifier.width(6.dp))
        }
        if (rec.active) {
            Tag("REC", p.nofix, filled = true)
            Spacer(Modifier.width(6.dp))
        }
        if (link.demo) { Tag("DEMO", p.dim); Spacer(Modifier.width(6.dp)) }
        Box {
            Column(
                Modifier.fillMaxHeight().clickable { menu = true }.padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                repeat(3) { Box(Modifier.padding(vertical = 1.5.dp).width(16.dp).height(2.dp).background(p.dim)) }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(p.panel)) {
                DropdownMenuItem(text = { Text(link.name, style = K.small, color = p.dim) }, onClick = {}, enabled = false)
                DropdownMenuItem(text = { Text(if (dark) "Day mode (sunlight)" else "Night mode", color = p.text) }, onClick = { receiver.setDark(!dark); menu = false })
                DropdownMenuItem(text = { Text("Reset session", color = p.text) }, onClick = { receiver.resetSession(); menu = false })
                DropdownMenuItem(text = { Text("Help", color = p.text) }, onClick = { onHelp(); menu = false })
                DropdownMenuItem(text = { Text("Disconnect", color = p.nofix) }, onClick = { receiver.disconnect(); menu = false })
            }
        }
    }
    Hairline()
}

/** A factory-default F9P sends only NMEA over USB; offer to enable UBX output with one tap. */
@Composable
private fun NoUbxBanner(receiver: Receiver) {
    val p = K.p
    val nav by receiver.nav.collectAsStateWithLifecycle()
    val link by receiver.link.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val cfg by receiver.config.collectAsStateWithLifecycle()
    val never = nav.lastPvtAt == 0L
    // Before the first NAV-PVT: UBX output is probably off. After it: only a real outage counts, and
    // a pause while a configuration command runs (e.g. reading the Flash layer) is expected.
    val stale = if (never) now - link.since > 4000 else now - nav.lastPvtAt > 5000 && cfg.busy == null
    if (!stale) return
    Row(
        Modifier.fillMaxWidth().background(p.panelHi).border(1.dp, p.float.copy(alpha = .5f)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(if (never) "No NAV-PVT" else "NAV-PVT stopped %.0f s ago".format((now - nav.lastPvtAt) / 1000.0), style = K.small.copy(fontWeight = FontWeight.SemiBold), color = p.float)
            if (never) Text("The receiver may not be sending UBX. The Monitor profile enables the required messages in RAM only; your saved settings stay unchanged.", style = K.small, color = p.dim)
            else Text("Output from the receiver has paused. Check the cable; the gap is logged in the Diag tab.", style = K.small, color = p.dim)
        }
        Spacer(Modifier.width(10.dp))
        if (never) KButton("Enable", { receiver.applyPreset(Presets.all.first(), WriteLayers.RAM) }, kind = BtnKind.PRIMARY)
    }
}
