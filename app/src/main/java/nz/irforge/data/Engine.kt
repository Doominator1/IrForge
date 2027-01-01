package nz.irforge.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.ConsumerIrManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.*
import nz.irforge.ir.Encoder
import nz.irforge.ir.IrFile
import nz.irforge.ir.Signal
import nz.irforge.ir.Waveform
import nz.irforge.usb.Tiqiaa
import java.util.concurrent.Executors

/** A sendable button, independent of where it came from. */
class Btn(val name: String, val canon: Canon, val dedupeKey: Any, private val provider: () -> Signal) {
    val signal: Signal by lazy(provider)
}

sealed class DevStatus(val label: String) {
    data object None : DevStatus("No blaster")
    data object NeedPermission : DevStatus("Tap to grant USB")
    data class Tiqiaa(val version: String) : DevStatus("Tiqiaa $version")
    data object BuiltIn : DevStatus("Built-in IR")
    data class Error(val msg: String) : DevStatus("Error")
}

class JobStatus(
    val kind: String, val title: String, val detail: String = "", val progress: Float = -1f,
    val sent: Long = 0, val total: Long = 0, val paused: Boolean = false,
)

class Capture(val timings: IntArray, val decoded: Signal.Parsed?, val at: Long = System.currentTimeMillis()) {
    val signal: Signal get() = decoded ?: Signal.Raw(38000, 0.33f, timings)
}

class Engine(private val app: Context, val settings: Settings) {
    private val ioThread = Executors.newSingleThreadExecutor { r -> Thread(r, "ir-io").apply { isDaemon = true } }
    private val io = ioThread.asCoroutineDispatcher()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val cir: ConsumerIrManager? = try { app.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager } catch (_: Exception) { null }
    val hasBuiltIn = cir?.hasIrEmitter() == true

    val status = mutableStateOf<DevStatus>(DevStatus.None)
    val job = mutableStateOf<JobStatus?>(null)
    val lastError = mutableStateOf<String?>(null)
    val captures = mutableStateListOf<Capture>()
    val capturing = mutableStateOf(false)
    val txCount = mutableStateOf(0L)
    var haptics: Haptics? = null
    private fun hap(h: Haptics.H) { haptics?.play(h) }
    /** Button currently being spammed/held (for UI highlighting). */
    val activeBtn = mutableStateOf<Btn?>(null)

    @Volatile private var dev: Tiqiaa? = null
    private var devHandle: UsbDevice? = null
    private var running: Job? = null
    private val paused = mutableStateOf(false)
    @Volatile private var skipFlag = false
    /** Bumped on every stop; in-flight USB waits bail out immediately when it changes. */
    @Volatile private var abortGen = 0
    private val pendingTaps = java.util.concurrent.atomic.AtomicInteger(0)

