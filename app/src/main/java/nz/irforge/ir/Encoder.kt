package nz.irforge.ir

/**
 * Encodes Flipper-style parsed signals into raw timings. Address/command semantics match the
 * Flipper Zero firmware (address/command are little-endian 32-bit values from the .ir file).
 */
object Encoder {

    class Opts(val frames: Int = 1, val necRepeats: Int = 0)

    fun render(sig: Signal, o: Opts): Waveform = when (sig) {
        is Signal.Raw -> Waveform(if (sig.frequency in 10000..500000) sig.frequency else 38000, sanitize(sig.timings))
        is Signal.Parsed -> renderParsed(sig, o)
    }

    private fun sanitize(t: IntArray): IntArray {
        // merge zero/negative entries, ensure odd length (end on mark)
        val out = ArrayList<Int>(t.size)
        for (v0 in t) {
            val v = kotlin.math.abs(v0)
            if (v == 0) continue
            out.add(v)
        }
        if (out.size % 2 == 0 && out.isNotEmpty()) out.removeAt(out.size - 1)
        return out.toIntArray()
    }

    private class B {
        val l = ArrayList<Int>(160)
        fun space(us: Int) { if (l.isEmpty()) return; if (l.size % 2 == 1) l.add(us) else l[l.size - 1] += us }
        fun markMerge(us: Int) { if (l.size % 2 == 0) l.add(us) else l[l.size - 1] += us }
        fun pulseDistance(bits: Long, n: Int, mark: Int, zero: Int, one: Int, lsbFirst: Boolean) {
            for (i in 0 until n) {
                val bit = if (lsbFirst) (bits shr i) and 1L else (bits shr (n - 1 - i)) and 1L
                markMerge(mark); space(if (bit == 1L) one else zero)
            }
        }
        fun total(from: Int = 0): Int { var s = 0; for (i in from until l.size) s += l[i]; return s }
    }

    private fun frameLoop(o: Opts, minFrames: Int, period: Int, minGap: Int, frame: (B) -> Unit, repeat: ((B) -> Unit)?): B {
        val b = B()
        val frames = maxOf(o.frames, minFrames)
        repeat(frames) { idx ->
            val start = b.l.size
            frame(b)
            gap(b, start, period, minGap)
            if (repeat != null && idx == frames - 1) {
                repeat(o.necRepeats) { val s = b.l.size; repeat(b); gap(b, s, period, minGap) }
            }
        }
        return b
    }

    private fun gap(b: B, start: Int, period: Int, minGap: Int) {
        val used = b.total(start)
        b.space(maxOf(minGap, period - used))
    }

    private fun finish(b: B, carrier: Int): Waveform {
        val l = b.l
        if (l.size % 2 == 0 && l.isNotEmpty()) l.removeAt(l.size - 1) // drop trailing gap
        return Waveform(carrier, l.toIntArray())
    }

    private fun inv(v: Long, bits: Int) = v.inv() and ((1L shl bits) - 1)

