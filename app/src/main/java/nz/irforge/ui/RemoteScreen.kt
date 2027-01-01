package nz.irforge.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nz.irforge.App
import nz.irforge.data.Btn
import nz.irforge.data.Canon
import nz.irforge.data.CanonMatcher
import nz.irforge.data.CustomRemote
import nz.irforge.data.Engine
import nz.irforge.ir.IrFile

/** What a key does on press, shared by the pad and the grid. */
private class KeyCtx(val app: App, val spam: Boolean, val onEdit: ((Btn) -> Unit)?)

@Composable
fun RemoteScreen(app: App, nav: Nav, key: String) {
    val customVer = app.custom.remotes.firstOrNull { it.key == key }
    val v = remember(key, app.db.value, customVer) { app.resolve(key) }
    if (v == null) { if (app.db.value == null) Loading(app) else Text("Remote not found", Modifier.padding(16.dp)); return }
    LaunchedEffect(key) { app.settings.pushRecent(key) }
    val s = app.settings
    var spamMode by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    var editIdx by remember { mutableIntStateOf(-1) }
    var filter by remember { mutableStateOf("") }
    val fav = remember(s.favorites.state.value) { s.isFav(key) }
    val cols = s.gridColumns.state.value.coerceIn(2, 6)
    // first button per canonical action drives the pad; everything stays in the grid below
    val pad = remember(v) { LinkedHashMap<Canon, Btn>().also { m -> v.buttons.forEach { b -> if (b.canon != Canon.OTHER && b.canon !in m) m[b.canon] = b } } }
    val shown = remember(v, filter) {
        v.buttons.withIndex().filter { filter.isBlank() || it.value.name.contains(filter, true) || it.value.canon.label.contains(filter, true) }
    }
    val ctx = LocalContext.current
    val kc = KeyCtx(app, spamMode, if (edit) { b -> editIdx = v.buttons.indexOf(b) } else null)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
        item {
            Column {
                Text(v.subtitle, color = C.dim, fontSize = 11.sp, fontFamily = Mono, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(fav, { s.toggleFav(key) }, { Text("Fav") }, leadingIcon = { Icon(if (fav) Icons.Filled.Star else Icons.Filled.StarBorder, null, Modifier.size(16.dp)) })
                    FilterChip(spamMode, { spamMode = !spamMode; edit = false }, { Text("Spam") }, leadingIcon = { Icon(Icons.Filled.Repeat, null, Modifier.size(16.dp)) })
                    if (v.custom != null) FilterChip(edit, { edit = !edit; spamMode = false }, { Text("Edit") }, leadingIcon = { Icon(Icons.Filled.Edit, null, Modifier.size(16.dp)) })
                    Spacer(Modifier.weight(1f))
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Loop every button") }, {
                                menu = false
                                app.engine.runLoop(v.buttons.map { Engine.LoopItem(v.title, it) }, s.sweepGapMs.state.value, 1, 1, v.title)
                            }, leadingIcon = { Icon(Icons.Filled.Loop, null) })
                            DropdownMenuItem({ Text("Copy to My remotes") }, {
                                menu = false
                                val c = app.custom.create("${v.brand} ${v.title}", v.category, v.buttons.map { IrFile.Entry(it.name, it.signal) })
                                nav.push(Route.Remote(c.key))
                            }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) })
                            DropdownMenuItem({ Text("Share as Flipper .ir") }, {
                                menu = false
                                val txt = IrFile.write("${v.brand} ${v.title}", emptyMap(), v.buttons.map { IrFile.Entry(it.name, it.signal) })
                                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_SUBJECT, "${v.title}.ir").putExtra(Intent.EXTRA_TEXT, txt), "Share .ir"))
                            }, leadingIcon = { Icon(Icons.Filled.Share, null) })
                            if (v.custom != null) DropdownMenuItem({ Text("Delete remote", color = MaterialTheme.colorScheme.error) }, {
                                menu = false; app.custom.delete(v.custom.id); nav.pop()
                            }, leadingIcon = { Icon(Icons.Filled.Delete, null) })
                        }
                    }
                }
                if (spamMode) Banner("Spam: tap a key to fire continuously, tap again to stop · ${s.spamIntervalMs.state.value} ms · ${if (s.spamCount.state.value == 0) "∞" else "${s.spamCount.state.value}×"}", C.warn)
                else if (edit) Banner("Edit: tap any key in the grid to rename, reorder or delete it", C.accent2)
                else Banner("Tap to send · hold to repeat", C.dim)
            }
        }
        if (filter.isBlank() && pad.isNotEmpty() && !edit) item { RemotePad(pad, kc) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("All buttons · ${v.buttons.size}", Modifier.weight(1f))
            }
            if (v.buttons.size > 12) OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth().padding(bottom = 6.dp), singleLine = true,
                placeholder = { Text("Filter buttons") }, shape = RoundedCornerShape(12.dp), leadingIcon = { Icon(Icons.Filled.FilterList, null) })
        }
        items(shown.chunked(cols), key = { row -> "g" + row.first().index }) { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { iv -> Box(Modifier.weight(1f)) { GridKey(iv.value, kc) } }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    val cr = v.custom
    if (cr != null && editIdx in cr.buttons.indices) EditButtonDialog(app, cr, editIdx) { editIdx = -1 }
}

