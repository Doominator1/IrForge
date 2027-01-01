package nz.irforge.data

import android.content.Context
import nz.irforge.ir.Proto
import nz.irforge.ir.Signal
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** Canonical button actions. Order MUST match tools/build_db.py CANON. */
enum class Canon(val label: String) {
    OTHER("Other"), POWER("Power"), POWER_ON("Power On"), POWER_OFF("Power Off"), VOL_UP("Vol +"), VOL_DOWN("Vol −"),
    MUTE("Mute"), CH_UP("Ch +"), CH_DOWN("Ch −"), UP("Up"), DOWN("Down"), LEFT("Left"), RIGHT("Right"), OK("OK"),
    MENU("Menu"), BACK("Back"), HOME("Home"), INPUT("Input"), PLAY("Play"), PAUSE("Pause"), STOP("Stop"), NEXT("Next"),
    PREV("Prev"), FFWD("FFwd"), REWIND("Rew"), RECORD("Rec"), INFO("Info"), GUIDE("Guide"), EJECT("Eject"),
    TEMP_UP("Temp +"), TEMP_DOWN("Temp −"), MODE("Mode"), FAN_SPEED("Fan"), SWING("Swing"), TIMER("Timer"),
    BRIGHT_UP("Bright +"), BRIGHT_DOWN("Bright −"),
    D0("0"), D1("1"), D2("2"), D3("3"), D4("4"), D5("5"), D6("6"), D7("7"), D8("8"), D9("9"),
    PLAY_PAUSE("Play/Pause"), SUBTITLE("Subs"), SETTINGS("Settings"),
    RED("Red"), GREEN("Green"), YELLOW("Yellow"), BLUE("Blue"), REPEAT("Repeat"), TEXT("Text"), ZOOM("Zoom");

    companion object { val all = entries.toTypedArray() }
}

class DbRemote(
    val index: Int, val name: String, val brand: String, val category: Int, val converted: Boolean,
    val path: String, val firstButton: Int, val buttonCount: Int,
) {
    val key get() = "db:$path"
    val search: String = "$brand $name $path".lowercase()
}

/** Memory-mapped, zero-copy reader for the compiled Flipper-IRDB asset. */
class IrDb private constructor(buf: ByteBuffer) {
    val categories: List<String>
    val categoryCounts: IntArray
    val remotes: List<DbRemote>
    private val strings: Array<String>
    private val btnName: IntArray
    private val btnCanon: ByteArray
    private val btnOff: IntArray
    private val blob: ByteBuffer
    private val byPath: HashMap<String, DbRemote>

    init {
        val b = buf.order(ByteOrder.LITTLE_ENDIAN)
        require(b.int == 0x42445154) { "bad magic" } // 'TQDB'
        b.int
        val ns = b.int
        val tmp = ByteArray(65536)
        strings = Array(ns) {
            val len = b.short.toInt() and 0xFFFF
            b.get(tmp, 0, len); String(tmp, 0, len, Charsets.UTF_8)
        }
        val nc = b.int
        val cats = ArrayList<String>(nc); categoryCounts = IntArray(nc)
        for (i in 0 until nc) { cats.add(strings[b.int]); categoryCounts[i] = b.int }
        categories = cats
        val nr = b.int
        val rl = ArrayList<DbRemote>(nr)
        for (i in 0 until nr) {
            val name = strings[b.int]; val brand = strings[b.int]
            val cat = b.short.toInt() and 0xFFFF; val src = b.get().toInt()
            val path = strings[b.int]; val first = b.int; val cnt = b.short.toInt() and 0xFFFF
            rl.add(DbRemote(i, name, brand, cat, src == 1, path, first, cnt))
        }
        remotes = rl
        val nb = b.int
        btnName = IntArray(nb); btnCanon = ByteArray(nb); btnOff = IntArray(nb)
        for (i in 0 until nb) { btnName[i] = b.int; btnCanon[i] = b.get(); btnOff[i] = b.int }
        val bl = b.int
        blob = b.slice().order(ByteOrder.LITTLE_ENDIAN)
        require(blob.remaining() >= bl)
        byPath = HashMap<String, DbRemote>(nr * 2).also { m -> rl.forEach { m[it.path] = it } }
    }

    val totalButtons get() = btnName.size
    fun byKey(key: String): DbRemote? = if (key.startsWith("db:")) byPath[key.substring(3)] else null
    fun buttonName(i: Int) = strings[btnName[i]]
    fun buttonCanon(i: Int): Canon = Canon.all.getOrElse(btnCanon[i].toInt() and 0xFF) { Canon.OTHER }
    fun signalOffset(i: Int) = btnOff[i]

    fun signal(i: Int): Signal {
        val bb = blob.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        bb.position(btnOff[i])
        return if (bb.get().toInt() == 0) {
            val p = Proto.entries[bb.get().toInt() and 0xFF]
            Signal.Parsed(p, bb.int.toLong() and 0xFFFFFFFFL, bb.int.toLong() and 0xFFFFFFFFL)
        } else {
            fun v(): Int { var r = 0; var s = 0; while (true) { val x = bb.get().toInt() and 0xFF; r = r or ((x and 0x7F) shl s); if (x < 0x80) return r; s += 7 } }
            val f = v(); val d = v() / 1000f; val n = v()
            Signal.Raw(f, d, IntArray(n) { v() })
        }
    }

    companion object {
        fun fromBuffer(b: ByteBuffer) = IrDb(b)
        @Volatile private var inst: IrDb? = null
        fun get(ctx: Context): IrDb = inst ?: synchronized(this) {
            inst ?: run {
                val buf: ByteBuffer = try {
                    val afd = ctx.assets.openFd("irdb.bin")   // zero-copy mmap (asset stored uncompressed)
                    FileInputStream(afd.fileDescriptor).channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.length)
                } catch (_: Exception) {
                    ByteBuffer.wrap(ctx.assets.open("irdb.bin").use { it.readBytes() }) // fallback if compressed
                }
                IrDb(buf).also { inst = it }
            }
        }
    }
}