    private fun renderParsed(s: Signal.Parsed, o: Opts): Waveform {
        val a = s.address and 0xFFFFFFFFL
        val c = s.command and 0xFFFFFFFFL
        return when (s.proto) {
            Proto.NEC, Proto.NECext, Proto.Pioneer -> {
                val pioneer = s.proto == Proto.Pioneer
                val addr = if (s.proto == Proto.NECext || a > 0xFF) a and 0xFFFF else (a and 0xFF) or (inv(a and 0xFF, 8) shl 8)
                val cmd = if (s.proto == Proto.NECext || c > 0xFF) c and 0xFFFF else (c and 0xFF) or (inv(c and 0xFF, 8) shl 8)
                val data = addr or (cmd shl 16)
                val hdrM = if (pioneer) 8500 else 9000; val hdrS = if (pioneer) 4250 else 4500
                val bm = if (pioneer) 500 else 560; val zero = if (pioneer) 500 else 560; val one = if (pioneer) 1500 else 1690
                val b = frameLoop(o, s.proto.minFrames, if (pioneer) 26000 else 108000, 10000, { b ->
                    b.markMerge(hdrM); b.space(hdrS); b.pulseDistance(data, 32, bm, zero, one, true); b.markMerge(bm)
                }, if (pioneer) null else { b -> b.markMerge(9000); b.space(2250); b.markMerge(560) })
                finish(b, s.proto.carrier)
            }
            Proto.NEC42, Proto.NEC42ext -> {
                val ext = s.proto == Proto.NEC42ext
                val addr = if (ext) a and 0x3FFFFFF else (a and 0x1FFF) or (inv(a and 0x1FFF, 13) shl 13)
                val cmd = if (ext) c and 0xFFFF else (c and 0xFF) or (inv(c and 0xFF, 8) shl 8)
                val b = frameLoop(o, 1, 108000, 10000, { b ->
                    b.markMerge(9000); b.space(4500)
                    b.pulseDistance(addr, 26, 560, 560, 1690, true)
                    b.pulseDistance(cmd, 16, 560, 560, 1690, true)
                    b.markMerge(560)
                }, { b -> b.markMerge(9000); b.space(2250); b.markMerge(560) })
                finish(b, 38000)
            }
            Proto.Samsung32 -> {
                val ad = a and 0xFF; val cm = c and 0xFF
                val data = ad or (ad shl 8) or (cm shl 16) or (inv(cm, 8) shl 24)
                val b = frameLoop(o, 1, 108000, 10000, { b ->
                    b.markMerge(4500); b.space(4500); b.pulseDistance(data, 32, 550, 550, 1650, true); b.markMerge(550)
                }, null)
                finish(b, 38000)
            }
            Proto.RC5, Proto.RC5X -> {
                val x = s.proto == Proto.RC5X
                val cmd = c and if (x) 0x7F else 0x3F
                val field = if (x) (if ((cmd and 0x40) != 0L) 0 else 1) else 1
                val bits = (1L shl 13) or (field.toLong() shl 12) or (0L shl 11) or ((a and 0x1F) shl 6) or (cmd and 0x3F)
                val b = frameLoop(o, 1, 114000, 20000, { b -> manchesterRc5(b, bits, 14) }, null)
                finish(b, 36000)
            }
            Proto.RC6 -> {
                val b = frameLoop(o, 1, 107000, 20000, { b -> rc6(b, a and 0xFF, c and 0xFF) }, null)
                finish(b, 36000)
            }
            Proto.SIRC, Proto.SIRC15, Proto.SIRC20 -> {
                val abits = when (s.proto) { Proto.SIRC -> 5; Proto.SIRC15 -> 8; else -> 13 }
                val data = (c and 0x7F) or ((a and ((1L shl abits) - 1)) shl 7)
                val n = 7 + abits
                val b = frameLoop(o, 3, 45000, 10000, { b ->
                    b.markMerge(2400)
                    for (i in 0 until n) { b.space(600); b.markMerge(if (((data shr i) and 1L) == 1L) 1200 else 600) }
                }, null)
                finish(b, 40000)
            }
            Proto.Kaseikyo -> {
                val id = ((a shr 24) and 3)
                val vendor = (a shr 8) and 0xFFFF
                val g1 = (a shr 4) and 0xF; val g2 = a and 0xF
                val d = c and 0x3FF
                var vp = vendor xor (vendor shr 8); vp = (vp xor (vp shr 4)) and 0xF
                val by = LongArray(6)
                by[0] = vendor and 0xFF; by[1] = (vendor shr 8) and 0xFF
                by[2] = vp or (g1 shl 4); by[3] = g2 or ((d and 0xF) shl 4)
                by[4] = (id shl 6) or ((d shr 4) and 0x3F); by[5] = by[2] xor by[3] xor by[4]
                val b = frameLoop(o, 1, 130000, 20000, { b ->
                    b.markMerge(3456); b.space(1728)
                    for (x in by) b.pulseDistance(x, 8, 432, 432, 1296, true)
                    b.markMerge(432)
                }, null)
                finish(b, 37000)
            }
            Proto.RCA -> {
                val ad = a and 0xF; val cm = c and 0xFF
                val data = (ad shl 20) or (cm shl 12) or (inv(ad, 4) shl 8) or inv(cm, 8)
                val b = frameLoop(o, 1, 64000, 8000, { b ->
                    b.markMerge(4000); b.space(4000); b.pulseDistance(data, 24, 500, 1000, 2000, false); b.markMerge(500)
                }, null)
                finish(b, 56000)
            }
        }
    }

    // RC5: '1' = space->mark, '0' = mark->space, 889µs half-bits
    private fun manchesterRc5(b: B, bits: Long, n: Int) {
        val t = 889
        for (i in n - 1 downTo 0) {
            if (((bits shr i) and 1L) == 1L) { b.space(t); b.markMerge(t) } else { b.markMerge(t); b.space(t) }
        }
    }

    private fun rc6(b: B, addr: Long, cmd: Long) {
        val t = 444
        b.markMerge(2666); b.space(889)
        fun bit(v: Int, w: Int) { if (v == 1) { b.markMerge(w); b.space(w) } else { b.space(w); b.markMerge(w) } }
        bit(1, t); bit(0, t); bit(0, t); bit(0, t) // start + mode 000
        bit(0, 2 * t) // toggle
        for (i in 7 downTo 0) bit(((addr shr i) and 1L).toInt(), t)
        for (i in 7 downTo 0) bit(((cmd shr i) and 1L).toInt(), t)
    }

    /** Best-effort decode of captured raw into NEC/NECext/Samsung32 for display & compact storage. */
    fun tryDecode(t: IntArray): Signal.Parsed? {
        fun near(v: Int, ref: Int) = v in (ref * 0.7).toInt()..(ref * 1.3).toInt()
        if (t.size < 67) return null
        val samsung = near(t[0], 4500) && near(t[1], 4500)
        val nec = near(t[0], 9000) && near(t[1], 4500)
        if (!samsung && !nec) return null
        var data = 0L
        for (i in 0 until 32) {
            val sp = t[3 + i * 2]
            data = data or ((if (sp > 1100) 1L else 0L) shl i)
        }
        val b0 = data and 0xFF; val b1 = (data shr 8) and 0xFF; val b2 = (data shr 16) and 0xFF; val b3 = (data shr 24) and 0xFF
        if (samsung) return if (b0 == b1 && (b2 xor b3) == 0xFFL) Signal.Parsed(Proto.Samsung32, b0, b2) else null
        return if ((b0 xor b1) == 0xFFL && (b2 xor b3) == 0xFFL) Signal.Parsed(Proto.NEC, b0, b2)
        else Signal.Parsed(Proto.NECext, data and 0xFFFF, (data shr 16) and 0xFFFF)
    }
}
