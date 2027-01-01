package nz.irforge

import nz.irforge.data.CanonMatcher
import nz.irforge.data.IrDb
import nz.irforge.ir.*
import nz.irforge.usb.Tiqiaa
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

class CoreTest {
    private fun bits(t: IntArray, start: Int, n: Int, thr: Int): Long { var v = 0L; for (i in 0 until n) if (t[start + 1 + 2 * i] > thr) v = v or (1L shl i); return v }

    @Test fun nec() {
        val w = Encoder.render(Signal.Parsed(Proto.NEC, 0x04, 0x08), Encoder.Opts(1, 0))
        assertEquals(9000, w.timings[0]); assertEquals(4500, w.timings[1])
        assertEquals(0xF708FB04L, bits(w.timings, 2, 32, 1100))
        assertEquals(67, w.timings.size)
        assertEquals(Signal.Parsed(Proto.NEC, 4, 8), Encoder.tryDecode(w.timings))
    }
    @Test fun necRepeat() {
        val w = Encoder.render(Signal.Parsed(Proto.NEC, 0x04, 0x08), Encoder.Opts(1, 2))
        assertEquals(67 + 1 + 3 + 1 + 3, w.timings.size)
        assertTrue(w.timings.size % 2 == 1)
    }
    @Test fun kaseikyoPanasonic() {
        val w = Encoder.render(Signal.Parsed(Proto.Kaseikyo, 0x00200280, 0x3D0), Encoder.Opts())
        val by = (0 until 6).map { b -> bits(w.timings, 2 + b * 16, 8, 800) }
        assertEquals(listOf(0x02L, 0x20, 0x80, 0x00, 0x3D, 0xBD), by)
    }
    @Test fun sircFrames() {
        val w = Encoder.render(Signal.Parsed(Proto.SIRC, 1, 0x15), Encoder.Opts(1))
        assertEquals(3 * 25 + 2, w.timings.size) // 3 frames of 1+12*2 edges + 2 gaps
    }
    @Test fun rc5Odd() {
        for (p in listOf(Proto.RC5, Proto.RC5X, Proto.RC6)) {
            val w = Encoder.render(Signal.Parsed(p, 5, 0x35), Encoder.Opts(2))
            assertTrue(w.timings.size % 2 == 1); assertTrue(w.timings.all { it > 0 })
        }
    }
    @Test fun allProtosValid() {
        for (p in Proto.entries) for (f in 1..3) {
            val w = Encoder.render(Signal.Parsed(p, 0x1234567, 0x89AB), Encoder.Opts(f, 1))
            assertTrue("$p", w.timings.size % 2 == 1 && w.timings.all { it > 0 })
        }
    }
    @Test fun tiqiaaRoundTrip() {
        val t = intArrayOf(9000, 4500, 560, 1690, 560, 560, 560, 40000, 560)
        val back = Tiqiaa.fromTiqiaa(Tiqiaa.toTiqiaa(t))
        assertEquals(t.size, back.size)
        for (i in t.indices) assertTrue("$i ${t[i]} ${back[i]}", kotlin.math.abs(t[i] - back[i]) <= 16)
        // error accumulation: total drift bounded
        assertTrue(kotlin.math.abs(t.sum() - back.sum()) <= 16)
    }
    @Test fun irFileRoundTrip() {
        val e = listOf(IrFile.Entry("Power", Signal.Parsed(Proto.NECext, 0xBF40, 0xED12)), IrFile.Entry("Raw", Signal.Raw(38000, .33f, intArrayOf(100, 200, 300))))
        val back = IrFile.parse(IrFile.write("x", mapOf("category" to "TVs"), e))
        assertEquals(e[0], back[0]); assertEquals(e[1].signal, back[1].signal)
    }
    @Test fun canonParity() {
        val f = File("src/test/resources_names.tsv")
        var bad = 0; val ex = ArrayList<String>()
        f.forEachLine { l -> val (n, c) = l.split('\t'); val k = CanonMatcher.of(n).name; if (k != c) { bad++; if (ex.size < 20) ex.add("$n py=$c kt=$k") } }
        assertEquals(ex.joinToString("\n"), 0, bad)
    }
    @Test fun dbLoadsAndAllSignalsEncode() {
        val bytes = File("src/main/assets/irdb.bin").readBytes()
        val d = IrDb.fromBuffer(ByteBuffer.wrap(bytes))
        assertTrue(d.remotes.size > 8000)
        var tooLong = 0; var empty = 0
        for (i in 0 until d.totalButtons) {
            val w = Encoder.render(d.signal(i), Encoder.Opts(1, 0))
            if (w.timings.isEmpty()) { empty++; continue }
            assertTrue(w.timings.size % 2 == 1 && w.timings.all { it > 0 })
            if (Tiqiaa.toTiqiaa(w.timings).size > Tiqiaa.MAX_TICK_BYTES) tooLong++
        }
        println("buttons=${d.totalButtons} tooLongForOnePacket=$tooLong empty=$empty")
    }
}

class SigKeyTest {
    @Test fun sameCodeDifferentEncodingIsOneKey() {
        val nec = nz.irforge.ui.SigKey.of(Signal.Parsed(Proto.NEC, 4, 8))
        val ext = nz.irforge.ui.SigKey.of(Signal.Parsed(Proto.NECext, 0xFB04, 0xF708))
        val raw = nz.irforge.ui.SigKey.of(Signal.Raw(38000, .33f, Encoder.render(Signal.Parsed(Proto.NEC, 4, 8), Encoder.Opts()).timings))
        assertEquals(nec, ext); assertEquals(nec, raw)
        assertNotEquals(nec, nz.irforge.ui.SigKey.of(Signal.Parsed(Proto.NEC, 4, 9)))
    }
}
