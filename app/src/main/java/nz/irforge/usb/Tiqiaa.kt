package nz.irforge.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.util.Log
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.roundToLong

/**
 * Kotlin port of normanr/tiqiaa-usb-ir-py (Tiqiaa Tview / "Xiaomi"-style USB IR transceiver, 10c4:8468).
 * All public calls are blocking and must be made from ONE thread (IrOutput serialises them).
 */
class Tiqiaa private constructor(
    private val conn: UsbDeviceConnection,
    private val intf: UsbInterface,
    private val rep: UsbEndpoint,
    private val wep: UsbEndpoint,
) {
    enum class Cmd(val c: Char) { Unknown('H'), Version('V'), IdleMode('L'), SendMode('S'), RecvMode('R'), Data('D'), Output('O'), Cancel('C') }
    enum class State(val v: Int) { Idle(3), Send(9), Recv(19), Unknown(-1) }

    class Reply(val id: Int, val type: Char, val state: State, val data: ByteArray)

    private val replies = LinkedBlockingQueue<Any>()
    @Volatile var active = true; private set
    @Volatile var state: State = State.Unknown; private set
    private var cmdId = 0
    private var packetIdx = 0
    private val reader: Thread

    init {
        reader = thread(name = "tiqiaa-rx", isDaemon = true) { readLoop() }
    }

    private fun nextId(): Int { cmdId = if (cmdId < MAX_CMD_ID) cmdId + 1 else 1; return cmdId }

    private fun sendReport(data: ByteArray) {
        val report = ByteArray(data.size + 4)
        report[0] = 'S'.code.toByte(); report[1] = 'T'.code.toByte()
        System.arraycopy(data, 0, report, 2, data.size)
        report[report.size - 2] = 'E'.code.toByte(); report[report.size - 1] = 'N'.code.toByte()
        if (report.size > MAX_PACKET) throw IOException("Signal too long for Tiqiaa (${report.size} > $MAX_PACKET bytes)")
        packetIdx = if (packetIdx < MAX_PACKET_INDEX) packetIdx + 1 else 1
        val count = (report.size + MAX_FRAG - 1) / MAX_FRAG
        var off = 0; var idx = 0
        val buf = ByteArray(5 + MAX_FRAG)
        while (off < report.size) {
            idx++
            val n = minOf(MAX_FRAG, report.size - off)
            buf[0] = WRITE_REPORT_ID.toByte(); buf[1] = (n + 3).toByte(); buf[2] = packetIdx.toByte()
            buf[3] = count.toByte(); buf[4] = idx.toByte()
            System.arraycopy(report, off, buf, 5, n)
            val w = conn.bulkTransfer(wep, buf, 5 + n, 1000)
            if (w < 0) throw IOException("USB write failed")
            off += n
        }
    }

    private fun readLoop() {
        val buf = ByteArray(maxOf(64, rep.maxPacketSize))
        val packet = java.io.ByteArrayOutputStream()
        var errors = 0
        while (active) {
            val t0 = System.nanoTime()
            val n = conn.bulkTransfer(rep, buf, buf.size, 250)
            if (n < 0) {
                // timeout or error (Android returns -1 for both). Avoid spinning if it fails instantly (detached).
                if (System.nanoTime() - t0 < 20_000_000) try { Thread.sleep(25) } catch (_: InterruptedException) { }
                continue
            }
            if (n < 5) { packet.reset(); continue }
            val reportId = buf[0].toInt() and 0xFF
            val fragSize = (buf[1].toInt() and 0xFF) - 3
            val fragCount = buf[3].toInt() and 0xFF
            val fragIdx = buf[4].toInt() and 0xFF
            if (reportId != READ_REPORT_ID || fragSize < 0 || fragSize > n - 5) { packet.reset(); errors++; continue }
            if (fragIdx == 1) packet.reset()
            packet.write(buf, 5, fragSize)
            if (fragIdx != fragCount) continue
            val p = packet.toByteArray(); packet.reset()
            if (p.size < 7 || p[0] != 'S'.code.toByte() || p[1] != 'T'.code.toByte() ||
                p[p.size - 2] != 'E'.code.toByte() || p[p.size - 1] != 'N'.code.toByte()) { errors++; continue }
            val body = p.copyOfRange(2, p.size - 2)
            val id = body[0].toInt() and 0xFF
            val type = (body[1].toInt() and 0xFF).toChar()
            val stv = body[body.size - 1].toInt() and 0xFF
            val st = State.entries.firstOrNull { it.v == stv } ?: State.Unknown
            state = st
            replies.offer(Reply(id, type, st, body.copyOfRange(2, body.size - 1)))
        }
        if (errors > 0) Log.w(TAG, "rx framing errors: $errors")
    }

    /** Sends a command and waits for its reply. For [Cmd.Output] any id is accepted (device pushes captures). */
    fun cmd(type: Cmd, payload: ByteArray = ByteArray(0), timeoutMs: Long = 1500, cancel: () -> Boolean = { false }): Reply? {
        if (!active) throw IOException("Device closed")
        replies.clear()
        val id = nextId()
        val d = ByteArray(2 + payload.size)
        d[0] = id.toByte(); d[1] = type.c.code.toByte()
        System.arraycopy(payload, 0, d, 2, payload.size)
        sendReport(d)
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (true) {
            if (cancel()) return null
            val left = (deadline - System.nanoTime()) / 1_000_000
            if (left <= 0) {
                if (type == Cmd.Output) return null
                throw IOException("Tiqiaa: no reply to ${type.name}")
            }
            val r = replies.poll(minOf(left, 100), TimeUnit.MILLISECONDS) ?: continue
            if (r !is Reply) continue
            if (type == Cmd.Output || r.id == id) return r
        }
    }

    fun version(): String {
        val r = cmd(Cmd.Version) ?: return "?"
        return if (r.data.size >= 2) "${r.data[0].toInt().toChar()}${r.data[1].toInt() and 0xFF} " +
            String(r.data, 2, r.data.size - 2, Charsets.US_ASCII).trim { it <= ' ' } else "?"
    }

    /** @param ticks Tiqiaa-encoded data bytes. @param skipMode skip SendMode if device is already in Send state. */
    fun sendIr(freqByte: Int, ticks: ByteArray, durationUs: Long, skipMode: Boolean, cancel: () -> Boolean = { false }) {
        if (!(skipMode && state == State.Send)) cmd(Cmd.SendMode, cancel = cancel) ?: return
        val payload = ByteArray(ticks.size + 1)
        payload[0] = freqByte.toByte()
        System.arraycopy(ticks, 0, payload, 1, ticks.size)
        if (cmd(Cmd.Data, payload, timeoutMs = 1500 + durationUs / 1000, cancel = cancel) == null) state = State.Unknown
    }

    /** Enter receive mode. */
    fun startRecv() { cmd(Cmd.RecvMode) }

    /** Wait for one captured burst; returns null on cancel/timeout. */
    fun recvOnce(timeoutMs: Long, cancel: () -> Boolean): IntArray? {
        val r = cmd(Cmd.Output, timeoutMs = timeoutMs, cancel = cancel) ?: return null
        if (r.data.isEmpty()) return null
        return fromTiqiaa(r.data)
    }

    fun idle() { state = State.Unknown; try { cmd(Cmd.IdleMode, timeoutMs = 800) } catch (_: Exception) { } }

    fun close() {
        if (!active) return
        try { idle() } catch (_: Exception) { }
        active = false
        try { reader.join(600) } catch (_: Exception) { }
        try { conn.releaseInterface(intf) } catch (_: Exception) { }
        try { conn.close() } catch (_: Exception) { }
    }

    companion object {
        private const val TAG = "Tiqiaa"
        const val MAX_FRAG = 56
        const val MAX_PACKET = 1024
        const val MAX_PACKET_INDEX = 15
        const val MAX_CMD_ID = 0x7f
        const val READ_REPORT_ID = 1
        const val WRITE_REPORT_ID = 2
        const val TICK_US = 16
        /** Max ticks payload: 1024 - "ST"(2) - hdr(2) - freq(1) - "EN"(2). */
        const val MAX_TICK_BYTES = MAX_PACKET - 7

        /** Known carrier table used by the Tiqiaa firmware (index = freq byte). Experimental. */
        val FREQ_TABLE = intArrayOf(38000, 37900, 37917, 36000, 40000, 39700, 35750, 36400, 36700, 37000, 37700, 38380,
            38400, 38462, 38740, 39200, 42000, 43600, 44000, 33000, 33500, 34000, 34500, 35000, 40500, 41000, 41500,
            42500, 43000, 45000)

        fun freqByte(freq: Int): Int = FREQ_TABLE.indices.minBy { kotlin.math.abs(FREQ_TABLE[it] - freq) }

        fun open(mgr: UsbManager, dev: UsbDevice): Tiqiaa {
            for (i in 0 until dev.interfaceCount) {
                val intf = dev.getInterface(i)
                var rin: UsbEndpoint? = null; var wout: UsbEndpoint? = null
                for (e in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(e)
                    if (ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK && ep.type != UsbConstants.USB_ENDPOINT_XFER_INT) continue
                    if (ep.direction == UsbConstants.USB_DIR_IN && rin == null) rin = ep
                    if (ep.direction == UsbConstants.USB_DIR_OUT && wout == null) wout = ep
                }
                if (rin != null && wout != null) {
                    val conn = mgr.openDevice(dev) ?: throw IOException("openDevice failed (permission?)")
                    if (!conn.claimInterface(intf, true)) { conn.close(); throw IOException("claimInterface failed") }
                    return Tiqiaa(conn, intf, rin, wout)
                }
            }
            throw IOException("No IN/OUT endpoints on ${dev.deviceName}")
        }

        /** µs timings (alternating, starting with mark) → Tiqiaa tick bytes with error accumulation. */
        fun toTiqiaa(timings: IntArray): ByteArray {
            val out = java.io.ByteArrayOutputStream(timings.size * 2)
            var exactUs = 0.0; var emittedTicks = 0L
            for ((i, t) in timings.withIndex()) {
                val mark = i % 2 == 0
                exactUs += t
                val target = (exactUs / TICK_US).roundToLong()
                var d = target - emittedTicks
                if (d <= 0) continue
                emittedTicks = target
                while (d > 0) {
                    val b = minOf(d, 0x7F).toInt()
                    d -= b
                    out.write(if (mark) b or 0x80 else b)
                }
            }
            return out.toByteArray()
        }

        fun fromTiqiaa(data: ByteArray): IntArray {
            val codes = ArrayList<Int>(data.size)
            var prev = -1
            for (x in data) {
                val v = x.toInt() and 0xFF
                val lvl = v and 0x80
                val d = (v and 0x7F) * TICK_US
                if (codes.isEmpty() && lvl == 0) continue // drop leading space
                if (lvl != prev) codes.add(d) else codes[codes.size - 1] += d
                prev = lvl
            }
            return codes.toIntArray()
        }
    }
}
