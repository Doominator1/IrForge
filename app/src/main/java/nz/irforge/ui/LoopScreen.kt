package nz.irforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import nz.irforge.App
import nz.irforge.data.Canon
import org.json.JSONArray

@Composable
fun LoopScreen(app: App, nav: Nav) {
    var tab by remember { mutableStateOf("codes") }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 12.dp)) {
            Seg(listOf("codes" to "Code loop", "carrier" to "Carrier (no code)"), tab) { tab = it }
        }
        if (tab == "codes") CodeLoop(app) else Column(Modifier.padding(12.dp)) { CarrierCard(app) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodeLoop(app: App) {
    val s = app.settings
    val d = app.db.value ?: return Loading(app)
    val saved = s.loopConfig.state.value
    var cfg by remember { mutableStateOf(LoopConfig.parse(saved)) }
    LaunchedEffect(saved) { if (saved.isNotEmpty() && cfg.toJson().toString() != saved) cfg = LoopConfig.parse(saved) }
    fun upd(c: LoopConfig) { cfg = c; s.loopConfig.set(c.toJson().toString()) }
    var count by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(cfg, d, app.custom.remotes.size) {
        count = null; delay(150)
        count = withContext(Dispatchers.Default) { buildLoop(app, cfg).size }
    }
    var picker by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    val running = app.engine.job.value?.kind == "loop"

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            StepCard(1, "Send from") {
                Seg(listOf("folder" to "IRDB folder", "cats" to "Categories", "custom" to "My remotes", "favs" to "Favourites"), cfg.scope) { upd(cfg.copy(scope = it)) }
                Spacer(Modifier.height(10.dp))
                when (cfg.scope) {
                    "folder" -> ListRow(cfg.scopeLabel, "${app.tree.value?.get(cfg.folder)?.total ?: 0} remotes · tap to change",
                        icon = Icons.Filled.Folder, iconTint = C.warn) { picker = true }
                    "cats" -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(cfg.cats.isEmpty(), { upd(cfg.copy(cats = emptySet())) }, { Text("All") })
                            d.categories.forEachIndexed { i, n ->
                                val on = n in cfg.cats
                                FilterChip(on, { upd(cfg.copy(cats = if (on) cfg.cats - n else cfg.cats + n)) }, { Text("$n · ${d.categoryCounts[i]}", fontSize = 12.sp) })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(cfg.includeConverted, { upd(cfg.copy(includeConverted = it)) }); Text("Include converted files", fontSize = 14.sp)
                        }
                    }
                    "custom" -> Text("${app.custom.remotes.size} of your remotes", color = C.dim)
                    else -> Text("${s.list(s.favorites).size} favourite remotes", color = C.dim)
                }
                if (cfg.scope != "favs") OutlinedTextField(cfg.brandFilter, { upd(cfg.copy(brandFilter = it)) }, Modifier.fillMaxWidth().padding(top = 6.dp),
                    singleLine = true, label = { Text("Only brands/models containing… (optional)") })
            }
            StepCard(2, "Buttons to send") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(cfg.canons.isEmpty(), { upd(cfg.copy(canons = emptySet())) }, { Text("Every button") })
                    FilterChip(cfg.canons == setOf(Canon.POWER.name, Canon.POWER_ON.name, Canon.POWER_OFF.name),
                        { upd(cfg.copy(canons = setOf(Canon.POWER.name, Canon.POWER_ON.name, Canon.POWER_OFF.name))) }, { Text("Power sweep") })
                }
                CANON_GROUPS.forEach { (g, cs) ->
                    Text(g, color = C.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        cs.forEach { c ->
                            val on = c.name in cfg.canons
                            FilterChip(on, { upd(cfg.copy(canons = if (on) cfg.canons - c.name else cfg.canons + c.name)) }, { Text(canonName(c), fontSize = 12.sp) },
                                leadingIcon = canonIcon(c)?.let { ic -> { Icon(ic, null, Modifier.size(16.dp)) } })
                        }
                    }
                }
                Text("Names like Power / POWER / PWR / On_Off all count as Power.", color = C.dim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
            }
            StepCard(3, "How to send") {
                Text("Order", color = C.dim, fontSize = 12.sp)
                Seg(listOf("seq" to "As listed", "bytype" to "By button", "bybrand" to "By brand", "shuffle" to "Shuffle"), cfg.order) { upd(cfg.copy(order = it)) }
                Spacer(Modifier.height(10.dp))
                Text("Gap between codes · ${cfg.delayMs} ms" + if (cfg.delayMs == RECOMMENDED_GAP_MS) " (recommended)" else "", maxLines = 1, color = if (cfg.delayMs < RECOMMENDED_GAP_MS) C.warn else C.dim, fontSize = 12.sp)
                StepSlider(cfg.delayMs.coerceAtMost(2000), { upd(cfg.copy(delayMs = it)) }, 0..2000, 10)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Sends per code", Modifier.weight(1f))
                    StepperInline(cfg.repeatsEach, 1..20) { upd(cfg.copy(repeatsEach = it)) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Passes", Modifier.weight(1f))
                    FilterChip(cfg.passes == 0, { upd(cfg.copy(passes = if (cfg.passes == 0) 1 else 0)) }, { Text("∞ Forever") })
                    if (cfg.passes != 0) StepperInline(cfg.passes, 1..1000) { upd(cfg.copy(passes = it)) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Skip duplicate codes", Modifier.weight(1f)); Switch(cfg.dedupe, { upd(cfg.copy(dedupe = it)) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Smart power")
                        Text("Off codes first; skip a remote's Power toggle when it has a real Off", color = C.dim, fontSize = 11.sp)
                    }
                    Switch(cfg.smartPower, { upd(cfg.copy(smartPower = it)) })
                }
                TextButton({ advanced = !advanced }) { Text(if (advanced) "Hide advanced" else "Advanced…") }
                if (advanced) OutlinedTextField(cfg.nameRegex, { upd(cfg.copy(nameRegex = it)) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Raw button-name regex, e.g. ^(netflix|youtube)$") },
                    isError = cfg.nameRegex.isNotBlank() && runCatching { Regex(cfg.nameRegex) }.isFailure)
            }
            Presets(app, cfg) { upd(it) }
            Spacer(Modifier.height(12.dp))
        }
        // Summary + start, always visible
        Column(Modifier.fillMaxWidth().background(C.surface).padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text("Send ${cfg.buttonsLabel} from ${cfg.scopeLabel}", fontSize = 13.sp, maxLines = 2)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(count?.let { "$it codes · ${etaLabel(it, cfg)}" } ?: "counting…", Modifier.weight(1f),
                    fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = if (count == 0) C.warn else C.ok)
                if (running) OutlinedButton({ app.engine.stopJob() }, Modifier.widthIn(min = 110.dp)) { Text("Stop") }
                else Button({ startLoop(app, cfg, "Loop") }, Modifier.widthIn(min = 110.dp), enabled = (count ?: 0) > 0) {
                    Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Start")
                }
            }
        }
    }
    if (picker) FolderPicker(app, cfg.folder, { picker = false }) { upd(cfg.copy(folder = it)); picker = false }
}

