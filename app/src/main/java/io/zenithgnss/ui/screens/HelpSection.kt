package io.zenithgnss.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.zenithgnss.Brand
import io.zenithgnss.Receiver
import io.zenithgnss.ui.Hairline
import io.zenithgnss.ui.KButton
import io.zenithgnss.ui.Metric
import io.zenithgnss.ui.Panel
import io.zenithgnss.ui.Row2
import io.zenithgnss.ui.theme.K

private const val REPO_URL = "https://github.com/stalyatech/zenith-gnss"

private data class Topic(val title: String, val items: List<Pair<String, String>>)

/** Help texts: what each tab and setting is for, and the terms the app uses. */
private val topics = listOf(
    Topic(
        "Tabs", listOf(
            "Status" to "Position, accuracy, DOP and a report card that grades sky view, signal, interference, geometry and solution at a glance.",
            "Sky" to "Sky plot of tracked satellites with trails, C/N0 bars per signal and a per-signal summary. Tap a constellation in the legend to hide it.",
            "Quality" to "Session statistics: time in each fix type, time to first fix and first RTK fix, position scatter with CEP50/CEP95, repeatability, accuracy over time, RF and interference (MON-RF), C/N0 distribution.",
            "RTK" to "Solution state, the NTRIP client that brings corrections from a caster, and the RTCM messages the receiver has received and used.",
            "Config" to "Every receiver setting. Changes collect in the change bar at the bottom; nothing is written until you tap Apply.",
            "Streams" to "Console of everything the receiver sends, message rates, raw .ubx recording.",
            "Diag" to "USB and protocol counters, event log and raw bytes. Share the report when something does not work.",
        ),
    ),
    Topic(
        "Config sections", listOf(
            "Profiles" to "Ready-made sets of settings: Monitor (UBX messages for this app), RTK rover, survey-in base and PPK raw logging. Try in RAM first.",
            "Navigation" to "Measurement rate, dynamic model, fix mode, elevation and C/N0 masks, RTK solution mode.",
            "Signals" to "Constellations and bands. Changing them restarts tracking; apply all signal changes together.",
            "Messages" to "Output rate of each UBX, NMEA and RTCM message per port. A rate of 1 means every navigation epoch.",
            "Ports" to "Baud rates and the protocols each port accepts and sends.",
            "Base" to "Survey-in or fixed coordinates for a base station that sends RTCM corrections.",
            "Key explorer" to "Every configuration key the receiver reports, searchable by name or ID, with raw editing and delete from BBR/Flash.",
            "Device" to "Save RAM settings permanently, factory reset, hot/warm/cold start.",
            "Files" to "Import and export u-center configuration files.",
            "Firmware" to "Installed version, configuration backup and the experimental firmware update.",
        ),
    ),
    Topic(
        "Layers", listOf(
            "RAM" to "The settings in use now. Lost at power-off unless saved.",
            "BBR" to "Battery-backed RAM. Survives power-off while the backup battery lasts. Often empty: then the receiver uses its defaults.",
            "Flash" to "Permanent storage. Loaded at every start-up.",
            "Default" to "The firmware's factory values. Read-only.",
            "Read / write" to "The selector at the top chooses the layer that is read; the change bar chooses the layers that are written.",
        ),
    ),
    Topic(
        "Terms", listOf(
            "RTK fixed / float" to "Fixed: carrier-phase ambiguities resolved, centimetre level. Float: corrections used but not resolved, decimetre level.",
            "DGNSS" to "Code-based corrections; sub-metre to metre level.",
            "CEP50 / CEP95" to "Radius that holds 50 % / 95 % of the positions in the session.",
            "2DRMS" to "Twice the horizontal RMS error, about 95 % of positions.",
            "DOP" to "Dilution of precision: how satellite geometry magnifies errors. Below 2 is good.",
            "C/N0" to "Signal-to-noise density in dBHz. Above 40 is strong, below 30 is weak.",
            "AGC / jamming" to "Automatic gain control and the CW jamming indicator from MON-RF. High jamming or unusual AGC points to interference.",
            "Correction age" to "Time since the last correction was applied. RTK needs it under a few seconds.",
            "NTRIP / GGA" to "NTRIP streams corrections over the internet. Some networks need your position (GGA) to pick or compute a base.",
        ),
    ),
)

private fun appVersion(ctx: Context): Pair<String, Long> = runCatching {
    val pm = ctx.packageManager
    @Suppress("DEPRECATION")
    val info = pm.getPackageInfo(ctx.packageName, 0)
    val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    (info.versionName ?: "?") to code
}.getOrDefault("?" to 0L)

/** Full-screen help, opened from the menu at the top right. */
@Composable
fun HelpScreen(receiver: Receiver, onClose: () -> Unit) {
    val p = K.p
    val ctx = LocalContext.current
    val nav by receiver.nav.collectAsStateWithLifecycle()
    val (name, code) = remember { appVersion(ctx) }
    var open by rememberSaveable { mutableStateOf("Tabs") }

    androidx.activity.compose.BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(p.bg)) {
    Row(Modifier.fillMaxWidth().height(48.dp).background(p.panel).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Help", style = K.title, color = p.text, modifier = Modifier.weight(1f))
        Text("CLOSE", style = K.label, color = p.accent, modifier = Modifier.clickable(onClick = onClose).padding(8.dp))
    }
    Hairline()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel(title = "About ${Brand.NAME}") {
            Row2 {
                Metric("App version", name, Modifier.weight(1f))
                Metric("Build", "$code", Modifier.weight(1f))
                Metric("Receiver", nav.version?.firmware ?: "–", Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "u-blox ZED-F9P field tool. Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}. " +
                    "Open source under the MIT license; not affiliated with u-blox.",
                style = K.small, color = p.dim,
            )
            Spacer(Modifier.height(10.dp))
            KButton("Source code and releases", { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL))) }, Modifier.fillMaxWidth())
        }

        topics.forEach { t ->
            val expanded = open == t.title
            Panel(title = t.title, trailing = {
                Text(if (expanded) "HIDE" else "SHOW", style = K.label, color = p.accent,
                    modifier = Modifier.clickable { open = if (expanded) "" else t.title }.padding(4.dp))
            }) {
                if (!expanded) {
                    Text(t.items.joinToString(" · ") { it.first }, style = K.small, color = p.dim, maxLines = 2)
                } else {
                    t.items.forEachIndexed { i, (term, text) ->
                        if (i > 0) Hairline(Modifier.padding(vertical = 8.dp))
                        Row(verticalAlignment = Alignment.Top) {
                            Text(term, style = K.body.copy(fontWeight = FontWeight.SemiBold), color = p.text, modifier = Modifier.width(132.dp))
                            Text(text, style = K.small, color = p.dim, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        Text("Settings marked with an orange bar are staged in the change bar and not yet written to the receiver.", style = K.small, color = p.dim)
    }
    }
}