@Composable
private fun Banner(t: String, c: Color) {
    Text(t, color = c, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp).heightIn(min = 36.dp))
}

// ------------------------------------------------------------------------------------------- pad

/**
 * Fixed-geometry remote. Every slot always takes the same space; a missing button leaves an empty slot,
 * and a section with no buttons at all is skipped. So layouts never shift or collapse oddly between remotes.
 */
@Composable
private fun RemotePad(p: Map<Canon, Btn>, kc: KeyCtx) {
    fun has(vararg c: Canon) = c.any { it in p }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(C.row)
            .border(1.dp, C.rowLine, RoundedCornerShape(28.dp)).padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {

            // Power / input row
            if (has(Canon.POWER, Canon.POWER_ON, Canon.POWER_OFF, Canon.INPUT, Canon.EJECT)) Row(verticalAlignment = Alignment.CenterVertically) {
                RoundKey(p[Canon.POWER] ?: p[Canon.POWER_OFF] ?: p[Canon.POWER_ON], kc, 60.dp, power = true)
                Spacer(Modifier.width(10.dp))
                if (Canon.POWER in p) { // explicit on/off become small chips next to the main power key
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        p[Canon.POWER_ON]?.let { PillKey(it, kc, "ON") }
                        p[Canon.POWER_OFF]?.let { PillKey(it, kc, "OFF") }
                    }
                } else if (Canon.POWER_OFF in p && Canon.POWER_ON in p) PillKey(p[Canon.POWER_ON]!!, kc, "ON")
                Spacer(Modifier.weight(1f))
                p[Canon.EJECT]?.let { RoundKey(it, kc, 48.dp); Spacer(Modifier.width(10.dp)) }
                p[Canon.INPUT]?.let { RoundKey(it, kc, 48.dp) }
            }

            // Smart/menu row
            if (has(Canon.MENU, Canon.HOME, Canon.INFO, Canon.GUIDE, Canon.SETTINGS))
                SlotRow(listOf(p[Canon.MENU], p[Canon.HOME], p[Canon.INFO] ?: p[Canon.GUIDE] ?: p[Canon.SETTINGS]), kc, 44.dp)

            // D-pad
            if (has(Canon.UP, Canon.DOWN, Canon.LEFT, Canon.RIGHT, Canon.OK)) DPad(p, kc)

            if (has(Canon.BACK, Canon.SUBTITLE, Canon.TEXT) || (Canon.INFO in p && has(Canon.GUIDE)))
                SlotRow(listOf(p[Canon.BACK], if (Canon.INFO in p) p[Canon.GUIDE] else null, p[Canon.SUBTITLE] ?: p[Canon.TEXT]), kc, 44.dp)

            // Volume | mute | channel
            if (has(Canon.VOL_UP, Canon.VOL_DOWN, Canon.CH_UP, Canon.CH_DOWN, Canon.MUTE)) Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Rocker("VOL", p[Canon.VOL_UP], p[Canon.VOL_DOWN], kc)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    RoundKey(p[Canon.MUTE], kc, 52.dp)
                    if (has(Canon.ZOOM)) { Spacer(Modifier.height(10.dp)); RoundKey(p[Canon.ZOOM], kc, 44.dp) }
                }
                Rocker("CH", p[Canon.CH_UP], p[Canon.CH_DOWN], kc)
            }

            // Climate & lighting
            if (has(Canon.TEMP_UP, Canon.TEMP_DOWN, Canon.BRIGHT_UP, Canon.BRIGHT_DOWN, Canon.MODE, Canon.FAN_SPEED, Canon.SWING, Canon.TIMER)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    if (has(Canon.TEMP_UP, Canon.TEMP_DOWN)) Rocker("TEMP", p[Canon.TEMP_UP], p[Canon.TEMP_DOWN], kc)
                    // climate keys pack into a 2×2 block with no holes
                    val cl = listOf(Canon.MODE, Canon.FAN_SPEED, Canon.SWING, Canon.TIMER).mapNotNull { p[it] }
                    if (cl.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        cl.chunked(2).forEach { r -> SlotRow(r + List(2 - r.size) { null }, kc, 48.dp, Modifier.width(150.dp)) }
                    }
                    if (has(Canon.BRIGHT_UP, Canon.BRIGHT_DOWN)) Rocker("LIGHT", p[Canon.BRIGHT_UP], p[Canon.BRIGHT_DOWN], kc)
                }
            }

            // Transport
            if (has(Canon.REWIND, Canon.PLAY, Canon.PLAY_PAUSE, Canon.PAUSE, Canon.FFWD))
                SlotRow(listOf(p[Canon.REWIND], p[Canon.PLAY] ?: p[Canon.PLAY_PAUSE], if (Canon.PLAY in p) p[Canon.PAUSE] ?: p[Canon.PLAY_PAUSE] else p[Canon.PAUSE], p[Canon.FFWD]), kc, 44.dp)
            if (has(Canon.PREV, Canon.STOP, Canon.RECORD, Canon.NEXT, Canon.REPEAT))
                SlotRow(listOf(p[Canon.PREV], p[Canon.STOP], p[Canon.RECORD] ?: p[Canon.REPEAT], p[Canon.NEXT]), kc, 44.dp)

            // Colour keys
            if (has(Canon.RED, Canon.GREEN, Canon.YELLOW, Canon.BLUE))
                SlotRow(listOf(p[Canon.RED], p[Canon.GREEN], p[Canon.YELLOW], p[Canon.BLUE]), kc, 30.dp)

            // Number pad: classic 3 × 4 with 0 centred
            if (has(Canon.D0, Canon.D1, Canon.D2, Canon.D3, Canon.D4, Canon.D5, Canon.D6, Canon.D7, Canon.D8, Canon.D9)) {
                Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SlotRow(listOf(p[Canon.D1], p[Canon.D2], p[Canon.D3]), kc, 46.dp)
                    SlotRow(listOf(p[Canon.D4], p[Canon.D5], p[Canon.D6]), kc, 46.dp)
                    SlotRow(listOf(p[Canon.D7], p[Canon.D8], p[Canon.D9]), kc, 46.dp)
                    SlotRow(listOf(null, p[Canon.D0], null), kc, 46.dp)
                }
            }
        }
    }
}

