package io.zenithgnss.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.zenithgnss.ConfigState
import io.zenithgnss.Receiver
import io.zenithgnss.core.cfg.CfgCodec
import io.zenithgnss.core.cfg.CfgKey
import io.zenithgnss.core.cfg.ConfigKeys
import io.zenithgnss.core.cfg.Presets
import io.zenithgnss.core.cfg.ReadLayer
import io.zenithgnss.core.cfg.VType
import io.zenithgnss.core.cfg.WriteLayers
import io.zenithgnss.core.cfg.keySize
import io.zenithgnss.ui.BtnKind
import io.zenithgnss.ui.Caps
import io.zenithgnss.ui.Hairline
import io.zenithgnss.ui.KButton
import io.zenithgnss.ui.KField
import io.zenithgnss.ui.KSwitch
import io.zenithgnss.ui.Metric
import io.zenithgnss.ui.Panel
import io.zenithgnss.ui.Row2
import io.zenithgnss.ui.Segmented
import io.zenithgnss.ui.Sharp
import io.zenithgnss.ui.Tag
import io.zenithgnss.ui.theme.K
import kotlin.math.roundToLong

private enum class Section(val label: String) {
    PROFILES("Profiles"), NAV("Navigation"), SIGNALS("Signals"), MESSAGES("Messages"), PORTS("Ports"),
    BASE("Base"), EXPLORER("Key explorer"), DEVICE("Device"), FILES("Files"), FIRMWARE("Firmware"),
}

@Composable
fun ConfigScreen(receiver: Receiver, @Suppress("UNUSED_PARAMETER") wide: Boolean) {
    val cfg by receiver.config.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf(Section.PROFILES) }
    Column(Modifier.fillMaxSize()) {
        Toolbar(receiver, cfg)
        SectionTabs(section) { section = it }
        Box(Modifier.weight(1f)) {
            when (section) {
                Section.PROFILES -> Profiles(receiver, cfg)
                Section.NAV -> KeyList(receiver, cfg, ConfigKeys.core.filter { it.group == ConfigKeys.G_NAV })
                Section.SIGNALS -> Signals(receiver, cfg)
                Section.MESSAGES -> Messages(receiver, cfg)
                Section.PORTS -> KeyList(receiver, cfg, ConfigKeys.core.filter { it.group == ConfigKeys.G_PORT })
                Section.BASE -> BaseStation(receiver, cfg)
                Section.EXPLORER -> Explorer(receiver, cfg)
                Section.DEVICE -> DevicePanel(receiver, cfg)
                Section.FILES -> FilesSection(receiver, cfg)
                Section.FIRMWARE -> FirmwareSection(receiver, cfg)
            }
        }
        PendingBar(receiver, cfg)
    }
}

@Composable
private fun Toolbar(receiver: Receiver, cfg: ConfigState) {
    val p = K.p
    Column(Modifier.fillMaxWidth().background(p.panel).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Segmented(ReadLayer.entries, cfg.layer, { it.label }, { receiver.setReadLayer(it) }, Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            KButton("Read", { receiver.readConfig() })
        }
        val msg = cfg.busy ?: cfg.message
        if (msg != null) {
            Spacer(Modifier.height(8.dp))
            Text(msg, style = K.small, color = when { cfg.busy != null -> p.float; cfg.ok -> p.dim; else -> p.nofix }, maxLines = 2)
        }
    }
    Hairline()
}

@Composable
private fun SectionTabs(sel: Section, onSel: (Section) -> Unit) {
    val p = K.p
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 8.dp)) {
        Section.entries.forEach { s ->
            val on = s == sel
            Box(
                Modifier.padding(horizontal = 3.dp).clip(Sharp).background(if (on) p.text else Color.Transparent)
                    .border(1.dp, if (on) p.text else p.line, Sharp).clickable { onSel(s) }.padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(s.label, style = K.small.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal), color = if (on) p.bg else p.dim)
            }
        }
    }
}

/** Value to show: the staged change first, then the value read. */
private fun ConfigState.shown(k: Long): Long? = pending[k] ?: values[k]

// --------------------------------------------------------------------- change bar

