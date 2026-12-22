package io.zenithgnss

import android.content.Context
import android.content.SharedPreferences
import io.zenithgnss.core.cfg.CfgCodec
import io.zenithgnss.core.cfg.ConfigKeys
import io.zenithgnss.core.cfg.Preset
import io.zenithgnss.core.cfg.ReadLayer
import io.zenithgnss.core.cfg.WriteLayers
import io.zenithgnss.core.quality.PositionStats
import io.zenithgnss.core.quality.StatsSnapshot
import io.zenithgnss.core.ubx.Carrier
import io.zenithgnss.core.ubx.MonRf
import io.zenithgnss.core.ubx.MonVer
import io.zenithgnss.core.ubx.NavDop
import io.zenithgnss.core.ubx.NavHpPos
import io.zenithgnss.core.ubx.NavPvt
import io.zenithgnss.core.ubx.NavSat
import io.zenithgnss.core.ubx.NavSig
import io.zenithgnss.core.ubx.NavSvin
import io.zenithgnss.core.ubx.Packet
import io.zenithgnss.core.ubx.RelPos
import io.zenithgnss.core.ubx.RfBlock
import io.zenithgnss.core.ubx.RxmRtcm
import io.zenithgnss.core.ubx.SatInfo
import io.zenithgnss.core.ubx.SigInfo
import io.zenithgnss.core.ubx.StreamParser
import io.zenithgnss.core.ubx.Ubx
import io.zenithgnss.core.ubx.UbxFrame
import io.zenithgnss.io.MountPoint
import io.zenithgnss.io.NtripClient
import io.zenithgnss.io.NtripConfig
import io.zenithgnss.io.Recorder
import io.zenithgnss.io.Transport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LinkStatus { IDLE, CONNECTING, CONNECTED, ERROR }

data class LinkState(
    val status: LinkStatus = LinkStatus.IDLE,
    val name: String = "",
    val error: String? = null,
    val bytesIn: Long = 0,
    val bytesOut: Long = 0,
    val since: Long = 0,
    val demo: Boolean = false,
)

data class NavState(
    val pvt: NavPvt? = null,
    val hp: NavHpPos? = null,
    val dop: NavDop? = null,
    val sats: List<SatInfo> = emptyList(),
    val sigs: List<SigInfo> = emptyList(),
    val rf: List<RfBlock> = emptyList(),
    val svin: NavSvin? = null,
    val relPos: RelPos? = null,
    val version: MonVer? = null,
    val lastPvtAt: Long = 0,
    val rtcmIn: Map<Int, RtcmStat> = emptyMap(),
)

data class RtcmStat(val count: Long, val lastAt: Long, val used: Boolean, val crcFailed: Long)

data class MsgStat(val name: String, val kind: String, val count: Long, val hz: Double, val lastLen: Int)

data class ConsoleLine(val time: String, val kind: Char, val text: String)

data class ConfigState(
    val values: Map<Long, Long> = emptyMap(),
    val layer: ReadLayer = ReadLayer.RAM,
    val busy: String? = null,
    val message: String? = null,
    val ok: Boolean = true,
    val pending: Map<Long, Long> = emptyMap(),
    val writeLayers: WriteLayers = WriteLayers.RAM,
    val loadedAt: Long = 0,
)

enum class NtripStatus { OFF, CONNECTING, STREAMING, ERROR }

data class NtripState(
    val config: NtripConfig = NtripConfig(),
    val status: NtripStatus = NtripStatus.OFF,
    val error: String? = null,
    val bytes: Long = 0,
    val lastDataAt: Long = 0,
    val ggaSentAt: Long = 0,
    val mounts: List<MountPoint> = emptyList(),
    val mountsBusy: Boolean = false,
)

data class DiagState(
    val lines: List<String> = emptyList(),
    val reads: Long = 0, val readBytes: Long = 0, val emptyReads: Long = 0, val readErrors: Long = 0,
    val writes: Long = 0, val writeBytes: Long = 0, val writeFails: Long = 0,
    val packets: Long = 0, val badFrames: Long = 0,
    val hex: String = "",
)

