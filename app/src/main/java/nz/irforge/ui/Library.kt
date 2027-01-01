package nz.irforge.ui

import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import nz.irforge.App
import nz.irforge.data.*

@Composable
fun Loading(app: App) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val e = app.dbError.value
        if (e != null) Text("DB failed to load: $e", color = MaterialTheme.colorScheme.error)
        else CircularProgressIndicator(color = C.accent)
    }
}

@Composable
fun SearchField(q: String, hint: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(q, onChange, modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(hint, color = C.dim) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = { if (q.isNotEmpty()) IconButton({ onChange("") }) { Icon(Icons.Filled.Close, "Clear") } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = C.row, focusedContainerColor = C.row, unfocusedBorderColor = C.rowLine))
}

@Composable
fun RemoteFileRow(r: DbRemote, nav: Nav, sub: String? = null) {
    ListRow(FolderTree.fileName(r), sub ?: plural(r.buttonCount, "button"), icon = Icons.Filled.SettingsRemote, iconTint = C.accent2) {
        nav.push(Route.Remote(r.key))
    }
}

@Composable
fun FolderRow(f: FolderNode, onBlast: () -> Unit, onOpen: () -> Unit) {
    ListRow(f.display, if (f.folders.isNotEmpty()) "${plural(f.folders.size, "folder")} · ${plural(f.total, "remote")}" else plural(f.total, "remote"),
        icon = Icons.Filled.Folder, iconTint = C.warn, action = {
            IconButton(onBlast) { Icon(Icons.Filled.Bolt, "Blast folder", tint = C.accent) }
        }, onClick = onOpen)
}

/** Library tab root: search + Folders/Categories switch. */
@Composable
fun LibraryScreen(app: App, nav: Nav) {
    val d = app.db.value; val tree = app.tree.value
    if (d == null || tree == null) return Loading(app)
    var q by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf("folders") }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 12.dp)) {
            SearchField(q, "Search brands, models, folders…") { q = it }
            Spacer(Modifier.height(8.dp))
            if (q.isBlank()) Seg(listOf("folders" to "IRDB folders", "cats" to "Smart categories"), mode) { mode = it }
        }
        when {
            q.isNotBlank() -> SearchResults(app, nav, d, tree, q)
            mode == "folders" -> FolderView(app, nav, "", embedded = true)
            else -> CategoryList(app, nav, d)
        }
    }
}

@Composable
fun FolderScreen(app: App, nav: Nav, path: String) = FolderView(app, nav, path, embedded = false)

@Composable
private fun FolderView(app: App, nav: Nav, path: String, embedded: Boolean) {
    val tree = app.tree.value ?: return Loading(app)
    val f = tree.get(path) ?: return Text("Folder not found", Modifier.padding(16.dp))
    var blast by remember { mutableStateOf<String?>(null) }
    val letters = remember(f) { f.folders.map { letterOf(it.sortKey()) } + f.files.map { letterOf(FolderTree.fileName(it)) } }
    val state = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        if (!embedded) Breadcrumbs(path) { nav.goFolder(it) }
        FastScrollColumn(letters, headerCount = 1, state = state) {
            item(key = "hdr") {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${plural(f.folders.size, "folder")} · ${f.files.size} here · ${f.total} total",
                        Modifier.weight(1f), color = C.dim, fontSize = 12.sp, fontFamily = Mono)
                    if (path.isNotEmpty()) FilledTonalButton({ blast = path }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                        Icon(Icons.Filled.Bolt, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Blast all", fontSize = 13.sp)
                    }
                }
            }
            items(f.folders, key = { "d" + it.path }) { c -> FolderRow(c, { blast = c.path }) { nav.goFolder(c.path) } }
            items(f.files, key = { "f" + it.index }) { r -> RemoteFileRow(r, nav) }
        }
    }
    blast?.let { BlastSheet(app, nav, it) { blast = null } }
}