@Composable
private fun PendingBar(receiver: Receiver, cfg: ConfigState) {
    val p = K.p
    if (cfg.pending.isEmpty()) return
    var diff by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(p.panelHi)) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(p.accent))
        if (diff) {
            Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp)) {
                cfg.pending.forEach { (k, v) ->
                    val key = ConfigKeys.describe(k)
                    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(key.title, style = K.small, color = p.text, maxLines = 1)
                            Text(key.name, style = K.label.copy(fontFamily = K.mono), color = p.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(cfg.values[k]?.let { key.format(it) } ?: "?", style = K.small.copy(fontFamily = K.mono), color = p.dim)
                        Text("  →  ", style = K.small, color = p.faint)
                        Text(key.format(v), style = K.small.copy(fontFamily = K.mono, fontWeight = FontWeight.SemiBold), color = p.accent)
                        Text("  ×", style = K.body, color = p.dim, modifier = Modifier.clickable { receiver.unstage(k) }.padding(4.dp))
                    }
                }
            }
            Hairline()
        }
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${cfg.pending.size} changes", style = K.body.copy(fontWeight = FontWeight.SemiBold), color = p.text)
                Text(if (diff) "  hide" else "  show diff", style = K.small, color = p.accent, modifier = Modifier.clickable { diff = !diff }.padding(4.dp))
                Spacer(Modifier.weight(1f))
                KButton("Cancel", { receiver.discardPending() }, kind = BtnKind.GHOST)
                Spacer(Modifier.width(6.dp))
                KButton("Apply", { receiver.applyPending() }, kind = BtnKind.PRIMARY, enabled = cfg.busy == null)
            }
            Spacer(Modifier.height(8.dp))
            Segmented(listOf(WriteLayers.RAM, WriteLayers.RAM_BBR, WriteLayers.ALL), cfg.writeLayers, {
                when (it) { WriteLayers.RAM -> "RAM"; WriteLayers.RAM_BBR -> "RAM+BBR"; else -> "RAM+BBR+Flash" }
            }, { receiver.setWriteLayers(it) })
        }
    }
}

// --------------------------------------------------------------------- profiles

@Composable
private fun Profiles(receiver: Receiver, cfg: ConfigState) {
    val p = K.p
    var confirm by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Profiles apply a set of matching settings in one go to the selected write layer (${cfg.writeLayers.label}). " +
                "Try in RAM first; once happy, save permanently from the Device section.",
            style = K.small, color = p.dim,
        )
        Segmented(listOf(WriteLayers.RAM, WriteLayers.RAM_BBR, WriteLayers.ALL), cfg.writeLayers, {
            when (it) { WriteLayers.RAM -> "RAM"; WriteLayers.RAM_BBR -> "RAM+BBR"; else -> "+Flash" }
        }, { receiver.setWriteLayers(it) })
        Presets.all.forEachIndexed { i, pr ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("0${i + 1}", style = K.label.copy(fontFamily = K.mono), color = p.accent)
                    Spacer(Modifier.width(10.dp))
                    Text(pr.title, style = K.title, color = p.text, modifier = Modifier.weight(1f))
                    KButton("Apply", { confirm = i }, enabled = cfg.busy == null)
                }
                Spacer(Modifier.height(6.dp))
                Text(pr.summary, style = K.small, color = p.dim)
                Spacer(Modifier.height(6.dp))
                Text("${pr.values.size} keys", style = K.label.copy(fontFamily = K.mono), color = p.faint)
            }
        }
    }
    confirm?.let { i ->
        val pr = Presets.all[i]
        Confirm(
            "'${pr.title}' ?",
            "${pr.values.size} keys will be written to ${cfg.writeLayers.label}.",
            "Apply", onOk = { receiver.applyPreset(pr); confirm = null }, onDismiss = { confirm = null },
        )
    }
}

@Composable
private fun Confirm(title: String, text: String, ok: String, danger: Boolean = false, onOk: () -> Unit, onDismiss: () -> Unit) {
    val p = K.p
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.panel,
        shape = Sharp,
        title = { Text(title, style = K.title, color = p.text) },
        text = { Text(text, style = K.body, color = p.dim) },
        confirmButton = { KButton(ok, onOk, kind = if (danger) BtnKind.DANGER else BtnKind.PRIMARY) },
        dismissButton = { KButton("Cancel", onDismiss, kind = BtnKind.GHOST) },
    )
}

// --------------------------------------------------------------------- generic key list

private val VALUE_W = 176.dp
private val FIELD_H = 40.dp