@Composable
private fun Presets(app: App, cfg: LoopConfig, load: (LoopConfig) -> Unit) {
    val s = app.settings
    var name by remember { mutableStateOf("") }
    val presets = remember(s.loopPresets.state.value) {
        try { val a = JSONArray(s.loopPresets.state.value); (0 until a.length()).map { a.getJSONObject(it) } } catch (_: Exception) { emptyList() }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(C.row).padding(14.dp)) {
        Text("Presets", fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(name, { name = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Save current as…") })
            TextButton({
                if (name.isBlank()) return@TextButton
                val l = presets.filter { it.optString("name") != name } + cfg.toJson().put("name", name)
                s.loopPresets.set(JSONArray(l).toString()); name = ""
            }, enabled = name.isNotBlank()) { Text("Save") }
        }
        presets.forEach { p ->
            val n = p.optString("name")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(n, Modifier.weight(1f))
                TextButton({ load(LoopConfig.from(p)) }) { Text("Load") }
                TextButton({ startLoop(app, LoopConfig.from(p), n) }) { Text("Run") }
                IconButton({ s.loopPresets.set(JSONArray(presets.filter { it.optString("name") != n }).toString()) }) { Icon(Icons.Filled.Close, "Delete", tint = C.dim) }
            }
        }
    }
}

@Composable
private fun FolderPicker(app: App, start: String, close: () -> Unit, pick: (String) -> Unit) {
    val tree = app.tree.value ?: return
    var path by remember { mutableStateOf(if (tree.get(start) != null) start else "") }
    val f = tree.get(path) ?: tree.root
    AlertDialog(onDismissRequest = close, title = { Text("Choose folder") }, text = {
        Column {
            Breadcrumbs(path) { path = it }
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                items(f.folders, key = { it.path }) { c ->
                    ListRow(c.display, "${c.total} remotes", icon = Icons.Filled.Folder, iconTint = C.warn) { path = c.path }
                }
                if (f.folders.isEmpty()) item { Text("No subfolders — ${f.files.size} remotes here", color = C.dim, modifier = Modifier.padding(8.dp)) }
            }
        }
    }, confirmButton = { Button({ pick(path) }) { Text("Use ${if (path.isEmpty()) "whole IRDB" else f.display}") } },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}

@Composable
fun StepperInline(v: Int, range: IntRange, on: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton({ on((v - 1).coerceIn(range)) }, enabled = v > range.first) { Icon(Icons.Filled.Remove, "Less") }
        Text("$v", fontFamily = Mono, modifier = Modifier.widthIn(min = 32.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        IconButton({ on((v + 1).coerceIn(range)) }, enabled = v < range.last) { Icon(Icons.Filled.Add, "More") }
    }
}

@Composable
fun CarrierCard(app: App) {
    val s = app.settings
    var burst by remember { mutableIntStateOf(s.carrierBurst.state.value) }
    var gap by remember { mutableIntStateOf(s.carrierGap.state.value) }
    val running = app.engine.job.value?.title?.startsWith("Carrier") == true
    StepCard(1, "Plain 38 kHz carrier") {
        Text("Emits the IR carrier with no code in it, in bursts. Gap 0 = continuous.", color = C.dim, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Text("Burst length · $burst µs", fontFamily = Mono, fontSize = 12.sp)
        StepSlider(burst, { burst = it }, 200..100_000, 100, onFinished = { s.carrierBurst.set(burst) })
        Text("Gap · $gap µs ${if (gap < 1) "(continuous)" else ""}", fontFamily = Mono, fontSize = 12.sp)
        StepSlider(gap, { gap = it }, 0..100_000, 100, onFinished = { s.carrierGap.set(gap) })
        Button({ if (running) app.engine.stopJob() else app.engine.carrier(burst, gap) }, Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = if (running) C.surface2 else C.accent)) { Text(if (running) "Stop" else "Fire carrier") }
        Text(if (running) "Slider changes apply next time you fire." else " ", color = C.dim, fontSize = 11.sp, maxLines = 1, modifier = Modifier.height(16.dp))
    }
}

@Composable
fun Seg(opts: List<Pair<String, String>>, sel: String, on: (String) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        opts.forEachIndexed { i, (k, l) ->
            SegmentedButton(sel == k, { if (sel != k) nz.irforge.App.I.haptics.play(nz.irforge.data.Haptics.H.SELECT); on(k) }, SegmentedButtonDefaults.itemShape(i, opts.size), icon = {}) {
                Text(l, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}
