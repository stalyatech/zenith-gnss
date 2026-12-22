package io.zenithgnss.ui.screens

import android.hardware.usb.UsbDevice
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlin.math.sin
import kotlin.math.cos
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.zenithgnss.LinkState
import io.zenithgnss.LinkStatus
import io.zenithgnss.ui.BtnKind
import io.zenithgnss.ui.Caps
import io.zenithgnss.ui.Hairline
import io.zenithgnss.ui.KButton
import io.zenithgnss.ui.Panel
import io.zenithgnss.ui.Segmented
import io.zenithgnss.ui.theme.K

@Composable
fun ConnectScreen(
    link: LinkState,
    devices: List<UsbDevice>,
    baud: Int,
    onBaud: (Int) -> Unit,
    onRefresh: () -> Unit,
    onConnect: (UsbDevice) -> Unit,
    onDemo: () -> Unit,
    dark: Boolean,
    onToggleTheme: () -> Unit,
    diag: @Composable () -> Unit = {},
) {
    val p = K.p
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
            Spacer(Modifier.height(28.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mark(44)
                Spacer(Modifier.size(14.dp))
                Column {
                    Text(io.zenithgnss.Brand.NAME, style = K.title.copy(fontSize = 26.sp), color = p.text)
                    Text("u-blox F9 field tool · configuration and data quality", style = K.small, color = p.dim)
                }
            }
            Spacer(Modifier.height(30.dp))

            Panel(title = "USB devices", trailing = { Text("Refresh", style = K.small, color = p.accent, modifier = Modifier.clickable(onClick = onRefresh).padding(4.dp)) }) {
                if (devices.isEmpty()) {
                    Text("No devices found.", style = K.body, color = p.text)
                    Spacer(Modifier.height(4.dp))
                    Text("Connect the ZED-F9P with an OTG adapter. The app can open automatically when the receiver is plugged in.", style = K.small, color = p.dim)
                }
                devices.forEachIndexed { i, d ->
                    if (i > 0) Hairline(Modifier.padding(vertical = 10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.productName ?: "USB device", style = K.body.copy(fontWeight = FontWeight.SemiBold), color = p.text)
                            Text(
                                "%04X:%04X · %s".format(d.vendorId, d.productId, vendorName(d.vendorId)),
                                style = K.small.copy(fontFamily = K.mono), color = p.dim,
                            )
                        }
                        KButton("Connect", { onConnect(d) }, kind = if (d.vendorId == 0x1546) BtnKind.PRIMARY else BtnKind.OUTLINE)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Panel(title = "UART bridge baud rate") {
                Text("Only used when connecting to UART1 through FTDI / CP210x / CH34x. Irrelevant on native USB.", style = K.small, color = p.dim)
                Spacer(Modifier.height(10.dp))
                Segmented(listOf(38400, 115200, 230400, 460800), baud, { if (it >= 1000) "${it / 1000}k" else "$it" }, onBaud)
            }

            if (link.status == LinkStatus.ERROR && link.error != null) {
                Spacer(Modifier.height(12.dp))
                Panel(title = "Connection error") { Text(link.error, style = K.body, color = p.nofix) }
            }

            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KButton("Try with demo receiver", onDemo, Modifier.weight(1f))
                KButton(if (dark) "Day mode" else "Night mode", onToggleTheme, Modifier.weight(1f), kind = BtnKind.GHOST)
            }
            Spacer(Modifier.height(12.dp))
            diag()
            Spacer(Modifier.height(24.dp))
            Caps("Tip")
            Spacer(Modifier.height(6.dp))
            Text(
                "A factory-default ZED-F9P sends only NMEA over USB. After connecting, the 'Enable' button in the banner turns on the required UBX messages in RAM only.",
                style = K.small, color = p.dim,
            )
        }
    }
}

private fun vendorName(v: Int) = when (v) {
    0x1546 -> "u-blox"; 0x0403 -> "FTDI"; 0x10C4 -> "Silicon Labs"; 0x1A86 -> "WCH"; else -> "unknown vendor"
}

@Composable
fun Mark(sizeDp: Int) {
    // Same radar halftone as the launcher icon (tools/gen_icon.py): dots on rings, growing along a sweep.
    Canvas(Modifier.size(sizeDp.dp)) {
        val s = size.minDimension
        val u = s / 108f
        drawRoundRect(Color(0xFF0B1E33), cornerRadius = androidx.compose.ui.geometry.CornerRadius(22 * u))
        val c = Offset(s / 2, s / 2)
        var r = 4
        while (r < 54) {
            val n = maxOf(6, (2 * Math.PI * r / 5).toInt())
            for (k in 0 until n) {
                val a = 2 * Math.PI * k / n
                val d = ((a - Math.toRadians(300.0)) % (2 * Math.PI) + 2 * Math.PI) % (2 * Math.PI)
                val dot = 0.6 + 2.2 * maxOf(0.0, 1 - d / 2.4)
                drawCircle(Color(0xFFC8F55A), (dot * u).toFloat(), Offset(c.x + (r * cos(a)).toFloat() * u, c.y + (r * sin(a)).toFloat() * u))
            }
            r += 6
        }
        drawCircle(Color(0xFFFF4D8D), 4 * u, c)
    }
}
