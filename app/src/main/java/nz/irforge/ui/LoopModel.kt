package nz.irforge.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nz.irforge.App
import nz.irforge.data.Btn
import nz.irforge.data.Canon
import nz.irforge.data.Engine
import nz.irforge.data.toBtn
import org.json.JSONArray
import org.json.JSONObject

data class LoopConfig(
    val scope: String = "folder",          // folder | cats | custom | favs
    val folder: String = "TVs",            // IRDB path prefix ("" = whole DB)
    val cats: Set<String> = emptySet(),    // empty = all categories
    val includeConverted: Boolean = true,
    val brandFilter: String = "",
    val canons: Set<String> = setOf(Canon.POWER.name, Canon.POWER_ON.name, Canon.POWER_OFF.name),  // empty = every button
    val nameRegex: String = "",
    val order: String = "seq",             // seq | shuffle | bytype | bybrand
    val dedupe: Boolean = true,
    val delayMs: Int = RECOMMENDED_GAP_MS,
    val repeatsEach: Int = 1,
    val passes: Int = 1,                   // 0 = infinite
    /** Per remote: if it has a discrete Power Off, don't also send its Power toggle (stops on→off→on flip-flops). */
    val smartPower: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("scope", scope); put("folder", folder); put("cats", JSONArray(cats.toList())); put("conv", includeConverted)
        put("brand", brandFilter); put("canons", JSONArray(canons.toList())); put("rx", nameRegex); put("order", order)
        put("dedupe", dedupe); put("delay", delayMs); put("rep", repeatsEach); put("passes", passes); put("smart", smartPower)
    }

    val scopeLabel: String get() = when (scope) {
        "folder" -> if (folder.isEmpty()) "the whole IRDB" else folder.replace('_', ' ').replace("/", " › ")
        "cats" -> if (cats.isEmpty()) "all categories" else cats.joinToString(", ")
        "custom" -> "My remotes"
        else -> "Favourites"
    }
    val buttonsLabel: String get() = if (canons.isEmpty()) "every button" else canons.mapNotNull { n ->
        Canon.entries.firstOrNull { it.name == n }?.let(::canonName) }.joinToString(" + ")

    companion object {
        fun from(j: JSONObject?): LoopConfig {
            if (j == null) return LoopConfig()
            fun set(k: String): Set<String> = j.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
            val d = LoopConfig()
            val scope = j.optString("scope", when (j.optString("source", "")) { "custom" -> "custom"; "favs" -> "favs"; "db" -> "cats"; else -> d.scope })
            return LoopConfig(scope, j.optString("folder", d.folder), set("cats"), j.optBoolean("conv", true), j.optString("brand", ""),
                if (j.has("canons")) set("canons") else d.canons, j.optString("rx", ""), j.optString("order", "seq"),
                j.optBoolean("dedupe", true), j.optInt("delay", RECOMMENDED_GAP_MS).coerceIn(0, 60000), j.optInt("rep", 1).coerceIn(1, 100),
                j.optInt("passes", 1).coerceIn(0, 100000), j.optBoolean("smart", false))
        }
        fun parse(s: String) = try { from(JSONObject(s)) } catch (_: Exception) { LoopConfig() }
    }
}

/** Default gap for automated loops: some receivers miss codes sent closer together. Never enforced. */
const val RECOMMENDED_GAP_MS = 100

