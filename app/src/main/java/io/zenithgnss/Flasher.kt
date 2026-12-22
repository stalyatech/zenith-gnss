package io.zenithgnss

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import io.zenithgnss.core.fw.FlashDb
import io.zenithgnss.core.fw.FwException
import io.zenithgnss.core.fw.FwImage
import io.zenithgnss.core.fw.FwLink
import io.zenithgnss.core.fw.FwProgress
import io.zenithgnss.core.fw.FwStage
import io.zenithgnss.core.fw.FwUpdater
import io.zenithgnss.io.UsbSerial
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

enum class FlashPhase { IDLE, CHECKING, CHECKED, FLASHING, DONE, FAILED }

data class FlashState(
    val phase: FlashPhase = FlashPhase.IDLE,
    val imageName: String? = null,
    val imageInfo: String? = null,
    val dbInfo: String? = null,
    val notes: List<String> = emptyList(),
    val checkOk: Boolean = false,
    val stage: FwStage? = null,
    val message: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val log: List<String> = emptyList(),
    val error: String? = null,
) {
    /** The receiver link is taken over; the rest of the app must keep its hands off USB. */
    val busy get() = phase == FlashPhase.CHECKING || phase == FlashPhase.FLASHING
}

/**
 * Experimental in-app firmware update over the ZED-F9P's native USB port.
 * Takes the USB device away from [Receiver] while it runs and hands it back afterwards.
 * UART bridges are not supported: the update switches UART1 to 9600 baud.
 */
class Flasher(private val app: Context, private val receiver: Receiver) {

    private val usb get() = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val _state = MutableStateFlow(FlashState()); val state = _state.asStateFlow()

    private var image: FwImage? = null
    private var db: FlashDb? = null
    private val logBuf = ArrayList<String>()
    private val stamp = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun loadImage(bytes: ByteArray, fileName: String) {
        if (_state.value.busy) return
        runCatching { FwImage.parse(bytes, fileName) }
            .onSuccess { img ->
                image = img
                val n = img.name
                _state.update {
                    it.copy(
                        imageName = fileName,
                        imageInfo = "${n.fwver ?: "unknown version"} · ${n.product ?: "unknown product"} · ${bytes.size / 1024} KiB · MD5 ${img.md5.take(8)}…",
                        phase = FlashPhase.IDLE, checkOk = false, notes = emptyList(), error = null,
                    )
                }
            }
            .onFailure { e -> image = null; _state.update { it.copy(imageName = fileName, imageInfo = null, error = e.message, checkOk = false) } }
    }

    fun loadFlashDb(text: String) {
        if (_state.value.busy) return
        runCatching { FlashDb.parse(text) }
            .onSuccess { d -> db = d; _state.update { it.copy(dbInfo = "${d.devices.size} flash chips, revision ${d.revision}", error = null) } }
            .onFailure { e -> db = null; _state.update { it.copy(dbInfo = null, error = "flash.xml: ${e.message}") } }
    }

    /** Native u-blox USB device the receiver is connected to, or null. */
    fun ubloxDevice(): UsbDevice? {
        val l = receiver.link.value
        if (l.demo || l.status != LinkStatus.CONNECTED) return null
        return usb.deviceList.values.firstOrNull { it.vendorId == UBLOX_VID && l.name.contains("%04X:%04X".format(it.vendorId, it.productId)) }
    }

    fun check() {
        val img = image ?: return
        val dev = ubloxDevice() ?: run { _state.update { it.copy(error = "Connect the receiver through its own USB port first") }; return }
        begin(FlashPhase.CHECKING, "Checking the receiver")
        Thread({
            val link = UsbLink(dev)
            try {
                link.open(dev)
                val c = FwUpdater(link, ::log, ::onProgress).check(img)
                c.notes.forEach(::log)
                _state.update { it.copy(phase = FlashPhase.CHECKED, notes = c.notes, checkOk = c.ok && db != null, message = if (c.ok) "Ready to flash" else "Not compatible") }
            } catch (e: Exception) {
                fail(e)
            } finally {
                handBack(link)
            }
        }, "fw-check").start()
    }

    fun flash() {
        val img = image ?: return
        val d = db ?: return
        if (!_state.value.checkOk) return
        val dev = ubloxDevice() ?: run { _state.update { it.copy(error = "The receiver is no longer connected") }; return }
        begin(FlashPhase.FLASHING, "Starting")
        Thread({
            val link = UsbLink(dev)
            try {
                link.open(dev)
                val v = FwUpdater(link, ::log, ::onProgress).update(img, d)
                log("SUCCESS: ${v.firmware ?: v.sw}")
                _state.update { it.copy(phase = FlashPhase.DONE, stage = FwStage.DONE, message = "Now running ${v.firmware ?: v.sw}", checkOk = false) }
            } catch (e: Exception) {
                fail(e)
            } finally {
                handBack(link)
            }
        }, "fw-update").start()
    }

