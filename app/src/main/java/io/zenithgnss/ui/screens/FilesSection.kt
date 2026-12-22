package io.zenithgnss.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.zenithgnss.Brand
import io.zenithgnss.ConfigState
import io.zenithgnss.Receiver
import io.zenithgnss.core.cfg.UcenterFile
import io.zenithgnss.ui.BtnKind
import io.zenithgnss.ui.KButton
import io.zenithgnss.ui.Metric
import io.zenithgnss.ui.Panel
import io.zenithgnss.ui.Row2
import io.zenithgnss.ui.Segmented
import io.zenithgnss.ui.theme.K
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun layerText(bits: Int) = listOfNotNull("RAM".takeIf { bits and 1 != 0 }, "BBR".takeIf { bits and 2 != 0 }, "Flash".takeIf { bits and 4 != 0 }).joinToString(" + ")

/** Import and export of u-center configuration files. */
@Composable
fun FilesSection(receiver: Receiver, cfg: ConfigState) {
    val p = K.p
    val ctx = LocalContext.current
    val nav by receiver.nav.collectAsStateWithLifecycle()
    var parsed by remember { mutableStateOf<UcenterFile.Parsed?>(null) }
    var fileName by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var format by rememberSaveable { mutableStateOf("u-center 1") }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
            UcenterFile.parse(text)
        }.onSuccess { parsed = it; fileName = displayName(ctx, uri); note = null }
            .onFailure { parsed = null; note = "Could not read the file: ${it.message}" }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        note = runCatching {
            val text = if (format == "u-center 1") UcenterFile.exportDump(cfg.values, cfg.layer, nav.version)
            else UcenterFile.exportChanges(cfg.values, cfg.writeLayers.mask, Brand.NAME)
            ctx.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
            "Saved ${cfg.values.size} keys"
        }.getOrElse { "Save failed: ${it.message}" }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel(title = "Import a configuration file") {
            Text(
                "Reads u-center 1 configuration files (Tools › Receiver Configuration), u-center \"config changes\" files (Generation 9 view and u-center 2) and Zenith backups. " +
                    "The values go to the change bar first, so you can review them and pick the layers before anything is written.",
                style = K.small, color = p.dim,
            )
            Spacer(Modifier.height(10.dp))
            KButton("Choose .txt file", { open.launch(arrayOf("text/*", "application/octet-stream", "*/*")) }, Modifier.fillMaxWidth(), BtnKind.PRIMARY)
        }

        parsed?.let { f ->
            Panel(title = fileName ?: "File") {
                Row2 {
                    Metric("Format", f.kind.label, Modifier.weight(2f), style = K.small)
                    Metric("Keys", "${f.values.size}", Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row2 {
                    Metric("Layers in file", layerText(f.layers), Modifier.weight(2f), style = K.small)
                    Metric("Deletes", "${f.deletes.size}", Modifier.weight(1f))
                }
                f.receiver?.let { Spacer(Modifier.height(8.dp)); Text("Saved from: $it", style = K.small, color = p.dim) }
                if (f.unknownNames.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("${f.unknownNames.size} key names not recognised and skipped: ${f.unknownNames.take(5).joinToString()}${if (f.unknownNames.size > 5) "…" else ""}", style = K.small, color = p.float)
                }
                if (f.skippedLegacy > 0) {
                    Spacer(Modifier.height(8.dp))
                    Text("${f.skippedLegacy} older CFG messages (Generation 8 format) are not applied; F9 receivers use the key/value lines.", style = K.small, color = p.float)
                }
                // Keys this receiver does not report (other firmware, other product) would make the
                // receiver NAK the whole write, so only keys it knows are staged.
                val known = if (cfg.values.isEmpty()) f.values else f.values.filterKeys { it in cfg.values }
                val unsupported = f.values.size - known.size
                val changed = known.count { (k, v) -> cfg.values[k] != v }
                if (unsupported > 0) {
                    Spacer(Modifier.height(8.dp))
                    Text("$unsupported keys are not reported by this receiver (other firmware or product) and are skipped.", style = K.small, color = p.float)
                }
                Spacer(Modifier.height(8.dp))
                Text("$changed of ${known.size} values differ from the ${cfg.layer.label} layer read from the receiver.", style = K.small, color = p.text)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KButton("Stage $changed changes", {
                        receiver.stageAll(known)
                        note = "$changed changes staged. Choose the write layers (the file targets ${layerText(f.layers)}) and tap Apply."
                    }, Modifier.weight(1f), BtnKind.PRIMARY, enabled = changed > 0 && cfg.busy == null)
                    if (f.deletes.isNotEmpty()) KButton("Run ${f.deletes.size} deletes", {
                        f.deletes.entries.groupBy({ it.value }, { it.key }).forEach { (bits, keys) -> receiver.deleteKeys(keys, bits) }
                        note = "Delete commands sent"
                    }, Modifier.weight(1f), BtnKind.DANGER, enabled = cfg.busy == null)
                }
            }
        }

        Panel(title = "Export") {
            Text("Saves the ${cfg.values.size} keys read from the ${cfg.layer.label} layer.", style = K.small, color = p.dim)
            Spacer(Modifier.height(10.dp))
            Segmented(listOf("u-center 1", "Config changes"), format, { it }, { format = it })
            Spacer(Modifier.height(6.dp))
            Text(
                if (format == "u-center 1") "Opens in u-center 1 with Tools › Receiver Configuration › Transfer file → GNSS."
                else "Opens in u-center 2 and the u-center 1 Generation 9 configuration view. Writes to: ${cfg.writeLayers.label}.",
                style = K.small, color = p.dim,
            )
            Spacer(Modifier.height(10.dp))
            KButton("Save .txt", {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                save.launch("${Brand.NAME.lowercase()}_${nav.version?.module ?: "receiver"}_$stamp.txt")
            }, Modifier.fillMaxWidth(), enabled = cfg.values.isNotEmpty())
        }

        note?.let { Text(it, style = K.small, color = p.text) }
    }
}
