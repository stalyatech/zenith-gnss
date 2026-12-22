package io.zenithgnss.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.LinearProgressIndicator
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
import io.zenithgnss.FlashPhase
import io.zenithgnss.FlashState
import io.zenithgnss.Flasher
import io.zenithgnss.core.fw.FwStage
import io.zenithgnss.ui.BtnKind
import io.zenithgnss.ui.Caps
import io.zenithgnss.ui.KButton
import io.zenithgnss.ui.Panel
import io.zenithgnss.ui.Tag
import io.zenithgnss.ui.theme.K

internal fun displayName(ctx: Context, uri: Uri): String =
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: uri.lastPathSegment ?: "firmware.bin"

/** File pickers and the "Check" button, shown inside the Firmware section. */
@Composable
fun FlashPanel(flasher: Flasher, state: FlashState, usbReady: Boolean) {
    val p = K.p
    val ctx = LocalContext.current
    val pickBin = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) runCatching {
            val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            flasher.loadImage(bytes, displayName(ctx, uri))
        }
    }
    val pickXml = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) runCatching {
            flasher.loadFlashDb(ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) })
        }
    }

    Panel(title = "2 · Update from this tablet", trailing = { Tag("experimental", p.float, true) }) {
        Text(
            "Flashes over the receiver's own USB port, following u-blox's update sequence as reimplemented by the open-source ubx-fwupdate project. " +
                "Supported: ZED-F9P L1/L2 with HPG 1.50 / 1.51 images. Keep the tablet charged and the cable still while it runs.",
            style = K.small, color = p.dim,
        )
        Spacer(Modifier.height(10.dp))
        FileRow("Firmware", state.imageName, state.imageInfo, "Choose .bin") { pickBin.launch(arrayOf("application/octet-stream", "*/*")) }
        Spacer(Modifier.height(8.dp))
        FileRow("Flash database", state.dbInfo?.let { "flash.xml" }, state.dbInfo, "Choose flash.xml") { pickXml.launch(arrayOf("text/xml", "application/xml", "*/*")) }
        Spacer(Modifier.height(6.dp))
        Text("flash.xml ships with u-center (and u-blox's update GUI). It tells the ROM how to drive the module's flash chip.", style = K.small, color = p.faint)
        state.error?.takeIf { state.phase == FlashPhase.IDLE }?.let { Spacer(Modifier.height(8.dp)); Text(it, style = K.small, color = p.nofix) }
        Spacer(Modifier.height(10.dp))
        KButton(
            if (usbReady) "Check receiver" else "Check receiver (needs native USB)",
            { flasher.check() }, Modifier.fillMaxWidth(), BtnKind.PRIMARY,
            enabled = usbReady && state.imageInfo != null && state.dbInfo != null,
        )
    }
}

@Composable
private fun FileRow(label: String, name: String?, info: String?, button: String, onPick: () -> Unit) {
    val p = K.p
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Caps(label)
            Text(name ?: "not chosen", style = K.small.copy(fontFamily = K.mono), color = if (name == null) p.faint else p.text, maxLines = 1)
            info?.let { Text(it, style = K.small, color = p.dim) }
        }
        Spacer(Modifier.width(10.dp))
        KButton(button, onPick)
    }
}

/** Full-screen view for the check result, the update and its outcome. */
@Composable
fun FlashScreen(flasher: Flasher, state: FlashState) {
    val p = K.p
    var confirm by remember { mutableStateOf(false) }
    BackHandler(enabled = true) { if (!state.busy) flasher.dismiss() }

    Column(Modifier.fillMaxSize().background(p.bg).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Firmware update", style = K.title, color = p.text, modifier = Modifier.weight(1f))
            when (state.phase) {
                FlashPhase.CHECKING -> Tag("checking", p.float, true)
                FlashPhase.CHECKED -> if (state.checkOk) Tag("ready", p.fixed, true) else Tag("blocked", p.nofix, true)
                FlashPhase.FLASHING -> Tag("do not unplug", p.nofix, true)
                FlashPhase.DONE -> Tag("success", p.fixed, true)
                FlashPhase.FAILED -> Tag("failed", p.nofix, true)
                FlashPhase.IDLE -> {}
            }
        }
        Text(state.imageInfo ?: "", style = K.small, color = p.dim)

        if (state.phase == FlashPhase.FLASHING || state.phase == FlashPhase.DONE) {
            Panel {
                val stages = FwStage.entries
                val k = state.stage?.ordinal ?: 0
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    stages.forEach { s ->
                        Box(Modifier.weight(1f).height(4.dp).background(if (s.ordinal <= k) p.accent else p.line))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(state.message, style = K.body, color = p.text)
                if (state.total > 0) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { state.done.toFloat() / state.total },
                        modifier = Modifier.fillMaxWidth(), color = p.accent, trackColor = p.line,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("block ${state.done} / ${state.total}", style = K.small.copy(fontFamily = K.mono), color = p.dim)
                }
            }
        }

        if (state.phase == FlashPhase.CHECKED || state.phase == FlashPhase.CHECKING) {
            Panel(title = "Pre-check") {
                if (state.notes.isEmpty()) Text(state.message, style = K.small, color = p.dim)
                state.notes.forEach { Text("· $it", style = K.small, color = p.text) }
            }
        }

        state.error?.let { err ->
            Panel(title = "What happened") {
                Text(err, style = K.small, color = p.nofix)
                Spacer(Modifier.height(6.dp))
                Text(
                    "If the receiver now reports a ROM version, it is still recoverable: check again and flash, or use u-center on a PC. " +
                        "If it does not answer at all, hold SAFEBOOT_N low while powering it.",
                    style = K.small, color = p.dim,
                )
            }
        }

        Panel(Modifier.weight(1f), title = "Log") {
            val ls = rememberLazyListState()
            LaunchedEffect(state.log.size) { if (state.log.isNotEmpty()) ls.scrollToItem(state.log.lastIndex) }
            LazyColumn(state = ls) {
                items(state.log) { Text(it, style = K.small.copy(fontFamily = K.mono), color = p.dim) }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!state.busy) KButton(if (state.phase == FlashPhase.DONE) "Done" else "Close", { flasher.dismiss() }, Modifier.weight(1f))
            if (state.phase == FlashPhase.CHECKED && state.checkOk) {
                KButton("Flash firmware", { confirm = true }, Modifier.weight(1f), BtnKind.DANGER)
            }
        }
    }

    if (confirm) {
        var sure by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = p.panel,
            title = { Text("Write new firmware?", color = p.text) },
            text = {
                Column {
                    Text(
                        "This is an experimental, unofficial updater. The receiver restarts twice and is unusable for a few minutes. " +
                            "Settings may return to defaults. Do not unplug the cable or let the tablet sleep.",
                        style = K.small, color = p.text,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.clickable { sure = !sure }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(sure, { sure = it }, colors = CheckboxDefaults.colors(checkedColor = p.accent, uncheckedColor = p.dim))
                        Text("I backed up the configuration and accept the risk", style = K.small.copy(fontWeight = FontWeight.SemiBold), color = p.text)
                    }
                }
            },
            confirmButton = { KButton("Flash", { confirm = false; flasher.flash() }, kind = BtnKind.DANGER, enabled = sure) },
            dismissButton = { KButton("Cancel", { confirm = false }, kind = BtnKind.GHOST) },
        )
    }
}