/** Navigation keys alone, for screenshots. */
@Composable
internal fun NavigationKeys(receiver: Receiver) {
    val cfg by receiver.config.collectAsStateWithLifecycle()
    KeyList(receiver, cfg, ConfigKeys.core.filter { it.group == ConfigKeys.G_NAV })
}

@Composable
private fun KeyList(receiver: Receiver, cfg: ConfigState, keys: List<CfgKey>) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        items(keys, key = { it.id }) { k ->
            KeyRow(receiver, cfg, k)
            Hairline()
        }
    }
}

@Composable
private fun KeyRow(receiver: Receiver, cfg: ConfigState, k: CfgKey) {
    val p = K.p
    val shown = cfg.shown(k.id)
    val changed = k.id in cfg.pending
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).height(34.dp).background(if (changed) p.accent else Color.Transparent))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(k.title, style = K.body, color = p.text)
            Text(k.name, style = K.label.copy(fontFamily = K.mono), color = p.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (k.hint.isNotEmpty()) Text(k.hint, style = K.small, color = p.dim)
        }
        Spacer(Modifier.width(10.dp))
        // Every editor sits in a column of the same width, so values line up down the list.
        Box(Modifier.width(VALUE_W), contentAlignment = Alignment.CenterEnd) {
            ValueEditor(k, shown, changed) { receiver.stage(k.id, it) }
        }
    }
}

@Composable
private fun ValueEditor(k: CfgKey, raw: Long?, changed: Boolean, onSet: (Long) -> Unit) {
    val p = K.p
    when {
        k.type == VType.L -> KSwitch((raw ?: 0L) != 0L, { onSet(if (it) 1 else 0) }, changed)
        k.options.isNotEmpty() -> {
            var open by remember { mutableStateOf(false) }
            Box(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().height(FIELD_H).clip(Sharp).background(p.bg).border(1.dp, if (changed) p.accent else p.line, Sharp).clickable { open = true }.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        raw?.let { k.format(it) } ?: "–", Modifier.weight(1f),
                        style = K.body, color = if (changed) p.accent else p.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text("▾", style = K.small, color = p.dim)
                }
                DropdownMenu(open, { open = false }, Modifier.background(p.panel)) {
                    k.options.forEach { (v, label) ->
                        DropdownMenuItem(text = { Text(label, color = p.text) }, onClick = { onSet(v); open = false })
                    }
                }
            }
        }
        else -> NumberEditor(k, raw, changed, onSet)
    }
}

@Composable
private fun NumberEditor(k: CfgKey, raw: Long?, changed: Boolean, onSet: (Long) -> Unit) {
    val p = K.p
    val display = raw?.let { CfgKey.trimNum(k.decode(it) * k.scale) } ?: ""
    var text by remember(k.id, raw) { mutableStateOf(display) }
    // The unit sits inside the box, so number fields and drop-downs share one width.
    KField(
        text, { t ->
            text = t
            t.replace(',', '.').toDoubleOrNull()?.let { v -> onSet(toRaw(k, v)) }
        },
        Modifier.fillMaxWidth(), number = true, mono = true, suffix = k.unit,
    )
}

private fun toRaw(k: CfgKey, v: Double): Long {
    val n = (v / k.scale).roundToLong()
    val bits = keySize(k.id) * 8
    return if (bits >= 64) n else n and ((1L shl bits) - 1)
}

// --------------------------------------------------------------------- constellations

@Composable
private fun Signals(receiver: Receiver, cfg: ConfigState) {
    val p = K.p
    val groups = listOf("GPS" to "GPS_", "GLONASS" to "GLO_", "Galileo" to "GAL_", "BeiDou" to "BDS_", "QZSS" to "QZSS_", "SBAS" to "SBAS_")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Signal changes restart the GNSS subsystem. The F9P may reject some combinations; apply all changes in one go.", style = K.small, color = p.dim)
        groups.forEach { (title, prefix) ->
            val keys = ConfigKeys.core.filter { it.group == ConfigKeys.G_SIGNAL && it.name.removePrefix("CFG-SIGNAL-").startsWith(prefix) }
            val master = keys.firstOrNull { it.name.endsWith(prefix + "ENA") } ?: return@forEach
            val on = (cfg.shown(master.id) ?: 0L) != 0L
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = K.title, color = if (on) p.text else p.dim, modifier = Modifier.weight(1f))
                    KSwitch(on, { receiver.stage(master.id, if (it) 1 else 0) }, master.id in cfg.pending)
                }
                if (on) {
                    Spacer(Modifier.height(8.dp))
                    keys.filter { it != master }.forEach { k ->
                        Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(k.title.removePrefix("$title ").removePrefix("GLONASS ").removePrefix("BeiDou "), style = K.body, color = p.text, modifier = Modifier.weight(1f))
                            KSwitch((cfg.shown(k.id) ?: 0L) != 0L, { receiver.stage(k.id, if (it) 1 else 0) }, k.id in cfg.pending)
                        }
                    }
                }
            }
        }
    }
}