data class RecordState(val active: Boolean = false, val path: String? = null, val bytes: Long = 0, val startedAt: Long = 0)

data class SessionQuality(
    val stats: StatsSnapshot? = null,
    val secondsByFix: IntArray = IntArray(5),
    val ttffS: Double? = null,
    val ttRtkFixS: Double? = null,
    val hAccSeries: List<Float> = emptyList(),
    val vAccSeries: List<Float> = emptyList(),
    val cnoL1: List<Int> = emptyList(),
    val cnoL2: List<Int> = emptyList(),
    val startedAt: Long = System.currentTimeMillis(),
)

/**
 * The app's hub: link, parsing, command/response matching, NTRIP, logging and
 * session statistics. The UI only reads the StateFlows.
 */
class Receiver(private val app: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // The file keeps its early-development name so saved NTRIP and theme settings survive updates.
    private val prefs: SharedPreferences = app.getSharedPreferences("kerteriz", Context.MODE_PRIVATE)

    private val _link = MutableStateFlow(LinkState()); val link = _link.asStateFlow()

    /** Experimental firmware updater; owns the USB device while it runs. */
    val flasher by lazy { Flasher(app, this) }
    private val _nav = MutableStateFlow(NavState()); val nav = _nav.asStateFlow()
    private val _msgs = MutableStateFlow<List<MsgStat>>(emptyList()); val msgs = _msgs.asStateFlow()
    private val _console = MutableStateFlow<List<ConsoleLine>>(emptyList()); val console = _console.asStateFlow()
    private val _config = MutableStateFlow(ConfigState()); val config = _config.asStateFlow()
    private val _ntrip = MutableStateFlow(NtripState(config = loadNtrip())); val ntrip = _ntrip.asStateFlow()
    private val _record = MutableStateFlow(RecordState()); val record = _record.asStateFlow()
    private val _quality = MutableStateFlow(SessionQuality()); val quality = _quality.asStateFlow()
    private val _trails = MutableStateFlow<Map<Int, List<Pair<Float, Float>>>>(emptyMap()); val trails: StateFlow<Map<Int, List<Pair<Float, Float>>>> = _trails.asStateFlow()

    private val _diag = MutableStateFlow(DiagState()); val diag = _diag.asStateFlow()

    val darkTheme = MutableStateFlow(prefs.getBoolean("dark", true))
    val consolePaused = MutableStateFlow(false)

    private var transport: Transport? = null
    private val parser = StreamParser(::onPacket)
    private val recorder = Recorder(app)
    private var ntripClient: NtripClient? = null
    private var ntripJob: Job? = null
    private var tickJob: Job? = null

    private val stats = PositionStats(3600)
    private val counts = HashMap<String, LongArray>() // [total, previous second, last length]
    private val kinds = HashMap<String, String>()
    private val consoleBuf = ArrayDeque<ConsoleLine>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    /** SimpleDateFormat is not thread-safe; the USB, NTRIP and coroutine threads all log. */
    private fun stamp(): String = synchronized(timeFmt) { timeFmt.format(Date()) }
    private val diagBuf = ArrayDeque<String>()
    private val rawRing = ByteArray(384)
    private var rawLen = 0
    @Volatile private var packets = 0L

    private val cmdLock = Mutex()
    @Volatile private var ackWait: Triple<Int, Int, CompletableDeferred<Boolean>>? = null
    @Volatile private var valgetSink: ((ByteArray) -> Unit)? = null
    @Volatile private var versionWait: CompletableDeferred<MonVer>? = null

    // ---------------------------------------------------------------- link

    fun connect(t: Transport, demo: Boolean = false) {
        disconnect()
        transport = t
        diag("— Link: ${t.name} —")
        synchronized(rawRing) { rawLen = 0 }
        packets = 0
        resetSession()
        _nav.value = NavState()
        _config.update { ConfigState(writeLayers = it.writeLayers) }
        _link.value = LinkState(LinkStatus.CONNECTING, t.name, demo = demo, since = System.currentTimeMillis())
        t.start(
            onData = { b, n ->
                synchronized(rawRing) {
                    val take = minOf(n, rawRing.size)
                    val keep = minOf(rawLen, rawRing.size - take)
                    System.arraycopy(rawRing, rawLen - keep, rawRing, 0, keep)
                    System.arraycopy(b, n - take, rawRing, keep, take)
                    rawLen = keep + take
                }
                parser.feed(b, 0, n)
                recorder.write(b, n)
                _link.update { it.copy(bytesIn = it.bytesIn + n) }
            },
            onError = { msg -> diag("ERROR: $msg"); _link.update { it.copy(status = LinkStatus.ERROR, error = msg) }; scope.launch { closeTransport() } },
        )
        if (_link.value.status == LinkStatus.ERROR) return
        _link.update { it.copy(status = LinkStatus.CONNECTED) }
        startTicker()
        scope.launch {
            delay(400)
            pollVersion()
            readConfig()
        }
    }

    fun disconnect() {
        stopNtrip()
        stopRecording()
        closeTransport()
        tickJob?.cancel()
        if (_link.value.status != LinkStatus.ERROR) _link.value = LinkState()
    }

    private fun closeTransport() {
        transport?.let { runCatching { it.close() } }
        transport = null
    }

    fun write(data: ByteArray) {
        val t = transport ?: return
        runCatching { t.write(data) }
        _link.update { it.copy(bytesOut = it.bytesOut + data.size) }
    }

    // ---------------------------------------------------------------- parsing

    private fun count(name: String, kind: String, len: Int) {
        synchronized(counts) {
            val c = counts.getOrPut(name) { LongArray(3) }
            c[0]++; c[2] = len.toLong()
            kinds[name] = kind
        }
    }

    private fun log(kind: Char, text: String) {
        if (consolePaused.value) return
        synchronized(consoleBuf) {
            consoleBuf.addLast(ConsoleLine(stamp(), kind, text))
            while (consoleBuf.size > 400) consoleBuf.removeFirst()
        }
    }

    private fun onPacket(p: Packet) {
        if (packets++ == 0L) diag("First packet decoded: " + when (p) { is Packet.Nmea -> "NMEA ${p.sentence.take(12)}"; is Packet.Rtcm -> "RTCM ${p.type}"; is Packet.Ubx -> p.frame.name })
        when (p) {
            is Packet.Nmea -> {
                val name = p.sentence.substringBefore(',').drop(1).let { if (it.length >= 5) it.substring(2) else it }
                count(name, "NMEA", p.sentence.length); log('N', p.sentence)
            }
            is Packet.Rtcm -> { count("RTCM ${p.type}", "RTCM", p.raw.size); log('R', "RTCM3 ${p.type} · ${p.raw.size} B") }
            is Packet.Ubx -> onUbx(p.frame)
        }
    }

    private fun onUbx(f: UbxFrame) {
        count(f.name, "UBX", f.payload.size)
        val r = f.reader()
        val key = (f.cls shl 8) or f.id
        when (key) {
            0x0107 -> NavPvt.parse(r)?.let { pvt ->
                val now = System.currentTimeMillis()
                val prev = _nav.value.lastPvtAt
                // Record output gaps, with what the app was doing, so they show up in the diagnostics report.
                if (prev != 0L && now - prev > 2500) diag("NAV-PVT gap %.1f s%s, bad frames %d".format((now - prev) / 1000.0, _config.value.busy?.let { " during: $it" } ?: "", parser.badFrames))
                _nav.update { it.copy(pvt = pvt, lastPvtAt = now) }
                onPvt(pvt)
            }
            0x0114 -> NavHpPos.parse(r)?.let { hp -> _nav.update { it.copy(hp = hp) } }
            0x0104 -> NavDop.parse(r)?.let { d -> _nav.update { it.copy(dop = d) } }
            0x0135 -> NavSat.parse(r).let { s -> _nav.update { it.copy(sats = s) }; addTrails(s) }
            0x0143 -> NavSig.parse(r).let { s -> _nav.update { it.copy(sigs = s) } }
            0x0A38 -> MonRf.parse(r).let { rf -> _nav.update { it.copy(rf = rf) } }
            0x013B -> NavSvin.parse(r)?.let { s -> _nav.update { it.copy(svin = s) } }
            0x013C -> RelPos.parse(r)?.let { s -> _nav.update { it.copy(relPos = s) } }
            0x0232 -> RxmRtcm.parse(r)?.let { m ->
                _nav.update {
                    val old = it.rtcmIn[m.msgType]
                    val st = RtcmStat((old?.count ?: 0) + 1, System.currentTimeMillis(), m.used == 2, (old?.crcFailed ?: 0) + if (m.crcFailed) 1 else 0)
                    it.copy(rtcmIn = it.rtcmIn + (m.msgType to st))
                }
            }
            0x0A04 -> MonVer.parse(r)?.let { v -> _nav.update { it.copy(version = v) }; versionWait?.complete(v); log('U', "MON-VER ${v.sw} · ${v.module ?: ""} ${v.firmware ?: ""}") }
            0x0501, 0x0500 -> {
                val ok = f.id == 1
                val c = r.u1(0); val i = r.u1(1)
                log(if (ok) 'A' else 'X', (if (ok) "ACK " else "NAK ") + Ubx.name(c, i))
                ackWait?.let { (wc, wi, d) -> if (wc == c && wi == i) d.complete(ok) }
            }
            0x068B -> valgetSink?.invoke(f.payload)
            else -> if (f.cls == Ubx.INF) log('I', f.name + ": " + String(f.payload, Charsets.US_ASCII))
        }
        if (key != 0x0501 && key != 0x0500 && f.cls != Ubx.INF && key != 0x0A04) log('U', "${f.name} · ${f.payload.size} B")
    }

    private fun onPvt(p: NavPvt) {
        val hp = _nav.value.hp
        if (p.fixType >= 2 && p.gnssFixOk) {
            val useHp = hp != null && hp.valid
            stats.add(if (useHp) hp!!.lat else p.lat, if (useHp) hp!!.lon else p.lon, if (useHp) hp!!.height else p.height, fixClass(p))
        }
    }

    private fun fixClass(p: NavPvt?): Int = when {
        p == null || p.fixType < 2 || !p.gnssFixOk -> 0
        p.carrier == Carrier.FIXED -> 4
        p.carrier == Carrier.FLOAT -> 3
        p.diffSoln -> 2
        else -> 1
    }

    private var trailTick = 0
    private val trailMap = HashMap<Int, ArrayDeque<Pair<Float, Float>>>()
    private fun addTrails(s: List<SatInfo>) {
        if (trailTick++ % 5 != 0) return
        val now = s.map { it.key }.toSet()
        synchronized(trailMap) {
            trailMap.keys.retainAll(now)
            s.forEach { sat ->
                if (sat.elev < 0 || sat.azim < 0) return@forEach
                val q = trailMap.getOrPut(sat.key) { ArrayDeque() }
                q.addLast(sat.azim.toFloat() to sat.elev.toFloat())
                while (q.size > 120) q.removeFirst()
            }
            _trails.value = trailMap.mapValues { it.value.toList() }
        }
    }

    // ---------------------------------------------------------------- periodic work

    private fun startTicker() {
        tickJob?.cancel()
        tickJob = scope.launch {
            var n = 0
            while (isActive) {
                delay(250)
                synchronized(consoleBuf) { _console.value = consoleBuf.toList() }
                if (++n % 4 != 0) continue
                // saniyelik
                synchronized(counts) {
                    _msgs.value = counts.map { (k, c) ->
                        val hz = (c[0] - c[1]).toDouble(); c[1] = c[0]
                        MsgStat(k, kinds[k] ?: "", c[0], hz, c[2].toInt())
                    }.sortedWith(compareBy({ it.kind }, { it.name }))
                }
                tickQuality()
                refreshDiag()
                _record.update { it.copy(bytes = recorder.bytes) }
                if (n % 40 == 0) sendGga()
            }
        }
    }

    private fun tickQuality() {
        val nav = _nav.value
        val pvt = nav.pvt?.takeIf { System.currentTimeMillis() - nav.lastPvtAt < 3000 }
        val fc = fixClass(pvt)
        _quality.update { q ->
            val secs = q.secondsByFix.copyOf().also { it[fc]++ }
            val elapsed = (System.currentTimeMillis() - q.startedAt) / 1000.0
            val used = nav.sigs.filter { it.prUsed || it.cno > 0 }
            q.copy(
                stats = stats.snapshot(),
                secondsByFix = secs,
                ttffS = q.ttffS ?: if (fc >= 1) elapsed else null,
                ttRtkFixS = q.ttRtkFixS ?: if (fc == 4) elapsed else null,
                hAccSeries = if (pvt != null) (q.hAccSeries + pvt.hAcc.toFloat()).takeLast(600) else q.hAccSeries,
                vAccSeries = if (pvt != null) (q.vAccSeries + pvt.vAcc.toFloat()).takeLast(600) else q.vAccSeries,
                cnoL1 = used.filter { it.band == 1 && it.cno > 0 }.map { it.cno },
                cnoL2 = used.filter { it.band != 1 && it.cno > 0 }.map { it.cno },
            )
        }
    }

    // ---------------------------------------------------------------- diagnostics

    fun diag(msg: String) {
        synchronized(diagBuf) {
            diagBuf.addLast(stamp() + "  " + msg)
            while (diagBuf.size > 300) diagBuf.removeFirst()
        }
        log('D', msg)
        refreshDiag()
    }

    fun clearDiag() { synchronized(diagBuf) { diagBuf.clear() }; refreshDiag() }

    private fun refreshDiag() {
        val st = (transport as? io.zenithgnss.io.UsbSerial)?.stats
        val hex = synchronized(rawRing) {
            (0 until rawLen).joinToString("") { i ->
                "%02X".format(rawRing[i]) + if (i % 16 == 15) "\n" else " "
            }
        }
        _diag.update { d ->
            DiagState(
                lines = synchronized(diagBuf) { diagBuf.toList() },
                reads = st?.reads ?: d.reads, readBytes = st?.readBytes ?: d.readBytes, emptyReads = st?.emptyReads ?: d.emptyReads,
                readErrors = st?.readErrors ?: d.readErrors, writes = st?.writes ?: d.writes, writeBytes = st?.writeBytes ?: d.writeBytes,
                writeFails = st?.writeFails ?: d.writeFails, packets = packets, badFrames = parser.badFrames, hex = hex,
            )
        }
    }

    /** Tests the write path: polls MON-VER and logs the result to diagnostics. */
    fun testPoll() {
        scope.launch {
            diag("Test: sending MON-VER poll")
            val v = pollVersion()
            diag(if (v != null) "Test: MON-VER reply received → ${v.module ?: ""} ${v.firmware ?: v.sw}" else "Test: no MON-VER reply within 1.5 s")
        }
    }

    fun diagReport(): String = buildString {
        val d = _diag.value
        val l = _link.value
        val n = _nav.value
        appendLine("${Brand.NAME} diagnostics report")
        appendLine("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
        appendLine("App: ${runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull()}")
        appendLine("Link: ${l.status} · ${l.name} · error=${l.error}")
        appendLine("In ${l.bytesIn} B, out ${l.bytesOut} B")
        appendLine("USB read: ${d.reads} calls, ${d.readBytes} B, empty ${d.emptyReads}, timeout/error ${d.readErrors}")
        appendLine("USB write: ${d.writes} calls, ${d.writeBytes} B, failed ${d.writeFails}")
        appendLine("Parser: ${d.packets} packets, ${d.badFrames} bad frames")
        appendLine("Last NAV-PVT: " + if (n.lastPvtAt == 0L) "never" else "${(System.currentTimeMillis() - n.lastPvtAt) / 1000} s ago")
        appendLine("Version: ${n.version?.let { "${it.module} ${it.firmware} ${it.sw}" } ?: "unknown"}")
        appendLine("Messages: " + _msgs.value.joinToString(", ") { "${it.name}×${it.count}" })
        appendLine("Config state: ${_config.value.message ?: ""} (${_config.value.values.size} keys)")
        appendLine()
        appendLine("Log:")
        d.lines.forEach { appendLine(it) }
        appendLine()
        appendLine("Last raw bytes:")
        appendLine(d.hex)
    }

    fun resetSession() {
        stats.clear()
        _quality.value = SessionQuality()
        synchronized(trailMap) { trailMap.clear() }
        _trails.value = emptyMap()
    }

    fun clearConsole() { synchronized(consoleBuf) { consoleBuf.clear() }; _console.value = emptyList() }

    fun setDark(d: Boolean) { darkTheme.value = d; prefs.edit().putBoolean("dark", d).apply() }

    // ---------------------------------------------------------------- commands

    private suspend fun sendAwaitAck(frame: ByteArray, timeoutMs: Long = 1500): Boolean? {
        val d = CompletableDeferred<Boolean>()
        ackWait = Triple(frame[2].toInt() and 0xFF, frame[3].toInt() and 0xFF, d)
        write(frame)
        log('>', "${Ubx.name(frame[2].toInt() and 0xFF, frame[3].toInt() and 0xFF)} · ${frame.size - 8} B sent")
        return withTimeoutOrNull(timeoutMs) { d.await() }.also {
            ackWait = null
            val nm = Ubx.name(frame[2].toInt() and 0xFF, frame[3].toInt() and 0xFF)
            if (it == null) diag("$nm: ${timeoutMs} ms: no ACK/NAK received") else if (!it) diag("$nm: NAK (rejected)")
        }
    }

    private fun busy(msg: String?) = _config.update { it.copy(busy = msg) }
    private fun result(msg: String, ok: Boolean) = _config.update { it.copy(busy = null, message = msg, ok = ok) }

    suspend fun pollVersion(): MonVer? = cmdLock.withLock {
        val d = CompletableDeferred<MonVer>()
        versionWait = d
        write(CfgCodec.pollMonVer())
        withTimeoutOrNull(1500) { d.await() }.also { versionWait = null }
    }

    /** Reads the whole configuration (about 1000+ keys) page by page. */
    fun readConfig(layer: ReadLayer = _config.value.layer) {
        scope.launch {
            cmdLock.withLock {
                busy("Reading ${layer.label} layer…")
                val t0 = System.currentTimeMillis()
                val bad0 = parser.badFrames
                val all = LinkedHashMap<Long, Long>()
                var pos = 0
                var failed = false
                var emptyLayer = false
                while (true) {
                    val page = CompletableDeferred<ByteArray>()
                    valgetSink = { page.complete(it) }
                    val ack = sendAwaitAck(CfgCodec.valGet(layer, listOf(CfgCodec.ALL_KEYS), pos), 2000)
                    val payload = withTimeoutOrNull(300) { page.await() }
                    valgetSink = null
                    if (payload == null) {
                        // BBR and Flash answer VALGET with a NAK when they hold no keys at all: that is an empty layer, not an error.
                        if (pos == 0 && ack == false && (layer == ReadLayer.BBR || layer == ReadLayer.FLASH)) emptyLayer = true
                        else if (ack != true && pos == 0) failed = true
                        break
                    }
                    val vals = CfgCodec.parseValGet(payload)
                    vals.forEach { (k, v) -> all[k] = v }
                    busy("Reading ${layer.label} layer… ${all.size} keys")
                    if (vals.size < CfgCodec.MAX_PER_MSG) break
                    pos += vals.size
                }
                diag("Config read (${layer.label}): ${all.size} keys, %.1f s, %d new bad frames".format((System.currentTimeMillis() - t0) / 1000.0, parser.badFrames - bad0))
                if (emptyLayer) {
                    _config.update { it.copy(values = emptyMap(), layer = layer, loadedAt = System.currentTimeMillis()) }
                    result("${layer.label} holds no saved settings: the receiver uses its defaults for every key", true)
                } else if (failed) result("No response from receiver. Is UBX enabled as a USB input protocol?", false)
                else {
                    _config.update { it.copy(values = all, layer = layer, loadedAt = System.currentTimeMillis()) }
                    result("${all.size} keys read (${layer.label})", true)
                }
            }
        }
    }

    fun setReadLayer(l: ReadLayer) { _config.update { it.copy(layer = l) }; readConfig(l) }
    fun setWriteLayers(l: WriteLayers) = _config.update { it.copy(writeLayers = l) }

    fun stage(key: Long, value: Long) = _config.update { c ->
        val cur = c.values[key]
        c.copy(pending = if (cur == value) c.pending - key else c.pending + (key to value))
    }

    /** Stages values from a backup (values equal to the device's are skipped). */
    fun stageAll(values: Map<Long, Long>) = _config.update { c ->
        c.copy(pending = c.pending + values.filter { (k, v) -> c.values[k] != v })
    }

    fun unstage(key: Long) = _config.update { it.copy(pending = it.pending - key) }
    fun discardPending() = _config.update { it.copy(pending = emptyMap()) }

    fun applyPending() {
        val p = _config.value.pending.toList()
        if (p.isEmpty()) return
        applyValues(p, "${p.size} changes") { _config.update { it.copy(pending = emptyMap()) } }
    }

    fun applyPreset(preset: Preset, layers: WriteLayers = _config.value.writeLayers) =
        applyValues(preset.resolve(), "'${preset.title}' profile", layers) {}

    private fun applyValues(values: List<Pair<Long, Long>>, label: String, layers: WriteLayers = _config.value.writeLayers, onOk: () -> Unit) {
        scope.launch {
            cmdLock.withLock {
                busy("Writing $label (${layers.label})…")
                val chunks = values.chunked(CfgCodec.MAX_PER_MSG)
                var ok = true
                chunks.forEachIndexed { i, chunk ->
                    if (!ok) return@forEachIndexed
                    val tx = when { chunks.size == 1 -> 0; i == 0 -> 1; i == chunks.lastIndex -> 3; else -> 2 }
                    if (sendAwaitAck(CfgCodec.valSet(layers.mask, chunk, tx)) != true) ok = false
                }
                if (ok) {
                    if (layers.mask and 1 != 0) _config.update { it.copy(values = it.values + values) }
                    onOk()
                    result("$label applied · ${layers.label}", true)
                } else result("$label rejected (NAK or no response). The keys may not be supported by this firmware.", false)
            }
        }
    }

    fun deleteKeys(keys: List<Long>, layers: Int) {
        scope.launch {
            cmdLock.withLock {
                busy("Deleting keys…")
                val ok = sendAwaitAck(CfgCodec.valDel(layers, keys)) == true
                result(if (ok) "${keys.size} keys deleted from persistent layer" else "Delete rejected", ok)
            }
        }
    }

    fun saveToFlash() = simpleCommand(CfgCodec.saveToFlash(), "RAM settings saved to BBR and Flash", "Save failed")

    fun factoryReset() {
        simpleCommand(CfgCodec.factoryDefaults(), "Reverted to factory defaults", "Factory reset failed") {
            delay(600); readConfig(ReadLayer.RAM)
        }
    }

    fun reset(kind: CfgCodec.Reset) {
        write(CfgCodec.reset(kind))
        log('>', "CFG-RST ${kind.label} start sent")
        resetSession()
        result("${kind.label} start command sent", true)
    }

    private fun simpleCommand(frame: ByteArray, okMsg: String, failMsg: String, after: suspend () -> Unit = {}) {
        scope.launch {
            cmdLock.withLock {
                busy("Sending command…")
                val ok = sendAwaitAck(frame, 3000) == true
                result(if (ok) okMsg else failMsg, ok)
            }
            after()
        }
    }

    /** Raw UBX from the console: class, id, payload, e.g. "06 8B 00 00 00 00 01 00 21 30". */
    fun sendRawUbx(hex: String): String {
        val bytes = hex.replace("0x", "").split(Regex("[\\s,]+")).filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }
        if (bytes.size < 2) return "Class and ID are required"
        val f = Ubx.frame(bytes[0].toInt() and 0xFF, bytes[1].toInt() and 0xFF, bytes.drop(2).toByteArray())
        write(f)
        log('>', "${Ubx.name(f[2].toInt() and 0xFF, f[3].toInt() and 0xFF)} · ${f.size - 8} B sent")
        return "Sent: " + f.joinToString(" ") { "%02X".format(it) }
    }

    // ---------------------------------------------------------------- NTRIP

    private fun loadNtrip() = NtripConfig(
        host = prefs.getString("n_host", "") ?: "", port = prefs.getInt("n_port", 2101),
        mount = prefs.getString("n_mount", "") ?: "", user = prefs.getString("n_user", "") ?: "",
        pass = prefs.getString("n_pass", "") ?: "", sendGga = prefs.getBoolean("n_gga", true),
    )

    fun setNtripConfig(c: NtripConfig) {
        _ntrip.update { it.copy(config = c) }
        prefs.edit().putString("n_host", c.host).putInt("n_port", c.port).putString("n_mount", c.mount)
            .putString("n_user", c.user).putString("n_pass", c.pass).putBoolean("n_gga", c.sendGga).apply()
    }

    fun startNtrip() {
        stopNtrip()
        val cfg = _ntrip.value.config
        if (cfg.host.isBlank() || cfg.mount.isBlank()) { _ntrip.update { it.copy(status = NtripStatus.ERROR, error = "Host and mountpoint are required") }; return }
        val client = NtripClient(cfg)
        ntripClient = client
        _ntrip.update { it.copy(status = NtripStatus.CONNECTING, error = null, bytes = 0) }
        ntripJob = scope.launch {
            var attempt = 0
            while (isActive && ntripClient === client) {
                try {
                    client.run(
                        onConnected = {
                            attempt = 0
                            _ntrip.update { it.copy(status = NtripStatus.STREAMING, error = null) }
                            log('>', "NTRIP ${cfg.host}:${cfg.port}/${cfg.mount} connected")
                            sendGga()
                        },
                        onData = { b, n ->
                            write(b.copyOf(n))
                            _ntrip.update { it.copy(bytes = it.bytes + n, lastDataAt = System.currentTimeMillis()) }
                        },
                    )
                } catch (e: Exception) {
                    if (ntripClient !== client) break
                    val msg = e.message ?: e.javaClass.simpleName
                    _ntrip.update { it.copy(status = NtripStatus.ERROR, error = msg) }
                    log('X', "NTRIP: $msg")
                    if (msg.contains("401") || msg.contains("404")) break
                }
                if (ntripClient !== client) break
                attempt++
                delay(minOf(30_000L, 2000L * attempt))
                _ntrip.update { it.copy(status = NtripStatus.CONNECTING) }
            }
        }
    }

    fun stopNtrip() {
        ntripClient?.stop(); ntripClient = null
        ntripJob?.cancel(); ntripJob = null
        _ntrip.update { it.copy(status = NtripStatus.OFF) }
    }

    private fun sendGga() {
        val c = ntripClient ?: return
        if (!_ntrip.value.config.sendGga) return
        val p = _nav.value.pvt ?: return
        if (p.fixType < 2) return
        val q = when (fixClass(p)) { 4 -> 4; 3 -> 5; 2 -> 2; 1 -> 1; else -> 0 }
        val gga = NtripClient.gga(p.lat, p.lon, p.hMsl, q, p.numSv, _nav.value.dop?.h ?: p.pDop, p.hour, p.min, p.sec + p.nano.coerceAtLeast(0) / 1e9)
        scope.launch { c.sendGga(gga) }
        _ntrip.update { it.copy(ggaSentAt = System.currentTimeMillis()) }
    }

    fun fetchMounts() {
        val cfg = _ntrip.value.config
        _ntrip.update { it.copy(mountsBusy = true, error = null) }
        scope.launch {
            try {
                val list = NtripClient(cfg).fetchSourceTable()
                _ntrip.update { it.copy(mounts = list, mountsBusy = false, error = if (list.isEmpty()) "Sourcetable is empty" else null) }
            } catch (e: Exception) {
                _ntrip.update { it.copy(mountsBusy = false, error = e.message ?: "Could not fetch sourcetable") }
            }
        }
    }

    // ---------------------------------------------------------------- logging

    fun startRecording() {
        try {
            val path = recorder.start()
            _record.value = RecordState(true, path, 0, System.currentTimeMillis())
            log('>', "Recording started: $path")
        } catch (e: Exception) {
            _record.value = RecordState(false, "Error: ${e.message}")
        }
    }

    fun stopRecording() {
        if (!recorder.active) return
        recorder.stop()
        _record.update { it.copy(active = false, bytes = recorder.bytes) }
    }
}
