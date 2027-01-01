package nz.irforge.ir

/** Reader/writer for Flipper Zero ".ir" files (import/export compatible). */
object IrFile {
    data class Entry(val name: String, val signal: Signal)

    fun parse(text: String): List<Entry> {
        val out = ArrayList<Entry>()
        val cur = HashMap<String, String>()
        fun flush() {
            val name = cur["name"]; val type = cur["type"]?.lowercase()
            if (name != null && type != null) {
                val sig: Signal? = try {
                    if (type == "parsed") {
                        Proto.byName(cur["protocol"] ?: "")?.let { Signal.Parsed(it, hex(cur["address"]), hex(cur["command"])) }
                    } else if (type == "raw") {
                        val t = (cur["data"] ?: "").split(Regex("\\s+")).filter { it.isNotBlank() }
                            .map { kotlin.math.abs(it.toDouble().toInt()) }.toIntArray()
                        if (t.size >= 2) Signal.Raw(cur["frequency"]?.toDoubleOrNull()?.toInt() ?: 38000,
                            cur["duty_cycle"]?.toFloatOrNull() ?: 0.33f, t) else null
                    } else null
                } catch (_: Exception) { null }
                if (sig != null) out.add(Entry(name.ifBlank { "Unnamed" }, sig))
            }
            cur.clear()
        }
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("#")) { flush(); continue }
            val i = line.indexOf(':'); if (i <= 0) continue
            val k = line.substring(0, i).trim().lowercase(); val v = line.substring(i + 1).trim()
            if (k == "name" && cur.containsKey("name")) flush()
            cur[k] = v
        }
        flush()
        return out
    }

    /** Header metadata stored in comment lines of our own files ("# irforge-category: X"). */
    fun meta(text: String, key: String): String? =
        text.lineSequence().firstOrNull { it.startsWith("# irforge-$key:") }?.substringAfter(':')?.trim()

    private fun hex(s: String?): Long {
        if (s == null) return 0
        val b = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(4).map { it.toLong(16) and 0xFF }
        var v = 0L
        b.forEachIndexed { i, x -> v = v or (x shl (8 * i)) }
        return v
    }

    fun write(title: String, meta: Map<String, String>, entries: List<Entry>): String = buildString {
        append("Filetype: IR signals file\nVersion: 1\n")
        append("# ").append(title.replace('\n', ' ')).append('\n')
        for ((k, v) in meta) append("# irforge-").append(k).append(": ").append(v.replace('\n', ' ')).append('\n')
        for (e in entries) {
            append("#\nname: ").append(e.name.replace('\n', ' ')).append('\n')
            when (val s = e.signal) {
                is Signal.Parsed -> append("type: parsed\nprotocol: ${s.proto.label}\naddress: ${Signal.hex4(s.address)}\ncommand: ${Signal.hex4(s.command)}\n")
                is Signal.Raw -> append("type: raw\nfrequency: ${s.frequency}\nduty_cycle: ${"%.6f".format(java.util.Locale.US, s.duty)}\ndata: ${s.timings.joinToString(" ")}\n")
            }
        }
    }
}