    private val cache = object : LinkedHashMap<Any, Pair<Waveform, ByteArray?>>(512, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Any, Pair<Waveform, ByteArray?>>?) = size > 4096
    }

    // ------------------------------------------------------------------ device
    fun matches(d: UsbDevice): Boolean {
        val vp = settings.usbVidPid.state.value.lowercase().split(':')
        val vid = vp.getOrNull(0)?.toIntOrNull(16); val pid = vp.getOrNull(1)?.toIntOrNull(16)
        return (d.vendorId == 0x10c4 && d.productId == 0x8468) || (vid != null && d.vendorId == vid && (pid == null || d.productId == pid))
    }

    fun refreshDevice(requestPermission: Boolean = false) {
        if (dev?.active == true) return
        val d = usb.deviceList.values.firstOrNull(::matches)
        if (d == null) { status.value = if (useBuiltIn()) DevStatus.BuiltIn else DevStatus.None; return }
        if (!usb.hasPermission(d)) {
            status.value = DevStatus.NeedPermission
            if (requestPermission) {
                val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val pi = PendingIntent.getBroadcast(app, 0, Intent(ACTION_PERM).setPackage(app.packageName), flags)
                usb.requestPermission(d, pi)
            }
            return
        }
        devHandle = d
        scope.launch {
            val r = withContext(io) {
                runCatching { Tiqiaa.open(usb, d).also { t -> dev = t }.let { t -> runCatching { t.version() }.getOrDefault("ready") } }
            }
            r.onSuccess { status.value = DevStatus.Tiqiaa(it) }
                .onFailure { status.value = DevStatus.Error(it.message ?: "open failed"); lastError.value = it.message }
        }
    }

    fun onDetached(d: UsbDevice?) {
        if (d == null || d.deviceName == devHandle?.deviceName) {
            val t = dev; dev = null; devHandle = null
            if (t != null) scope.launch(io) { t.close() }
            if (running != null && settings.backend.state.value != "builtin" && !useBuiltIn()) stopJob()
            status.value = if (useBuiltIn()) DevStatus.BuiltIn else DevStatus.None
        }
    }

    private fun useBuiltIn() = hasBuiltIn && settings.backend.state.value != "tiqiaa"
    private fun wantTiqiaa() = settings.backend.state.value != "builtin"

    fun shutdown() { val t = dev; dev = null; runBlocking(io) { t?.close() } }

    // ------------------------------------------------------------------ transmit
    private fun prepare(key: Any, sig: Signal, tiq: Boolean): Pair<Waveform, ByteArray?> {
        val ck = Triple(key, settings.frames.state.value, settings.necRepeats.state.value)
        synchronized(cache) { cache[ck]?.let { if (!tiq || it.second != null) return it } }
        var frames = settings.frames.state.value.coerceIn(1, 10)
        var w = Encoder.render(sig, Encoder.Opts(frames, settings.necRepeats.state.value.coerceIn(0, 10)))
        var bytes: ByteArray? = null
        if (tiq) {
            bytes = Tiqiaa.toTiqiaa(w.timings)
            // shrink repeats until it fits the 1 KiB Tiqiaa packet
            while (bytes!!.size > Tiqiaa.MAX_TICK_BYTES && frames > 1) {
                frames--; w = Encoder.render(sig, Encoder.Opts(frames, 0)); bytes = Tiqiaa.toTiqiaa(w.timings)
            }
            if (bytes.size > Tiqiaa.MAX_TICK_BYTES) {
                // still too long (very long raw): truncate on a mark boundary
                var n = w.timings.size
                while (n > 1 && Tiqiaa.toTiqiaa(w.timings.copyOf(n)).size > Tiqiaa.MAX_TICK_BYTES) n -= 2
                w = Waveform(w.carrier, w.timings.copyOf(maxOf(1, n or 1).coerceAtMost(w.timings.size)))
                bytes = Tiqiaa.toTiqiaa(w.timings)
            }
        }
        val res = w to bytes
        synchronized(cache) { cache[ck] = res }
        return res
    }

    /** Blocking send on the IO thread. Returns false if nothing could transmit. */
    private fun sendBlocking(key: Any, sig: Signal, waitAir: Boolean = true): Boolean {
        if (sig is Signal.Raw && sig.timings.none { it != 0 }) return false // corrupt/empty DB entry: skip silently
        val t = dev
        if (t != null && t.active && wantTiqiaa()) {
            val (w, b) = prepare(key, sig, true)
            if (w.timings.isEmpty()) return false
            val fb = if (settings.carrierMode.state.value == "table") Tiqiaa.freqByte(w.carrier) else 0
            val gen = abortGen
            val t0 = System.nanoTime()
            t.sendIr(fb, b!!, w.durationUs, settings.skipModeSwitch.state.value) { abortGen != gen }
            // The Tiqiaa may ack a code before it has finished emitting it. Wait out the code's own air time
            // (+ a few ms frame gap) so the next code can't cut this one off. No extra delay beyond that.
            val airMs = w.durationUs / 1000 + AIR_GAP_MS
            while (waitAir && abortGen == gen) {
                val left = airMs - (System.nanoTime() - t0) / 1_000_000
                if (left <= 0) break
                Thread.sleep(minOf(left, 20))
            }
            return true
        }
        val c = cir
        if (c != null && useBuiltIn()) {
            val (w, _) = prepare(key, sig, false)
            if (w.timings.isEmpty()) return false
            var pat = w.timings
            // ConsumerIrManager limit: total < 2 s
            var tot = 0L; var n = 0
            while (n < pat.size && tot + pat[n] < 1_900_000) { tot += pat[n]; n++ }
            if (n < pat.size) pat = pat.copyOf(n)
            c.transmit(w.carrier, pat)
            return true
        }
        return false
    }

    private suspend fun send(key: Any, sig: Signal, waitAir: Boolean = true): Boolean = withContext(io) {
        try { sendBlocking(key, sig, waitAir).also { ok -> if (ok) withContext(Dispatchers.Main) { txCount.value++ } } } catch (e: Exception) {
            withContext(Dispatchers.Main) { hap(Haptics.H.ERROR); lastError.value = e.message ?: e.toString() }
            if (dev?.active != true) throw e
            false
        }
    }

    val canTransmit: Boolean get() = (dev?.active == true && wantTiqiaa()) || (cir != null && useBuiltIn())

    private fun noOutput() { hap(Haptics.H.ERROR); lastError.value = "No IR output. Plug in the Tiqiaa blaster (or enable built-in IR)." }

    /** One-shot send (does not cancel running jobs; interleaves on the IO queue). */
    fun tap(b: Btn) {
        if (!canTransmit) { noOutput(); return }
        // never let rapid taps pile up behind the USB round-trip (keeps taps feeling instant)
        if (pendingTaps.get() >= 2) return
        pendingTaps.incrementAndGet()
        scope.launch { try { runCatching { send(b.dedupeKey, b.signal) } } finally { pendingTaps.decrementAndGet() } }
    }

    fun preview(sig: Signal) { if (!canTransmit) { noOutput(); return }; scope.launch { runCatching { send(sig, sig) } } }

    private fun startJob(block: suspend CoroutineScope.() -> Unit) {
        running?.cancel()
        abortGen++
        paused.value = false; skipFlag = false
        val j = scope.launch(start = CoroutineStart.LAZY) {
            try { block() } catch (_: CancellationException) { } catch (e: Exception) { lastError.value = e.message ?: e.toString() }
            finally { if (running === coroutineContext[Job]) { job.value = null; running = null; activeBtn.value = null } }
        }
        running = j
        j.start()
    }

    /** @param feel haptic for the stop: STOP (explicit), RELEASE (hold let go), or null (silent). */
    fun stopJob(feel: Haptics.H? = Haptics.H.STOP) {
        val had = running != null
        if (had && feel != null) hap(feel)
        abortGen++
        running?.cancel(); running = null; job.value = null; paused.value = false; activeBtn.value = null
        // abort whatever the blaster is currently emitting
        val t = dev
        if (had && t != null && !capturing.value) scope.launch(io) { if (t.active) t.idle() }
    }

    /** Pure carrier: 38 kHz (or chosen) bursts with no code. burstUs on, gapUs off. */
    fun carrier(burstUs: Int, gapUs: Int, freq: Int = 38000) {
        if (!canTransmit) { noOutput(); return }
        hap(Haptics.H.START)
        startJob {
            val burst = burstUs.coerceIn(100, 1_000_000)
            // pack as many on/off cycles as fit in one transfer (~0.25 s) so throughput isn't round-trip bound
            val cycle = burst + gapUs.coerceAtLeast(0)
            val reps = if (gapUs <= 0) 1 else maxOf(1, minOf(200, 250_000 / cycle))
            val l = ArrayList<Int>()
            val one = if (gapUs <= 0) maxOf(burst, 300_000) else burst // continuous: long single burst per transfer
            repeat(reps) { i -> l.add(one); if (gapUs > 0 && i < reps - 1) l.add(gapUs) }
            val sig = Signal.Raw(freq, 0.33f, l.toIntArray())
            val key = "carrier:$burst:$gapUs:$freq"
            var n = 0L; val t0 = System.nanoTime()
            while (isActive) {
                waitIfPaused()
                send(key, sig, waitAir = false); n++   // carrier: v1 behaviour, upload next chunk while this one emits
                if (gapUs > 0) delay((gapUs / 1000L).coerceAtLeast(0)) else yield()
                val secs = (System.nanoTime() - t0) / 1e9
                job.value = JobStatus("spam", "Carrier ${freq / 1000.0} kHz", "burst ${burst}µs · gap ${gapUs}µs · %.0fs".format(secs), sent = n, paused = paused.value)
            }
        }
    }
    fun togglePause() { paused.value = !paused.value; job.value = job.value?.let { JobStatus(it.kind, it.title, it.detail, it.progress, it.sent, it.total, paused.value) } }
    fun skip() { skipFlag = true }

    private suspend fun waitIfPaused() { while (paused.value) delay(60) }

    /** Repeat while held. Returns the Job so the UI can cancel on release. */
    fun hold(b: Btn) {
        if (!canTransmit) { noOutput(); return }
        hap(Haptics.H.HOLD_START)
        startJob {
            activeBtn.value = b
            var n = 0L
            while (isActive) {
                send(b.dedupeKey, b.signal); n++
                if (n > 1) hap(Haptics.H.HOLD_TICK)
                job.value = JobStatus("hold", "Holding ${b.name}", "$n sent", sent = n)
                val iv = settings.holdIntervalMs.state.value.toLong(); if (iv > 0) delay(iv) else yield()
            }
        }
    }

    fun spam(b: Btn, count: Int = settings.spamCount.state.value, intervalMs: Int = settings.spamIntervalMs.state.value) {
        if (!canTransmit) { noOutput(); return }
        hap(Haptics.H.SPAM_START)
        startJob {
            activeBtn.value = b
            var n = 0L
            val t0 = System.nanoTime()
            while (isActive && (count <= 0 || n < count)) {
                waitIfPaused()
                send(b.dedupeKey, b.signal); n++
                val rate = n * 1e9 / (System.nanoTime() - t0 + 1)
                job.value = JobStatus("spam", "Spamming ${b.name}", "%d sent · %.1f/s".format(n, rate),
                    if (count > 0) n.toFloat() / count else -1f, n, count.toLong(), paused.value)
                if (intervalMs > 0) delay(intervalMs.toLong()) else yield()
            }
            if (isActive) hap(Haptics.H.DONE)
        }
    }

    class LoopItem(val remote: String, val btn: Btn)

    fun runLoop(items: List<LoopItem>, delayMs: Int, repeatsEach: Int, passes: Int, label: String) {
        if (!canTransmit) { noOutput(); return }
        if (items.isEmpty()) { hap(Haptics.H.ERROR); lastError.value = "Loop matched 0 codes"; return }
        hap(Haptics.H.START)
        startJob {
            val total = items.size.toLong() * (if (passes <= 0) 1 else passes)
            var sent = 0L; var pass = 0
            val t0 = System.nanoTime()
            while (isActive && (passes <= 0 || pass < passes)) {
                pass++
                for ((i, it) in items.withIndex()) {
                    waitIfPaused()
                    if (!isActive) break
                    skipFlag = false
                    for (r in 0 until maxOf(1, repeatsEach)) {
                        if (skipFlag) break
                        send(it.btn.dedupeKey, it.btn.signal)
                    }
                    sent++
                    val el = (System.nanoTime() - t0) / 1e9
                    val per = el / sent
                    val left = if (passes <= 0) -1.0 else (total - sent) * per
                    job.value = JobStatus("loop", "$label · pass $pass${if (passes > 0) "/$passes" else ""}",
                        "${i + 1}/${items.size}  ${it.remote} → ${it.btn.name}" + (if (left >= 0) "  ·  ETA ${fmt(left)}" else ""),
                        if (passes <= 0) (i + 1f) / items.size else sent.toFloat() / total, sent, total, paused.value)
                    if (delayMs > 0) delay(delayMs.toLong()) else yield()
                }
            }
            if (isActive) hap(Haptics.H.DONE)
        }
    }

    private fun fmt(s: Double): String { val t = s.toLong(); return if (t >= 3600) "%dh%02dm".format(t / 3600, t / 60 % 60) else "%d:%02d".format(t / 60, t % 60) }

    // ------------------------------------------------------------------ capture
    fun startCapture(continuous: Boolean) {
        val t = dev
        if (t == null || !t.active) { hap(Haptics.H.ERROR); lastError.value = "Learning needs the Tiqiaa USB transceiver connected."; return }
        startJob {
            capturing.value = true
            try {
                job.value = JobStatus("capture", "Learning", "Point a remote at the blaster and press a button")
                withContext(io) { t.startRecv() }
                val timeout = settings.captureTimeoutS.state.value.coerceIn(3, 600) * 1000L
                val deadline = System.currentTimeMillis() + timeout
                while (isActive) {
                    if (!continuous && System.currentTimeMillis() > deadline) { lastError.value = "Capture timed out"; break }
                    val raw = withContext(io) { t.recvOnce(400) { !isActive } } ?: continue
                    val clean = cleanCapture(raw, settings.carrierFilterUs.state.value)
                    if (clean.size < 3) continue
                    captures.add(0, Capture(clean, Encoder.tryDecode(clean)))
                    hap(Haptics.H.SUCCESS)
                    job.value = JobStatus("capture", "Learning", "${captures.size} captured")
                    if (!continuous) break
                    withContext(io) { t.startRecv() }
                }
            } finally {
                capturing.value = false
                withContext(NonCancellable + io) { if (t.active) t.idle() }
            }
        }
    }

    /** Merge carrier ripple (spaces shorter than filterUs) into marks; strip leading/trailing junk. */
    fun cleanCapture(t: IntArray, filterUs: Int): IntArray {
        val out = ArrayList<Int>(t.size)
        var i = 0
        while (i < t.size) {
            val v = t[i]
            if (out.isEmpty()) { if (i % 2 == 0) out.add(v); i++; continue }
            val isSpace = i % 2 == 1
            if (isSpace && filterUs > 0 && v < filterUs && i + 1 < t.size) {
                out[out.size - 1] += v + t[i + 1]; i += 2; continue
            }
            out.add(v); i++
        }
        // drop trailing huge gap / make odd
        while (out.size > 1 && out.size % 2 == 0) out.removeAt(out.size - 1)
        return out.toIntArray()
    }

    companion object {
        const val ACTION_PERM = "nz.irforge.USB_PERMISSION"
        /** Silence after a code's last mark so receivers see the frame end (protocol gaps are stripped when rendering). */
        const val AIR_GAP_MS = 8
    }
}

fun IrFile.Entry.toBtn() = Btn(name, CanonMatcher.of(name), signal) { signal }