/** Equal-width row of slots; null slots keep their space empty so columns line up. */
@Composable
private fun SlotRow(slots: List<Btn?>, kc: KeyCtx, h: Dp, m: Modifier = Modifier.fillMaxWidth()) {
    Row(m, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        slots.forEach { b -> Box(Modifier.weight(1f).height(h)) { if (b != null) PadKey(b, kc, Modifier.fillMaxSize(), RoundedCornerShape(14.dp)) } }
    }
}

@Composable
private fun DPad(p: Map<Canon, Btn>, kc: KeyCtx) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(216.dp).clip(CircleShape).background(C.key).border(1.dp, C.keyLine, CircleShape)) {
            val cell = 64.dp
            @Composable fun at(c: Canon, a: Alignment, shape: Shape = RoundedCornerShape(16.dp)) {
                Box(Modifier.align(a).padding(8.dp).size(cell)) { p[c]?.let { PadKey(it, kc, Modifier.fillMaxSize(), shape, flat = true) } }
            }
            at(Canon.UP, Alignment.TopCenter); at(Canon.DOWN, Alignment.BottomCenter)
            at(Canon.LEFT, Alignment.CenterStart); at(Canon.RIGHT, Alignment.CenterEnd)
            Box(Modifier.align(Alignment.Center).size(76.dp)) {
                p[Canon.OK]?.let { PadKey(it, kc, Modifier.fillMaxSize(), CircleShape, label = "OK", accent = true) }
            }
        }
    }
}