// --------------------------------------------------------------------- message output

private val rateCycle = listOf(0L, 1L, 2L, 5L, 10L)

@Composable
private fun Messages(receiver: Receiver, cfg: ConfigState) {
    val p = K.p
    var kind by rememberSaveable { mutableStateOf("UBX") }
    val ports = listOf(ConfigKeys.Port.USB, ConfigKeys.Port.UART1, ConfigKeys.Port.UART2)
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 14.dp)) {
            Segmented(listOf("UBX", "NMEA", "RTCM"), kind, { it }, { kind = it })
            Spacer(Modifier.height(8.dp))
            Text("Tap a cell to cycle the rate: 0 → 1 → 2 → 5 → 10 (once every N solutions). 0 is off.", style = K.small, color = p.dim)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.padding(vertical = 4.dp)) {
                Caps("Message", Modifier.weight(1.6f))
                ports.forEach { Caps(it.label, Modifier.weight(1f)) }
            }
            Hairline()
        }
        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)) {
            items(ConfigKeys.messages.filter { it.kind == kind }, key = { it.name }) { m ->
                Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1.6f)) {
                        Text(m.name, style = K.body.copy(fontFamily = K.mono), color = p.text)
                        if (m.hint.isNotEmpty()) Text(m.hint, style = K.label, color = p.faint, maxLines = 2)
                    }
                    ports.forEach { port ->
                        val id = m.keyFor(port)
                        val v = cfg.shown(id)
                        val ch = id in cfg.pending
                        Box(Modifier.weight(1f).padding(horizontal = 3.dp)) {
                            Box(
                                Modifier.fillMaxWidth().height(34.dp)
                                    .background(if ((v ?: 0) > 0) p.panelHi else Color.Transparent)
                                    .border(1.dp, if (ch) p.accent else p.line, Sharp)
                                    .clickable {
                                        val i = rateCycle.indexOf(v ?: 0L)
                                        receiver.stage(id, rateCycle[(i + 1).mod(rateCycle.size)])
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(v?.toString() ?: "–", style = K.value, color = when { ch -> p.accent; (v ?: 0) > 0 -> p.text; else -> p.faint })
                            }
                        }
                    }
                }
                Hairline()
            }
        }
    }
}

// --------------------------------------------------------------------- base station

