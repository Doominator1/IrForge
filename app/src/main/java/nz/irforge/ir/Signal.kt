package nz.irforge.ir

/** Protocol order MUST match tools/build_db.py PROTOS. */
enum class Proto(val label: String, val carrier: Int, val minFrames: Int) {
    NEC("NEC", 38000, 1), NECext("NECext", 38000, 1), NEC42("NEC42", 38000, 1), NEC42ext("NEC42ext", 38000, 1),
    Samsung32("Samsung32", 38000, 1), RC5("RC5", 36000, 1), RC5X("RC5X", 36000, 1), RC6("RC6", 36000, 1),
    SIRC("SIRC", 40000, 3), SIRC15("SIRC15", 40000, 3), SIRC20("SIRC20", 40000, 3),
    Kaseikyo("Kaseikyo", 37000, 1), RCA("RCA", 56000, 1), Pioneer("Pioneer", 40000, 1);

    companion object {
        fun byName(n: String): Proto? = entries.firstOrNull { it.label.equals(n.trim(), true) }
    }
}

sealed class Signal {
    data class Parsed(val proto: Proto, val address: Long, val command: Long) : Signal()
    class Raw(val frequency: Int, val duty: Float, val timings: IntArray) : Signal() {
        override fun equals(other: Any?) = other is Raw && other.frequency == frequency && other.timings.contentEquals(timings)
        override fun hashCode() = 31 * frequency + timings.contentHashCode()
    }

    fun describe(): String = when (this) {
        is Parsed -> "${proto.label}  A:${hex4(address)}  C:${hex4(command)}"
        is Raw -> "RAW ${timings.size} edges @ ${frequency / 1000.0}kHz, ${timings.sum() / 1000}ms"
    }

    companion object {
        fun hex4(v: Long): String = (0 until 4).joinToString(" ") { "%02X".format((v shr (it * 8)) and 0xFF) }
    }
}

/** Fully rendered waveform: alternating mark/space durations in µs starting with mark. */
class Waveform(val carrier: Int, val timings: IntArray) {
    val durationUs: Long get() = timings.fold(0L) { a, b -> a + b }
}