/** Expands a config into concrete send items. Pure; call off the main thread. */
fun buildLoop(app: App, c: LoopConfig): List<Engine.LoopItem> {
    val rx = c.nameRegex.takeIf { it.isNotBlank() }?.let { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }
    val canonSet = c.canons.mapNotNull { n -> Canon.entries.firstOrNull { it.name == n } }.toSet()
    val toks = c.brandFilter.lowercase().split(' ', ',').filter { it.isNotBlank() }
    fun btnOk(b: Btn) = (canonSet.isEmpty() || b.canon in canonSet) && (rx == null || rx.containsMatchIn(b.name))
    val out = ArrayList<Engine.LoopItem>()
    val seen = HashSet<Any>()
    fun add(remote: String, b: Btn) { if (btnOk(b) && (!c.dedupe || seen.add(SigKey.of(b.signal)))) out.add(Engine.LoopItem(remote, b)) }
    fun smartSkip(cs: List<Canon>): Boolean = c.smartPower && Canon.POWER_OFF in cs && Canon.POWER_OFF in canonSet
    when (c.scope) {
        "custom" -> app.custom.remotes.toList().forEach { r ->
            if (toks.isEmpty() || toks.any { r.name.lowercase().contains(it) }) {
                val bs = r.buttons.map { it.toBtn() }; val skipToggle = smartSkip(bs.map { it.canon })
                bs.forEach { if (!(skipToggle && it.canon == Canon.POWER)) add(r.name, it) }
            }
        }
        "favs" -> app.settings.list(app.settings.favorites).forEach { k -> app.resolve(k)?.let { v ->
            val skipToggle = smartSkip(v.buttons.map { it.canon })
            v.buttons.forEach { if (!(skipToggle && it.canon == Canon.POWER)) add(v.title, it) } } }
        else -> {
            val d = app.db.value ?: return emptyList()
            val folder = c.scope == "folder"
            val prefix = if (folder && c.folder.isNotEmpty()) c.folder.trimEnd('/') + "/" else ""
            val catIdx = if (folder) emptySet() else c.cats.mapNotNull { n -> d.categories.indexOf(n).takeIf { it >= 0 } }.toSet()
            for (r in d.remotes) {
                if (prefix.isNotEmpty() && !r.path.startsWith(prefix)) continue
                if (!folder) {
                    if (catIdx.isNotEmpty() && r.category !in catIdx) continue
                    if (!c.includeConverted && r.converted) continue
                }
                if (toks.isNotEmpty() && toks.none { r.search.contains(it) }) continue
                val label = "${r.brand} ${r.name}"
                val skipToggle = c.smartPower && Canon.POWER_OFF in canonSet &&
                    (0 until r.buttonCount).any { d.buttonCanon(r.firstButton + it) == Canon.POWER_OFF }
                for (k in 0 until r.buttonCount) {
                    val i = r.firstButton + k
                    val cn = d.buttonCanon(i)
                    if (canonSet.isNotEmpty() && cn !in canonSet) continue
                    if (skipToggle && cn == Canon.POWER) continue
                    val off = d.signalOffset(i)
                    if (c.dedupe && off in seen) continue   // byte-identical (fast path)
                    val nm = d.buttonName(i)
                    if (rx != null && !rx.containsMatchIn(nm)) continue
                    if (c.dedupe) {
                        seen.add(off)
                        if (!seen.add(SigKey.of(d.signal(i)))) continue  // same code, different encoding
                    }
                    out.add(Engine.LoopItem(label, Btn(nm, cn, off) { d.signal(i) }))
                }
            }
        }
    }
    if (c.smartPower && c.order != "shuffle") out.sortBy { if (it.btn.canon == Canon.POWER_OFF) 0 else 1 } // stable
    when (c.order) {
        "shuffle" -> out.shuffle()
        "bytype" -> out.sortBy { it.btn.canon.ordinal }   // stable: keeps DB order within a type
        "bybrand" -> out.sortBy { it.remote.lowercase() }
    }
    return out
}

/** Semantic identity of a code: NEC/NECext/raw-NEC (and Samsung) that emit the same bits compare equal. */
object SigKey {
    fun of(s: nz.irforge.ir.Signal): Any {
        val p: nz.irforge.ir.Signal.Parsed = when (s) {
            is nz.irforge.ir.Signal.Parsed -> s
            is nz.irforge.ir.Signal.Raw -> nz.irforge.ir.Encoder.tryDecode(s.timings) ?: return s
        }
        return when (p.proto) {
            nz.irforge.ir.Proto.NEC, nz.irforge.ir.Proto.NECext -> {
                val a = p.address; val c = p.command
                val addr = if (p.proto == nz.irforge.ir.Proto.NECext || a > 0xFF) a and 0xFFFF else (a and 0xFF) or ((a.inv() and 0xFF) shl 8)
                val cmd = if (p.proto == nz.irforge.ir.Proto.NECext || c > 0xFF) c and 0xFFFF else (c and 0xFF) or ((c.inv() and 0xFF) shl 8)
                "nec:" + (addr or (cmd shl 16))
            }
            else -> p
        }
    }
}

fun startLoop(app: App, c: LoopConfig, label: String) {
    app.engine.scope.launch {
        val items = withContext(Dispatchers.Default) { buildLoop(app, c) }
        app.engine.runLoop(items, c.delayMs, c.repeatsEach, c.passes, label)
    }
}

/** Rough time estimate (USB round trip ≈ signal + ~25 ms). */
fun etaLabel(codes: Int, c: LoopConfig): String {
    if (c.passes == 0) return "runs until stopped"
    val perCode = c.repeatsEach * 0.14 + c.delayMs / 1000.0
    val s = (codes * perCode * c.passes).toLong()
    return "≈ " + if (s >= 3600) "%dh %02dm".format(s / 3600, s / 60 % 60) else if (s >= 60) "%dm %02ds".format(s / 60, s % 60) else "${s}s"
}