@Composable
private fun BaseStation(receiver: Receiver, cfg: ConfigState) {
    val p = K.p
    val nav by receiver.nav.collectAsStateWithLifecycle()
    val k = { n: String -> ConfigKeys.byName(n)!! }
    val mode = k("CFG-TMODE-MODE")
    val cur = cfg.shown(mode.id) ?: 0L
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel(title = "Operating mode") {
            Segmented(listOf(0L, 1L, 2L), cur, { when (it) { 0L -> "Rover"; 1L -> "Survey-in"; else -> "Stationary" } }, { receiver.stage(mode.id, it) })
            Spacer(Modifier.height(8.dp))
            Text(
                when (cur) {
                    1L -> "The receiver averages its position until the duration and accuracy targets are met, then starts sending RTCM."
                    2L -> "Enter known coordinates; the base starts broadcasting immediately. The most accurate method."
                    else -> "Base mode off; the receiver works as a normal rover."
                }, style = K.small, color = p.dim,
            )
        }
        if (cur == 1L) {
            Panel(title = "Survey-in") {
                KeyRow(receiver, cfg, k("CFG-TMODE-SVIN_MIN_DUR"))
                Hairline()
                KeyRow(receiver, cfg, k("CFG-TMODE-SVIN_ACC_LIMIT"))
                nav.svin?.let { s ->
                    Spacer(Modifier.height(10.dp))
                    Row2 {
                        Metric("Elapsed", "${s.durS} s", Modifier.weight(1f))
                        Metric("Mean accuracy", "%.3f m".format(s.meanAccM), Modifier.weight(1f))
                        Box(Modifier.weight(1f)) { if (s.valid) Tag("done", p.fixed, true) else if (s.active) Tag("running", p.float) else Tag("inactive", p.dim) }
                    }
                }
            }
        }
        if (cur == 2L) {
            Panel(title = "Fixed coordinates (latitude / longitude / ellipsoid height)") {
                val hp = nav.hp?.takeIf { it.valid }
                KButton("Use current position", {
                    val src = hp ?: return@KButton
                    receiver.stage(k("CFG-TMODE-POS_TYPE").id, 1)
                    val latI = (src.lat * 1e7).toLong(); val lonI = (src.lon * 1e7).toLong(); val hCm = (src.height * 100).toLong()
                    receiver.stage(k("CFG-TMODE-LAT").id, latI and 0xFFFFFFFFL)
                    receiver.stage(k("CFG-TMODE-LAT_HP").id, ((src.lat * 1e9).roundToLong() - latI * 100) and 0xFF)
                    receiver.stage(k("CFG-TMODE-LON").id, lonI and 0xFFFFFFFFL)
                    receiver.stage(k("CFG-TMODE-LON_HP").id, ((src.lon * 1e9).roundToLong() - lonI * 100) and 0xFF)
                    receiver.stage(k("CFG-TMODE-HEIGHT").id, hCm and 0xFFFFFFFFL)
                    receiver.stage(k("CFG-TMODE-HEIGHT_HP").id, ((src.height * 10000).roundToLong() - hCm * 100) and 0xFF)
                    receiver.stage(k("CFG-TMODE-FIXED_POS_ACC").id, (src.hAcc * 10000).roundToLong().coerceAtLeast(1))
                }, enabled = hp != null)
                Spacer(Modifier.height(4.dp))
                Text(if (hp != null) "High-precision position (±%.3f m) is copied into the coordinate fields.".format(hp.hAcc) else "No NAV-HPPOSLLH.", style = K.small, color = p.dim)
                listOf("CFG-TMODE-POS_TYPE", "CFG-TMODE-LAT", "CFG-TMODE-LAT_HP", "CFG-TMODE-LON", "CFG-TMODE-LON_HP", "CFG-TMODE-HEIGHT", "CFG-TMODE-HEIGHT_HP", "CFG-TMODE-FIXED_POS_ACC")
                    .forEach { KeyRow(receiver, cfg, k(it)); Hairline() }
            }
        }
        Panel(title = "RTCM output") {
            Text("To broadcast RTCM as a base, use the 'Base: survey-in' profile or Messages > RTCM.", style = K.small, color = p.dim)
        }
    }
}

// --------------------------------------------------------------------- key explorer