@Composable
private fun SearchResults(app: App, nav: Nav, d: IrDb, tree: FolderTree, q: String) {
    var folders by remember { mutableStateOf<List<FolderNode>>(emptyList()) }
    var res by remember { mutableStateOf<List<DbRemote>>(emptyList()) }
    var blast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(q) {
        delay(80)
        val toks = q.lowercase().split(' ').filter { it.isNotBlank() }
        folders = withContext(Dispatchers.Default) {
            tree.allFolders().filter { f -> f.path.isNotEmpty() && toks.all { f.path.lowercase().replace('_', ' ').contains(it) } }
                .sortedWith(compareBy({ it.path.count { c -> c == '/' } }, { it.path.lowercase() })).take(40)
        }
        res = withContext(Dispatchers.Default) {
            val out = ArrayList<DbRemote>()
            for (r in d.remotes) if (toks.all { r.search.replace('_', ' ').contains(it) || r.search.contains(it) }) { out.add(r); if (out.size >= 500) break }
            out.sortBy { it.converted }; out
        }
    }
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
        if (folders.isNotEmpty()) {
            item { SectionLabel("Folders · ${folders.size}") }
            items(folders, key = { "d" + it.path }) { f ->
                ListRow(f.display, f.path.replace("/", " › ") + " · ${f.total}", icon = Icons.Filled.Folder, iconTint = C.warn,
                    action = { IconButton({ blast = f.path }) { Icon(Icons.Filled.Bolt, "Blast", tint = C.accent) } }) { nav.goFolder(f.path) }
            }
        }
        item { SectionLabel("Remotes · ${res.size}${if (res.size >= 500) "+" else ""}") }
        items(res, key = { "r" + it.index }) { r -> RemoteFileRow(r, nav, r.path.substringBeforeLast('/').replace("/", " › ")) }
    }
    blast?.let { BlastSheet(app, nav, it) { blast = null } }
}

@Composable
private fun CategoryList(app: App, nav: Nav, d: IrDb) {
    val conv = app.settings.showConverted.state.value
    val counts = remember(d, conv) { IntArray(d.categories.size).also { c -> d.remotes.forEach { if (conv || !it.converted) c[it.category]++ } } }
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Folder names in the IRDB vary, so these merge them (e.g. KVM + KVMs) and sort the brand-only \"converted\" files by device type.",
                    Modifier.weight(1f), color = C.dim, fontSize = 12.sp)
            }
            FilterChip(conv, { app.settings.showConverted.set(!conv) }, { Text("Include converted files") })
        }
        items(d.categories.indices.filter { counts[it] > 0 }, key = { it }) { i ->
            ListRow(d.categories[i], trailing = "${counts[i]}", icon = Icons.Filled.Category, iconTint = C.accent2) { nav.push(Route.Category(i)) }
        }
    }
}

@Composable
fun CategoryScreen(app: App, nav: Nav, cat: Int) {
    val d = app.db.value ?: return Loading(app)
    val conv = app.settings.showConverted.state.value
    val brands = remember(d, cat, conv) {
        val m = LinkedHashMap<String, Pair<String, Int>>()
        d.remotes.forEach { r -> if (r.category == cat && (conv || !r.converted)) {
            val k = r.brand.lowercase(); val p = m[k]; m[k] = (p?.first ?: r.brand) to ((p?.second ?: 0) + 1) } }
        m.values.sortedBy { it.first.lowercase() }
    }
    FastScrollColumn(brands.map { letterOf(it.first) }, headerCount = 1) {
        item { SectionLabel("${brands.size} brands") }
        items(brands, key = { it.first.lowercase() }) { (b, n) -> ListRow(b, trailing = "$n", icon = Icons.Filled.Label, iconTint = C.dim) { nav.push(Route.Brand(cat, b)) } }
    }
}

@Composable
fun BrandScreen(app: App, nav: Nav, cat: Int, brand: String) {
    val d = app.db.value ?: return Loading(app)
    val conv = app.settings.showConverted.state.value
    val list = remember(d, cat, brand, conv) {
        d.remotes.filter { it.category == cat && it.brand.equals(brand, true) && (conv || !it.converted) }.sortedBy { it.name.lowercase() }
    }
    FastScrollColumn(list.map { letterOf(it.name) }, headerCount = 1) {
        item { SectionLabel("${list.size} remotes") }
        items(list, key = { it.index }) { r ->
            ListRow(r.name, r.path.substringBeforeLast('/').replace("/", " › "), "${r.buttonCount}", if (r.converted) "conv" else null,
                icon = Icons.Filled.SettingsRemote, iconTint = C.accent2) { nav.push(Route.Remote(r.key)) }
        }
    }
}

