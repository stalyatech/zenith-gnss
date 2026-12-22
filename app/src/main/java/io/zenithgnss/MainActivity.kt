package io.zenithgnss

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import io.zenithgnss.io.Simulator
import io.zenithgnss.io.UsbSerial
import io.zenithgnss.ui.AppShell
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val receiver get() = (application as ZenithApp).receiver
    private val usb get() = getSystemService(Context.USB_SERVICE) as UsbManager

    val devices = MutableStateFlow<List<UsbDevice>>(emptyList())
    val baud = MutableStateFlow(38400)

    private val usbEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val dev: UsbDevice? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            when (intent.action) {
                ACTION_PERMISSION -> {
                    val ok = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    receiver.diag("USB permission: ${if (ok) "granted" else "denied"} (device ${if (dev != null) "present" else "missing"})")
                    if (ok && dev != null && !receiver.flasher.state.value.busy) open(dev)
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    receiver.diag("USB device detached: ${dev?.deviceName}")
                    refresh()
                    val l = receiver.link.value
                    if (!receiver.flasher.state.value.busy && !l.demo && dev != null && l.name.contains("%04X:%04X".format(dev.vendorId, dev.productId))) receiver.disconnect()
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> refresh()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val filter = IntentFilter().apply {
            addAction(ACTION_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
        }
        ContextCompat.registerReceiver(this, usbEvents, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        refresh()
        handleAttach(intent)

        lifecycleScope.launch {
            combine(receiver.link, receiver.flasher.state) { l, f -> l.status == LinkStatus.CONNECTED || f.busy }.collect { on ->
                if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        setContent {
            AppShell(
                receiver = receiver,
                devices = devices,
                baud = baud,
                onRefresh = ::refresh,
                onConnect = ::requestOpen,
                onDemo = { receiver.connect(Simulator(), demo = true) },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleAttach(intent)
    }

    override fun onDestroy() {
        unregisterReceiver(usbEvents)
        if (isFinishing) receiver.disconnect()
        super.onDestroy()
    }

    private fun handleAttach(intent: Intent?) {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return
        if (receiver.flasher.state.value.busy) return // the updater picks the device up itself
        refresh()
        val dev: UsbDevice? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        if (dev != null && receiver.link.value.status != LinkStatus.CONNECTED) requestOpen(dev)
    }

    fun refresh() {
        devices.value = usb.deviceList.values.sortedByDescending { it.vendorId == 0x1546 }
    }

    private fun requestOpen(dev: UsbDevice) {
        receiver.diag("Connect: %04X:%04X ${dev.productName ?: ""}, permission ${usb.hasPermission(dev)}".format(dev.vendorId, dev.productId))
        if (usb.hasPermission(dev)) { open(dev); return }
        receiver.diag("Requesting USB permission")
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val pi = PendingIntent.getBroadcast(this, 0, Intent(ACTION_PERMISSION).setPackage(packageName), flags)
        usb.requestPermission(dev, pi)
    }

    private fun open(dev: UsbDevice) {
        receiver.connect(UsbSerial(usb, dev, baud.value, receiver::diag))
    }

    companion object {
        const val ACTION_PERMISSION = "io.zenithgnss.USB_PERMISSION"
    }
}
