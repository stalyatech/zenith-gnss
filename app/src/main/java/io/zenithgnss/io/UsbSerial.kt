package io.zenithgnss.io

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager

/**
 * USB CDC-ACM driver. The ZED-F9P's native USB port is a standard CDC-ACM device,
 * so no third-party library is needed. Basic init sequences for CP210x, FTDI and CH34x
 * bridges are included too (connection through UART1).
 */
class UsbSerial(
    private val manager: UsbManager,
    private val device: UsbDevice,
    private val baud: Int = 115200,
    private val log: (String) -> Unit = {},
) : Transport {

    /** Diagnostics counters. */
    class Stats {
        @Volatile var reads = 0L
        @Volatile var readBytes = 0L
        @Volatile var emptyReads = 0L
        @Volatile var readErrors = 0L
        @Volatile var writes = 0L
        @Volatile var writeBytes = 0L
        @Volatile var writeFails = 0L
    }
    val stats = Stats()

    override val name: String =
        (device.productName ?: "USB device") + " · %04X:%04X".format(device.vendorId, device.productId)

    private var conn: UsbDeviceConnection? = null
    private var inEp: UsbEndpoint? = null
    private var outEp: UsbEndpoint? = null
    private val claimed = ArrayList<UsbInterface>()
    @Volatile private var running = false
    private var thread: Thread? = null
    private val writeLock = Any()

    override fun start(onData: (ByteArray, Int) -> Unit, onError: (String) -> Unit) {
        describe()
        log("Permission: ${manager.hasPermission(device)}")
        val c = manager.openDevice(device) ?: run { log("openDevice → null"); onError("Could not open USB device (permission?)"); return }
        log("openDevice → ok, fd=${c.fileDescriptor}")
        conn = c
        try {
            when (device.vendorId) {
                0x10C4 -> openVendor(c, ::initCp210x)
                0x0403 -> openVendor(c, ::initFtdi)
                0x1A86 -> openVendor(c, ::initCh34x)
                else -> openCdc(c)
            }
        } catch (e: Exception) {
            log("Start-up error: ${e.message}")
            close(); onError(e.message ?: "USB start-up failed"); return
        }
        val ep = inEp ?: run { log("No IN endpoint"); close(); onError("Data endpoint not found"); return }
        log("Selected endpoints: IN 0x%02X (%d B), OUT %s".format(ep.address, ep.maxPacketSize, outEp?.let { "0x%02X (%d B)".format(it.address, it.maxPacketSize) } ?: "NONE"))
        running = true
        thread = Thread({
            val buf = ByteArray(maxOf(ep.maxPacketSize, 64) * 16)
            val ftdi = device.vendorId == 0x0403
            var first = true
            while (running) {
                val n = c.bulkTransfer(ep, buf, buf.size, 250)
                stats.reads++
                if (n > 0) {
                    stats.readBytes += n
                    if (first) { first = false; log("First data: $n B ← " + buf.take(minOf(n, 24)).joinToString(" ") { "%02X".format(it) }) }
                    if (ftdi) deliverFtdi(buf, n, ep.maxPacketSize, onData) else onData(buf, n)
                } else if (n == 0) {
                    stats.emptyReads++
                } else if (deviceStillAttached()) {
                    stats.readErrors++
                    if (stats.readErrors == 1L || stats.readErrors % 40 == 0L) log("Read: timeout/error #${stats.readErrors} (n=$n), total ${stats.readBytes} B")
                } else {
                    log("Device left the list, reading stopped")
                    if (running) onError("Receiver disconnected")
                    running = false
                }
            }
        }, "usb-read").apply { isDaemon = true; start() }
    }

    private fun describe() {
        log("Device: ${device.deviceName} · %04X:%04X · ${device.manufacturerName ?: "?"} / ${device.productName ?: "?"}".format(device.vendorId, device.productId))
        log("Class ${device.deviceClass}/${device.deviceSubclass}/${device.deviceProtocol}, configs ${device.configurationCount}, interfaces ${device.interfaceCount}")
        for (i in 0 until device.interfaceCount) {
            val itf = device.getInterface(i)
            val eps = (0 until itf.endpointCount).joinToString(", ") { k ->
                val e = itf.getEndpoint(k)
                val t = when (e.type) { UsbConstants.USB_ENDPOINT_XFER_BULK -> "bulk"; UsbConstants.USB_ENDPOINT_XFER_INT -> "int"; UsbConstants.USB_ENDPOINT_XFER_CONTROL -> "ctrl"; else -> "iso" }
                "0x%02X %s %s %dB".format(e.address, t, if (e.direction == UsbConstants.USB_DIR_IN) "IN" else "OUT", e.maxPacketSize)
            }
            log("  Interface ${itf.id}/alt ${itf.alternateSetting}: class ${itf.interfaceClass}/${itf.interfaceSubclass}/${itf.interfaceProtocol} [$eps]")
        }
    }

    private fun deviceStillAttached() = manager.deviceList.values.any { it.deviceName == device.deviceName }

    private fun openCdc(c: UsbDeviceConnection) {
        var control: UsbInterface? = null
        var data: UsbInterface? = null
        for (i in 0 until device.interfaceCount) {
            val itf = device.getInterface(i)
            when (itf.interfaceClass) {
                UsbConstants.USB_CLASS_COMM -> if (control == null) control = itf
                UsbConstants.USB_CLASS_CDC_DATA -> if (data == null) data = itf
            }
        }
        if (data == null) data = (0 until device.interfaceCount).map { device.getInterface(it) }.firstOrNull { hasBulkPair(it) }
        val d = data ?: error("No CDC data interface")
        log("CDC: control interface ${control?.id ?: "none"}, data interface ${d.id}")
        control?.let { val ok = c.claimInterface(it, true); log("claimInterface(${it.id}) → $ok"); if (ok) claimed += it }
        val okD = c.claimInterface(d, true)
        log("claimInterface(${d.id}) → $okD")
        check(okD) { "Could not claim interface" }
        claimed += d
        pickEndpoints(d)
        val ctl = (control ?: d).id
        val coding = byteArrayOf(
            (baud and 0xFF).toByte(), (baud shr 8 and 0xFF).toByte(), (baud shr 16 and 0xFF).toByte(), (baud shr 24 and 0xFF).toByte(),
            0, 0, 8,
        )
        val r1 = c.controlTransfer(0x21, 0x20, 0, ctl, coding, coding.size, 500) // SET_LINE_CODING
        val r2 = c.controlTransfer(0x21, 0x22, 0x03, ctl, null, 0, 500)            // SET_CONTROL_LINE_STATE: DTR | RTS
        log("SET_LINE_CODING($baud) → $r1, SET_CONTROL_LINE_STATE(DTR|RTS) → $r2 (interface $ctl)")
    }

    private fun openVendor(c: UsbDeviceConnection, init: (UsbDeviceConnection, Int) -> Unit) {
        val itf = (0 until device.interfaceCount).map { device.getInterface(it) }.first { hasBulkPair(it) }
        check(c.claimInterface(itf, true)) { "Could not claim interface" }
        claimed += itf
        pickEndpoints(itf)
        init(c, itf.id)
    }

    private fun hasBulkPair(itf: UsbInterface): Boolean {
        var i = false; var o = false
        for (k in 0 until itf.endpointCount) {
            val e = itf.getEndpoint(k)
            if (e.type == UsbConstants.USB_ENDPOINT_XFER_BULK) if (e.direction == UsbConstants.USB_DIR_IN) i = true else o = true
        }
        return i && o
    }

    private fun pickEndpoints(itf: UsbInterface) {
        for (k in 0 until itf.endpointCount) {
            val e = itf.getEndpoint(k)
            if (e.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
            if (e.direction == UsbConstants.USB_DIR_IN) inEp = e else outEp = e
        }
    }

    private fun initCp210x(c: UsbDeviceConnection, itf: Int) {
        c.controlTransfer(0x41, 0x00, 0x0001, itf, null, 0, 500)          // IFC_ENABLE
        c.controlTransfer(0x41, 0x07, 0x0303, itf, null, 0, 500)          // MHS: DTR+RTS
        val b = byteArrayOf((baud and 0xFF).toByte(), (baud shr 8 and 0xFF).toByte(), (baud shr 16 and 0xFF).toByte(), (baud shr 24 and 0xFF).toByte())
        c.controlTransfer(0x41, 0x1E, 0, itf, b, 4, 500)                  // SET_BAUDRATE
        c.controlTransfer(0x41, 0x03, 0x0800, itf, null, 0, 500)          // 8N1
    }

    private fun initFtdi(c: UsbDeviceConnection, itf: Int) {
        val port = itf + 1
        c.controlTransfer(0x40, 0, 0, port, null, 0, 500)                 // reset
        val div = ftdiDivisor(baud)
        c.controlTransfer(0x40, 3, div and 0xFFFF, (div shr 16 and 0xFFFF) or port, null, 0, 500)
        c.controlTransfer(0x40, 4, 0x0008, port, null, 0, 500)            // 8N1
        c.controlTransfer(0x40, 1, 0x0303, port, null, 0, 500)            // DTR+RTS
    }

    private fun ftdiDivisor(b: Int): Int {
        val frac = intArrayOf(0, 3, 2, 4, 1, 5, 6, 7)
        val d8 = (3_000_000 * 8 + b / 2) / b
        val whole = d8 shr 3
        return whole or (frac[d8 and 7] shl 14)
    }

    private fun deliverFtdi(buf: ByteArray, n: Int, packet: Int, onData: (ByteArray, Int) -> Unit) {
        // FTDI prepends 2 status bytes to every packet.
        val out = ByteArray(n)
        var w = 0; var o = 0
        while (o < n) {
            val end = minOf(o + packet, n)
            if (end - o > 2) { System.arraycopy(buf, o + 2, out, w, end - o - 2); w += end - o - 2 }
            o = end
        }
        if (w > 0) onData(out, w)
    }

    private fun initCh34x(c: UsbDeviceConnection, @Suppress("UNUSED_PARAMETER") itf: Int) {
        fun out(req: Int, v: Int, i: Int) = c.controlTransfer(0x40, req, v, i, null, 0, 500)
        fun inq(req: Int, v: Int) = c.controlTransfer(0xC0, req, v, 0, ByteArray(8), 8, 500)
        inq(0x5F, 0)
        out(0xA1, 0, 0)
        ch34xBaud(c)
        inq(0x95, 0x2518)
        out(0x9A, 0x2518, 0x0050)
        inq(0x95, 0x0706)
        out(0xA1, 0x501F, 0xD90A)
        ch34xBaud(c)
        out(0xA4, ((1 shl 5) or (1 shl 6)).inv() and 0xFF, 0) // DTR+RTS
        out(0x9A, 0x2518, 0x00C3)                              // 8N1, RX/TX on
    }

    private fun ch34xBaud(c: UsbDeviceConnection) {
        var factor: Long
        var divisor: Int
        if (baud == 921600) { divisor = 7; factor = 0xF300 } else {
            factor = 1532620800L / baud; divisor = 3
            while (factor > 0xFFF0 && divisor > 0) { factor = factor shr 3; divisor-- }
            factor = 0x10000 - factor
        }
        divisor = divisor or 0x80
        c.controlTransfer(0x40, 0x9A, 0x1312, (factor and 0xFF00).toInt() or divisor, null, 0, 500)
        c.controlTransfer(0x40, 0x9A, 0x0F2C, (factor and 0xFF).toInt(), null, 0, 500)
    }

    override fun write(data: ByteArray) {
        val c = conn ?: run { log("Write: not connected"); return }
        val ep = outEp ?: run { log("Write: no OUT endpoint"); return }
        synchronized(writeLock) {
            var off = 0
            while (off < data.size) {
                val len = minOf(16384, data.size - off)
                val chunk = if (off == 0 && len == data.size) data else data.copyOfRange(off, off + len)
                val n = c.bulkTransfer(ep, chunk, chunk.size, 1000)
                stats.writes++
                if (n <= 0) {
                    stats.writeFails++
                    if (stats.writeFails <= 5 || stats.writeFails % 50 == 0L) log("Write failed: ${chunk.size} B → $n (total failures ${stats.writeFails})")
                    return
                }
                stats.writeBytes += n
                off += n
            }
        }
    }

    override fun close() {
        running = false
        thread?.join(500)
        conn?.let { c -> claimed.forEach { runCatching { c.releaseInterface(it) } }; c.close() }
        claimed.clear(); conn = null
    }
}