/** "Blast this folder": pick button types (with live counts) and fire every matching code in the folder tree. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BlastSheet(app: App, nav: Nav, path: String, close: () -> Unit) {
    val d = app.db.value ?: return
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var counts by remember { mutableStateOf<Map<Canon, Int>?>(null) }
    var sel by remember { mutableStateOf(setOf(Canon.POWER, Canon.POWER_ON, Canon.POWER_OFF)) }
    var gap by remember { mutableIntStateOf(RECOMMENDED_GAP_MS) }
    var forever by remember { mutableStateOf(false) }
    var dedupe by remember { mutableStateOf(true) }
    LaunchedEffect(path) {
        counts = withContext(Dispatchers.Default) {
            val prefix = if (path.isEmpty()) "" else "$path/"
            val m = HashMap<Canon, Int>()
            for (r in d.remotes) if (r.path.startsWith(prefix)) for (k in 0 until r.buttonCount) {
                val c = d.buttonCanon(r.firstButton + k); m[c] = (m[c] ?: 0) + 1
            }
            m
        }
        counts?.let { m -> if (sel.none { (m[it] ?: 0) > 0 }) sel = m.entries.filter { it.key != Canon.OTHER }.maxByOrNull { it.value }?.let { setOf(it.key) } ?: emptySet() }
    }
    val cfg = LoopConfig(scope = "folder", folder = path, canons = sel.map { it.name }.toSet(), delayMs = gap, passes = if (forever) 0 else 1, dedupe = dedupe)
    var n by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(cfg) { delay(120); n = withContext(Dispatchers.Default) { buildLoop(app, cfg).size } }

    ModalBottomSheet(onDismissRequest = close, sheetState = sheet, containerColor = C.surface) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("Blast folder", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text(if (path.isEmpty()) "Whole IRDB" else path.replace('_', ' ').replace("/", " › "), color = C.accent2, fontFamily = Mono, fontSize = 13.sp)
            Text("Sends the chosen buttons from every remote in this folder and its subfolders.", color = C.dim, fontSize = 13.sp)
            SectionLabel("Which buttons")
            val m = counts
            if (m == null) Box(Modifier.fillMaxWidth().height(120.dp)) { LinearProgressIndicator(Modifier.fillMaxWidth(), color = C.accent) }
            else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CANON_GROUPS.flatMap { it.second }.filter { (m[it] ?: 0) > 0 }.sortedByDescending { if (it in CANON_GROUPS[0].second) Int.MAX_VALUE else m[it] ?: 0 }
                    .take(24).forEach { c ->
                        val on = c in sel
                        FilterChip(on, { sel = if (on) sel - c else sel + c }, { Text("${canonName(c)}  ${m[c]}", fontSize = 12.sp) },
                            leadingIcon = canonIcon(c)?.let { ic -> { Icon(ic, null, Modifier.size(16.dp)) } })
                    }
            }
            TextButton({ sel = emptySet() }) { Text(if (sel.isEmpty()) "✓ Every button" else "Use every button instead") }
            Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("GAP BETWEEN CODES · $gap ms${if (gap == RECOMMENDED_GAP_MS) " · recommended" else ""}", Modifier.weight(1f), color = if (gap < RECOMMENDED_GAP_MS) C.warn else C.dim, fontFamily = Mono, fontSize = 12.sp)
                TextButton({ gap = RECOMMENDED_GAP_MS }, enabled = gap != RECOMMENDED_GAP_MS, contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.alpha(if (gap != RECOMMENDED_GAP_MS) 1f else 0f)) { Text("Reset", fontSize = 12.sp) }
            }
            StepSlider(gap, { gap = it }, 0..1000, 10)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(dedupe, { dedupe = it }); Spacer(Modifier.width(8.dp)); Text("Skip duplicate codes", Modifier.weight(1f))
                Switch(forever, { forever = it }); Spacer(Modifier.width(8.dp)); Text("Repeat forever")
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({
                    app.settings.loopConfig.set(cfg.toJson().toString()); close(); nav.openTab(Tab.Loop)
                }) { Text("Fine-tune in Loop") }
                Spacer(Modifier.weight(1f))
                Button({ startLoop(app, cfg, "Blast ${path.substringAfterLast('/').ifEmpty { "IRDB" }}"); close() },
                    enabled = (n ?: 0) > 0, modifier = Modifier.widthIn(min = 200.dp)) { Icon(Icons.Filled.Bolt, null); Spacer(Modifier.width(6.dp)); Text(n?.let { "Send $it codes" } ?: "Counting…") }
            }
            Text(n?.let { etaLabel(it, cfg) } ?: " ", color = C.dim, fontSize = 12.sp, modifier = Modifier.align(Alignment.End).height(18.dp))
        }
    }
}