@Composable
private fun Rocker(label: String, up: Btn?, down: Btn?, kc: KeyCtx) {
    if (up == null && down == null) { Spacer(Modifier.width(68.dp)); return }
    Column(Modifier.width(68.dp).clip(RoundedCornerShape(34.dp)).background(C.key).border(1.dp, C.keyLine, RoundedCornerShape(34.dp)),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(64.dp)) { up?.let { PadKey(it, kc, Modifier.fillMaxSize(), RoundedCornerShape(34.dp), flat = true, icon = Icons.Filled.Add) } }
        Text(label, fontSize = 11.sp, fontFamily = Mono, color = C.dim, fontWeight = FontWeight.Bold)
        Box(Modifier.fillMaxWidth().height(64.dp)) { down?.let { PadKey(it, kc, Modifier.fillMaxSize(), RoundedCornerShape(34.dp), flat = true, icon = Icons.Filled.Remove) } }
    }
}

@Composable
private fun RoundKey(b: Btn?, kc: KeyCtx, size: Dp, power: Boolean = false) {
    Box(Modifier.size(size)) { if (b != null) PadKey(b, kc, Modifier.fillMaxSize(), CircleShape, power = power) }
}

@Composable
private fun PillKey(b: Btn, kc: KeyCtx, label: String) {
    Box(Modifier.width(54.dp).height(26.dp)) { PadKey(b, kc, Modifier.fillMaxSize(), RoundedCornerShape(13.dp), label = label, power = true, small = true) }
}

private val colorOf = mapOf(Canon.RED to Color(0xFFE53935), Canon.GREEN to Color(0xFF43A047), Canon.YELLOW to Color(0xFFFDD835), Canon.BLUE to Color(0xFF1E88E5))

@Composable
private fun PadKey(
    b: Btn, kc: KeyCtx, m: Modifier, shape: Shape, label: String? = null, icon: androidx.compose.ui.graphics.vector.ImageVector? = canonIcon(b.canon),
    power: Boolean = false, accent: Boolean = false, flat: Boolean = false, small: Boolean = false,
) {
    val pressed = remember { mutableStateOf(false) }
    val active = pressed.value || (kc.app.engine.activeBtn.value === b && kc.app.engine.job.value != null)
    val swatch = colorOf[b.canon]
    val bg = when {
        active -> C.accent
        swatch != null -> swatch.copy(alpha = .85f)
        power -> C.accent.copy(alpha = .18f)
        accent -> C.surface2
        flat -> Color.Transparent
        else -> C.key
    }
    Box(m.clip(shape).background(bg).then(if (flat && !active) Modifier else Modifier.border(1.dp, if (power) C.accent.copy(alpha = .7f) else C.keyLine, shape))
        .keyInput(b, kc, pressed), contentAlignment = Alignment.Center) {
        val tint = if (power && !active) C.accent else Color.White
        when {
            label != null -> Text(label, fontWeight = FontWeight.Bold, fontSize = if (small) 11.sp else 15.sp, color = tint)
            icon != null && swatch == null -> Icon(icon, b.name, tint = tint, modifier = Modifier.size(if (flat) 30.dp else 22.dp))
            swatch != null -> {}
            else -> Text(b.canon.label, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Color.White)
        }
    }
}

