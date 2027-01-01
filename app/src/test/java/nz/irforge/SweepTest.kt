package nz.irforge

import nz.irforge.data.Canon
import nz.irforge.data.IrDb
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

class SweepTest {
    @Test fun tvSweepIncludesJvc() {
        val d = IrDb.fromBuffer(ByteBuffer.wrap(File("src/main/assets/irdb.bin").readBytes()))
        val seen = LinkedHashSet<Int>(); var remotes = 0; var withPower = 0
        for (r in d.remotes) if (r.path.startsWith("TVs/")) {
            remotes++; var hp = false
            for (k in 0 until r.buttonCount) { val i = r.firstButton + k
                if (d.buttonCanon(i) == Canon.POWER || d.buttonCanon(i) == Canon.POWER_OFF) { seen.add(d.signalOffset(i)); hp = true } }
            if (hp) withPower++
        }
        val jvc = d.byKey("db:TVs/JVC/JVC_LT-49HW97U.ir")!!
        val jp = (0 until jvc.buttonCount).map { jvc.firstButton + it }.filter { d.buttonCanon(it) == Canon.POWER }
        println("SWEEP tvRemotes=$remotes withPower=$withPower uniqueCodes=${seen.size} jvcPowerIncluded=${jp.all { d.signalOffset(it) in seen }} jvcIndex=${seen.indexOf(d.signalOffset(jp[0]))} jvcSig=${d.signal(jp[0]).describe()}")
        val missing = d.remotes.filter { it.path.startsWith("TVs/") && (0 until it.buttonCount).none { k -> d.buttonCanon(it.firstButton + k).let { c -> c == Canon.POWER || c == Canon.POWER_OFF || c == Canon.POWER_ON } } }
        println("NOPOWER " + missing.take(15).joinToString { it.path + ":" + (0 until it.buttonCount).take(4).joinToString("|") { k -> d.buttonName(it.firstButton + k) } })
    }
}