    fun dismiss() { if (!_state.value.busy) _state.update { it.copy(phase = FlashPhase.IDLE, error = null) } }

    // ---------------------------------------------------------------- internals

    private fun begin(phase: FlashPhase, msg: String) {
        synchronized(logBuf) { logBuf.clear() }
        _state.update { it.copy(phase = phase, message = msg, stage = null, done = 0, total = 0, error = null, log = emptyList()) }
        receiver.diag("Firmware: $msg, receiver link released")
        receiver.disconnect()
    }

    private fun fail(e: Exception) {
        val msg = if (e is FwException) e.message ?: "Failed" else "${e.javaClass.simpleName}: ${e.message}"
        log("FAILED: $msg")
        _state.update { it.copy(phase = FlashPhase.FAILED, error = msg, checkOk = false) }
    }

    /** Gives the (possibly re-enumerated) device back to the receiver. */
    private fun handBack(link: UsbLink) {
        link.close()
        Thread.sleep(300)
        val dev = usb.deviceList.values.firstOrNull { it.vendorId == UBLOX_VID && usb.hasPermission(it) }
        if (dev != null) receiver.connect(UsbSerial(usb, dev, 115200, receiver::diag))
        else receiver.diag("Firmware: no u-blox device to reconnect to")
    }

    private fun log(s: String) {
        receiver.diag("FW $s")
        val list = synchronized(logBuf) {
            logBuf += "${stamp.format(Date())}  $s"
            if (logBuf.size > 400) logBuf.subList(0, logBuf.size - 400).clear()
            logBuf.toList()
        }
        _state.update { it.copy(log = list) }
    }

    private fun onProgress(p: FwProgress) {
        if (p.total == 0 || p.done == 1) log(p.message)
        _state.update { it.copy(stage = p.stage, message = p.message, done = p.done, total = p.total) }
    }

    /** [FwLink] over [UsbSerial], following the receiver across USB re-enumerations. */
    private inner class UsbLink(first: UsbDevice) : FwLink {
        private val queue = LinkedBlockingQueue<ByteArray>()
        private var serial: UsbSerial? = null
        private var current: UsbDevice = first
        @Volatile private var lost = false

        fun open(dev: UsbDevice) {
            var err: String? = null
            lost = false
            queue.clear()
            val s = UsbSerial(usb, dev, 115200) { receiver.diag("FW usb: $it") }
            s.start(onData = { b, n -> queue.put(b.copyOf(n)) }, onError = { err = it; lost = true })
            err?.let { s.close(); throw FwException(it) }
            serial = s
            current = dev
        }

        fun close() { serial?.let { runCatching { it.close() } }; serial = null }

        override fun write(b: ByteArray) {
            val s = serial ?: throw FwException("USB link is closed")
            s.write(b)
        }

        override fun read(timeoutMs: Long): ByteArray {
            val head = queue.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: return ByteArray(0)
            if (queue.isEmpty()) return head
            val parts = arrayListOf(head)
            queue.drainTo(parts)
            val out = ByteArray(parts.sumOf { it.size })
            var o = 0
            for (p in parts) { System.arraycopy(p, 0, out, o, p.size); o += p.size }
            return out
        }

        override fun reconnect(waitMs: Long) {
            close()
            val old = current.deviceName
            val deadline = System.currentTimeMillis() + waitMs
            val goneBy = System.currentTimeMillis() + 3000
            var asked: String? = null
            log("Waiting for the receiver to come back on USB")
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(200)
                val list = usb.deviceList.values.filter { it.vendorId == UBLOX_VID }
                // Give the old device time to drop off the bus before taking whatever is there.
                if (System.currentTimeMillis() < goneBy && list.any { it.deviceName == old }) continue
                val dev = list.firstOrNull() ?: continue
                if (!usb.hasPermission(dev)) {
                    if (asked != dev.deviceName) {
                        asked = dev.deviceName
                        log("Asking Android for USB permission: tap OK")
                        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                        usb.requestPermission(dev, PendingIntent.getBroadcast(app, 1, Intent(ACTION_FW_PERMISSION).setPackage(app.packageName), flags))
                    }
                    continue
                }
                try {
                    open(dev)
                    log("Back: %s %04X:%04X".format(dev.deviceName, dev.vendorId, dev.productId))
                    return
                } catch (e: Exception) {
                    log("Reopen failed (${e.message}), retrying")
                }
            }
            throw FwException("The receiver did not come back on USB within ${waitMs / 1000} s")
        }
    }

    companion object {
        const val UBLOX_VID = 0x1546
        const val ACTION_FW_PERMISSION = "io.zenithgnss.FW_USB_PERMISSION"
    }
}