@Composable
private fun Explorer(receiver: Receiver, cfg: ConfigState) {
    val p = K.p
    var q by rememberSaveable { mutableStateOf("") }
    var edit by remember { mutableStateOf<CfgKey?>(null) }
    val ids = (cfg.values.keys + ConfigKeys.core.map { it.id }).toSortedSet()
    val rows = ids.map { ConfigKeys.describe(it) }.filter {
        q.isBlank() || it.name.contains(q, true) || it.title.contains(q, true) || "%08x".format(it.id).contains(q.removePrefix("0x"), true)
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 14.dp)) {
            KField(q, { q = it }, placeholder = "Search: name, title or 0x key ID", mono = true)
            Spacer(Modifier.height(6.dp))
            Text("${rows.size} / ${ids.size} keys · keys not in the catalog are shown in hex", style = K.small, color = p.dim)
            Spacer(Modifier.height(6.dp))
            Hairline()
        }
        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)) {
            items(rows, key = { it.id }) { k ->
                val v = cfg.shown(k.id)
                Row(Modifier.fillMaxWidth().clickable { edit = k }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(k.name, style = K.small.copy(fontFamily = K.mono), color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("0x%08X · %s".format(k.id, k.title), style = K.label, color = p.faint, maxLines = 1)
                    }
                    Text(v?.let { k.format(it) } ?: "–", style = K.small.copy(fontFamily = K.mono), color = if (k.id in cfg.pending) p.accent else p.text)
                }
                Hairline()
            }
        }
    }
    edit?.let { k ->
        var text by remember(k.id) { mutableStateOf(cfg.shown(k.id)?.let { if (k.type == io.zenithgnss.core.cfg.VType.R4 || k.type == io.zenithgnss.core.cfg.VType.R8) k.format(it) else it.toString() } ?: "") }
        AlertDialog(
            onDismissRequest = { edit = null }, containerColor = p.panel, shape = Sharp,
            title = { Text(k.name, style = K.small.copy(fontFamily = K.mono, fontWeight = FontWeight.SemiBold), color = p.text) },
            text = {
                Column {
                    Text("Raw value (decimal, or hex with 0x). Size: ${keySize(k.id)} bytes.", style = K.small, color = p.dim)
                    Spacer(Modifier.height(8.dp))
                    KField(text, { text = it }, mono = true)
                    Spacer(Modifier.height(12.dp))
                    Text("Delete from persistent layers (VALDEL): the key reverts to its default.", style = K.small, color = p.dim)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KButton("Delete from BBR", { receiver.deleteKeys(listOf(k.id), 0x02); edit = null }, kind = BtnKind.DANGER)
                        KButton("Delete from Flash", { receiver.deleteKeys(listOf(k.id), 0x04); edit = null }, kind = BtnKind.DANGER)
                    }
                }
            },
            confirmButton = {
                KButton("Add to changes", {
                    val t = text.trim()
                    val v = when {
                        t.startsWith("0x", true) -> t.drop(2).toLongOrNull(16)
                        // Floating-point keys are entered as numbers and sent as IEEE-754 bits.
                        k.type == io.zenithgnss.core.cfg.VType.R4 -> t.toFloatOrNull()?.let { java.lang.Float.floatToIntBits(it).toLong() and 0xFFFFFFFFL }
                        k.type == io.zenithgnss.core.cfg.VType.R8 -> t.toDoubleOrNull()?.let { java.lang.Double.doubleToLongBits(it) }
                        else -> t.toLongOrNull()
                    }
                    if (v != null) receiver.stage(k.id, v)
                    edit = null
                }, kind = BtnKind.PRIMARY)
            },
            dismissButton = { KButton("Close", { edit = null }, kind = BtnKind.GHOST) },
        )
    }
}

// --------------------------------------------------------------------- device

@Composable
private fun DevicePanel(receiver: Receiver, cfg: ConfigState) {
    val p = K.p
    val nav by receiver.nav.collectAsStateWithLifecycle()
    var ask by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { if (nav.version == null) receiver.pollVersion() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        nav.version?.let { v ->
            Panel(title = "Identity (MON-VER)") {
                Row2 {
                    Metric("Module", v.module ?: "–", Modifier.weight(1f))
                    Metric("Firmware", v.firmware ?: "–", Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row2 {
                    Metric("Software", v.sw, Modifier.weight(1f))
                    Metric("Hardware", v.hw, Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                v.ext.forEach { Text(it, style = K.small.copy(fontFamily = K.mono), color = p.dim) }
            }
        }
        Panel(title = "Persistence") {
            Text("Settings applied to RAM only are lost on power-off. This writes the whole RAM configuration to BBR and Flash.", style = K.small, color = p.dim)
            Spacer(Modifier.height(10.dp))
            KButton("Save RAM permanently", { ask = "save" }, kind = BtnKind.PRIMARY, enabled = cfg.busy == null)
        }
        Panel(title = "Restart") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CfgCodec.Reset.entries.forEach { r -> KButton(r.label, { receiver.reset(r) }, Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(8.dp))
            Text("Hot: all data kept. Warm: ephemeris cleared. Cold: all navigation data cleared.", style = K.small, color = p.dim)
        }
        Panel(title = "Factory defaults") {
            Text("Erases all user settings in BBR and Flash and loads the defaults. Cannot be undone.", style = K.small, color = p.dim)
            Spacer(Modifier.height(10.dp))
            KButton("Revert to factory defaults", { ask = "factory" }, kind = BtnKind.DANGER, enabled = cfg.busy == null)
        }
    }
    when (ask) {
        "save" -> Confirm("Save settings permanently?", "The configuration in RAM will be written to BBR and Flash.", "Save",
            onOk = { receiver.saveToFlash(); ask = null }, onDismiss = { ask = null })
        "factory" -> Confirm("Revert to factory defaults?", "All settings in the persistent layers will be erased. This cannot be undone.", "Erase and revert", danger = true,
            onOk = { receiver.factoryReset(); ask = null }, onDismiss = { ask = null })
    }
}
