package io.kerteriz.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.kerteriz.Brand
import io.kerteriz.ConfigState
import io.kerteriz.Receiver
import io.kerteriz.core.cfg.ConfigKeys
import io.kerteriz.ui.BtnKind
import io.kerteriz.ui.Caps
import io.kerteriz.ui.KButton
import io.kerteriz.ui.Metric
import io.kerteriz.ui.Panel
import io.kerteriz.ui.Row2
import io.kerteriz.ui.Tag
import io.kerteriz.ui.theme.K
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Latest known firmware (per u-blox release notes as of December 2026).
 * The L1/L2 module reports "HPG x.yy", the L1/L5 module (ZED-F9P-15B) "HPG L1L5 x.yy".
 */
private const val LATEST_L1L2 = "1.51"
private const val LATEST_L1L5 = "1.40"
private const val PRODUCT_URL = "https://www.u-blox.com/en/product/zed-f9p-module?legacy=Current#Documentation-&-resources"

private fun versionCmp(a: String, b: String): Int {
    val x = a.split('.').map { it.toIntOrNull() ?: 0 }
    val y = b.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(x.size, y.size)) {
        val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
        if (d != 0) return d
    }
    return 0
}

@Composable
fun FirmwareSection(receiver: Receiver, cfg: ConfigState) {
    val p = K.p
    val ctx = LocalContext.current
    val nav by receiver.nav.collectAsStateWithLifecycle()
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { if (nav.version == null) receiver.pollVersion() }

    val fw = nav.version?.firmware            // e.g. "HPG 1.32" or "HPG L1L5 1.40"
    val l1l5 = fw?.contains("L1L5") == true
    val installed = fw?.substringAfterLast(' ')
    val latest = if (l1l5) LATEST_L1L5 else LATEST_L1L2
    val outdated = installed?.let { versionCmp(it, latest) < 0 }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        note = runCatching {
            ctx.contentResolver.openOutputStream(uri)!!.use { it.write(backupText(cfg, fw).toByteArray()) }
            "Backup saved: ${cfg.values.size} keys"
        }.getOrElse { "Backup failed: ${it.message}" }
    }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        note = runCatching {
            val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
            val values = parseBackup(text)
            receiver.stageAll(values)
            "${values.size} keys loaded. Review them in the change bar and tap Apply."
        }.getOrElse { "Could not read backup: ${it.message}" }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel(title = "Firmware status", trailing = {
            when (outdated) {
                null -> Tag("unknown", p.dim)
                true -> Tag("update available", p.float, true)
                false -> Tag("up to date", p.fixed, true)
            }
        }) {
            Row2 {
                Metric("Installed", fw ?: "–", Modifier.weight(1f))
                Metric("Latest known", (if (l1l5) "HPG L1L5 " else "HPG ") + latest, Modifier.weight(1f))
                Metric("Module", nav.version?.module ?: "–", Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "The latest version is based on u-blox release notes at the time of this build. Always check the u-blox page before updating.",
                style = K.small, color = p.dim,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KButton("Re-read version", { receiver.testPoll() }, Modifier.weight(1f))
                KButton("Open u-blox downloads", { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRODUCT_URL))) }, Modifier.weight(1f), BtnKind.PRIMARY)
            }
        }

        Panel(title = "1 · Back up the configuration") {
            Text("A firmware update can reset settings. Save the current RAM configuration (${cfg.values.size} keys) first; you can load it back after the update.", style = K.small, color = p.dim)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KButton("Save backup", {
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                    saveLauncher.launch("${Brand.NAME.lowercase()}_config_$stamp.txt")
                }, Modifier.weight(1f), BtnKind.PRIMARY, enabled = cfg.values.isNotEmpty())
                KButton("Load backup", { openLauncher.launch(arrayOf("text/*", "application/octet-stream")) }, Modifier.weight(1f))
            }
            note?.let { Spacer(Modifier.height(8.dp)); Text(it, style = K.small, color = p.text) }
        }

        val flash by receiver.flasher.state.collectAsStateWithLifecycle()
        FlashPanel(receiver.flasher, flash, usbReady = receiver.flasher.ubloxDevice() != null)

        Panel(title = "3 · Or update from a PC") {
            Text(
                "The official route, and the safest one: u-center on a Windows PC.",
                style = K.small, color = p.dim,
            )
            Spacer(Modifier.height(10.dp))
            listOf(
                "Download the matching .bin from the u-blox ZED-F9P page (HPG for L1/L2 modules, HPG L1L5 for ZED-F9P-15B).",
                "Connect the receiver's USB port to the PC and open it in u-center.",
                "Tools › Firmware Update. Select the .bin file.",
                "Tick 'Use this baudrate for update' (9600 is safe), 'Enter safeboot before update', 'Send training sequence' and 'Use chip erase'.",
                "Press GO (the green arrow) and wait for 'Firmware Update SUCCESS'. Do not unplug the receiver while it runs.",
                "Reconnect to Zenith, check the version here, then load your backup and save it to Flash.",
            ).forEachIndexed { i, s ->
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                    Text("${i + 1}", style = K.small.copy(fontFamily = K.mono, fontWeight = FontWeight.SemiBold), color = p.accent)
                    Spacer(Modifier.width(10.dp))
                    Text(s, style = K.small, color = p.text)
                }
            }
            Spacer(Modifier.height(8.dp))
            Caps("Without Windows")
            Spacer(Modifier.height(4.dp))
            Text("u-blox's command-line ubxfwupdate tool (bundled with u-center) runs the same update from a script.", style = K.small, color = p.dim)
        }

        Panel(title = "If an update fails") {
            Text(
                "Short the SAFEBOOT_N pin to GND while powering the receiver, then repeat the update in u-center. Most boards expose this pin as a pad or jumper.",
                style = K.small, color = p.dim,
            )
        }
    }
}

private fun backupText(cfg: ConfigState, fw: String?): String = buildString {
    appendLine("# ${Brand.NAME} configuration backup")
    appendLine("# date: ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())}")
    appendLine("# firmware: ${fw ?: "unknown"} · layer: ${cfg.layer.label} · keys: ${cfg.values.size}")
    appendLine("# format: key-id  name  raw-value (decimal)")
    cfg.values.toSortedMap().forEach { (k, v) ->
        appendLine("0x%08X  %s  %d".format(k, ConfigKeys.describe(k).name, v))
    }
}

/** Reads "0xKEY  NAME  VALUE" lines; lines starting with # are comments. */
fun parseBackup(text: String): Map<Long, Long> = text.lineSequence()
    .map { it.trim() }
    .filter { it.isNotEmpty() && !it.startsWith("#") }
    .mapNotNull { line ->
        val parts = line.split(Regex("\\s+"))
        val key = parts.firstOrNull()?.removePrefix("0x")?.removePrefix("0X")?.toLongOrNull(16) ?: return@mapNotNull null
        val value = parts.lastOrNull()?.let { if (it.startsWith("0x", true)) it.drop(2).toLongOrNull(16) else it.toLongOrNull() } ?: return@mapNotNull null
        key to value
    }.toMap()