@Composable
private fun GridKey(b: Btn, kc: KeyCtx) {
    val s = kc.app.settings
    val pressed = remember { mutableStateOf(false) }
    val active = pressed.value || (kc.app.engine.activeBtn.value === b && kc.app.engine.job.value != null)
    val isPower = b.canon == Canon.POWER || b.canon == Canon.POWER_OFF || b.canon == Canon.POWER_ON
    val label = if (s.showRawNames.state.value || b.canon == Canon.OTHER) b.name else canonName(b.canon)
    Box(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(12.dp))
        .background(if (active) C.accent else if (isPower) C.accent.copy(alpha = .14f) else C.key)
        .border(1.dp, colorOf[b.canon] ?: if (isPower) C.accent.copy(alpha = .6f) else C.keyLine, RoundedCornerShape(12.dp))
        .keyInput(b, kc, pressed).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontSize = if (label.length > 10) 11.sp else 13.sp, fontWeight = FontWeight.SemiBold)
            if (s.showSignalInfo.state.value) Text(b.signal.describe(), fontSize = 8.sp, color = C.dim, fontFamily = Mono, maxLines = 1)
        }
    }
}

/** Tap = send (or spam toggle / edit), long-press = repeat while held. */
@Composable
private fun Modifier.keyInput(b: Btn, kc: KeyCtx, pressed: MutableState<Boolean>): Modifier {
    val e = kc.app.engine
    val hz = kc.app.haptics
    return this.pointerInput(b, kc.spam, kc.onEdit) {
        detectTapGestures(
            onPress = {
                pressed.value = true
                hz.play(nz.irforge.data.Haptics.H.PRESS)       // instant feedback on finger-down
                tryAwaitRelease()
                pressed.value = false
                if (e.job.value?.kind == "hold" && e.activeBtn.value === b) e.stopJob(nz.irforge.data.Haptics.H.RELEASE)
            },
            onTap = {
                when {
                    kc.onEdit != null -> kc.onEdit.invoke(b)
                    kc.spam -> if (e.activeBtn.value === b && e.job.value?.kind == "spam") e.stopJob() else e.spam(b)
                    else -> e.tap(b)
                }
            },
            onLongPress = {
                if (kc.onEdit != null || kc.spam) return@detectTapGestures
                e.hold(b)
            },
        )
    }
}

// ------------------------------------------------------------------------------------------- edit

@Composable
private fun EditButtonDialog(app: App, r: CustomRemote, idx: Int, close: () -> Unit) {
    val ent = r.buttons[idx]
    var name by remember(idx) { mutableStateOf(ent.name) }
    fun save(l: List<IrFile.Entry>) { app.custom.save(CustomRemote(r.id, r.name, r.category, l)); close() }
    AlertDialog(onDismissRequest = close, title = { Text("Edit button") }, text = {
        Column {
            OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") })
            Text("Acts as: ${canonName(CanonMatcher.of(name))}", color = C.dim, fontSize = 12.sp)
            Text(ent.signal.describe(), color = C.dim, fontSize = 11.sp, fontFamily = Mono)
            NameChips { name = it }
            Row {
                TextButton({ if (idx > 0) save(r.buttons.toMutableList().apply { add(idx - 1, removeAt(idx)) }) }, enabled = idx > 0) { Text("◀ Move") }
                TextButton({ if (idx < r.buttons.size - 1) save(r.buttons.toMutableList().apply { add(idx + 1, removeAt(idx)) }) }, enabled = idx < r.buttons.size - 1) { Text("Move ▶") }
                TextButton({ app.engine.preview(ent.signal) }) { Text("Test") }
            }
        }
    }, confirmButton = {
        TextButton({ save(r.buttons.toMutableList().also { it[idx] = IrFile.Entry(name.ifBlank { ent.name }, ent.signal) }) }) { Text("Save") }
    }, dismissButton = {
        TextButton({ save(r.buttons.toMutableList().also { it.removeAt(idx) }) }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
    })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NameChips(pick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("Power", "Power_off", "Vol_up", "Vol_dn", "Mute", "Ch_next", "Ch_prev", "Up", "Down", "Left", "Right", "Ok",
            "Menu", "Back", "Home", "Input", "Play", "Pause", "Stop").forEach { n ->
            AssistChip({ pick(n) }, { Text(n, fontSize = 11.sp) }, Modifier.height(28.dp))
        }
    }
}
