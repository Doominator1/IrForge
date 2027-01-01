package nz.irforge.ui

import androidx.compose.ui.draw.alpha
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nz.irforge.App
import nz.irforge.data.Capture
import nz.irforge.data.CanonMatcher
import nz.irforge.data.CustomRemote
import nz.irforge.ir.IrFile

@Composable
fun Waveform(t: IntArray, m: Modifier = Modifier) {
    Canvas(m.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(6.dp)).background(C.bgAmoled)) {
        val total = t.fold(0L) { a, b -> a + b }.coerceAtLeast(1)
        var x = 0f; val hi = size.height * .2f; val lo = size.height * .8f
        t.forEachIndexed { i, d ->
            val w = d.toFloat() / total * size.width
            val y = if (i % 2 == 0) hi else lo
            drawLine(C.accent2, Offset(x, y), Offset(x + w, y), 2f)
            if (i < t.size - 1) drawLine(C.accent2, Offset(x + w, hi), Offset(x + w, lo), 1f)
            x += w
        }
    }
}

@Composable
fun LearnScreen(app: App, nav: Nav) {
    val e = app.engine
    var continuous by remember { mutableStateOf(false) }
    var saveFor by remember { mutableStateOf<Capture?>(null) }
    val ctx = LocalContext.current
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val txt = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
            val ent = IrFile.parse(txt)
            if (ent.isEmpty()) e.lastError.value = "No signals found in file"
            else {
                val nm = uri.lastPathSegment?.substringAfterLast('/')?.removeSuffix(".ir") ?: "Imported"
                val c = app.custom.create(IrFile.meta(txt, "name") ?: nm, IrFile.meta(txt, "category") ?: "Imported", ent)
                nav.push(Route.Remote(c.key))
            }
        } catch (ex: Exception) { e.lastError.value = "Import failed: ${ex.message}" }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = C.surface)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Learn from a remote", fontWeight = FontWeight.Bold)
                    Text("Aim the remote at the Tiqiaa receiver (1–5 cm) and press once. Captures are cleaned of carrier ripple and auto-decoded (NEC/NECext/Samsung) when possible.",
                        color = C.dim, fontSize = 13.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(continuous, { continuous = it }); Text("Continuous (keep listening)")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (e.capturing.value) Button({ e.stopJob() }, Modifier.widthIn(min = 140.dp)) { Text("Stop listening") }
                        else Button({ e.startCapture(continuous) }, Modifier.widthIn(min = 140.dp)) { Text("Listen") }
                        OutlinedButton({ importer.launch(arrayOf("*/*")) }) { Text("Import .ir") }
                        TextButton({ e.captures.clear() }, enabled = e.captures.isNotEmpty(), modifier = Modifier.alpha(if (e.captures.isNotEmpty()) 1f else 0f)) { Text("Clear") }
                    }
                    Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp)) { if (e.capturing.value) LinearProgressIndicator(Modifier.fillMaxWidth(), color = C.accent2) }
                }
            }
        }
        item { SectionLabel("Captures · ${e.captures.size}") }
        items(e.captures.toList(), key = { it.at.toString() + it.timings.size }) { c ->
            Card(Modifier.padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = C.surface)) {
                Column(Modifier.padding(10.dp)) {
                    Text(c.signal.describe(), fontFamily = Mono, fontSize = 12.sp, color = if (c.decoded != null) C.ok else C.dim)
                    Waveform(c.timings, Modifier.padding(vertical = 6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ e.preview(c.signal) }) { Text("Replay") }
                        if (c.decoded != null) OutlinedButton({ e.preview(nz.irforge.ir.Signal.Raw(38000, .33f, c.timings)) }) { Text("Replay raw") }
                        Button({ saveFor = c }) { Text("Save…") }
                    }
                }
            }
        }
        item { SectionLabel("My remotes") }
        items(app.custom.remotes.toList(), key = { it.id }) { r ->
            ListRow(r.name, r.category, "${r.buttons.size}", "custom") { nav.push(Route.Remote(r.key)) }
        }
        item {
            var newName by remember { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newName, { newName = it }, Modifier.weight(1f), singleLine = true, label = { Text("New empty remote") })
                TextButton({ if (newName.isNotBlank()) { app.custom.create(newName); newName = "" } }) { Text("Create") }
            }
        }
    }
    saveFor?.let { SaveCaptureDialog(app, it) { saveFor = null } }
}

@Composable
private fun SaveCaptureDialog(app: App, c: Capture, close: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var target by remember { mutableStateOf(app.custom.remotes.firstOrNull()?.id ?: "") }
    var newRemote by remember { mutableStateOf(if (app.custom.remotes.isEmpty()) "My remote" else "") }
    var keepRaw by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = close, title = { Text("Save capture") }, text = {
        Column {
            OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Button name") })
            Text(if (name.isNotBlank()) "→ acts as ${CanonMatcher.of(name).label}" else " ", color = C.dim, fontSize = 12.sp, maxLines = 1, modifier = Modifier.height(18.dp))
            NameChips { name = it }
            SectionLabel("Into remote")
            app.custom.remotes.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(target == r.id && newRemote.isBlank(), { target = r.id; newRemote = "" }); Text(r.name)
                }
            }
            OutlinedTextField(newRemote, { newRemote = it }, singleLine = true, label = { Text("…or new remote") })
            if (c.decoded != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(keepRaw, { keepRaw = it }); Text("Store raw instead of decoded", fontSize = 13.sp)
            }
        }
    }, confirmButton = {
        TextButton({
            val sig = if (keepRaw || c.decoded == null) nz.irforge.ir.Signal.Raw(38000, .33f, c.timings) else c.decoded
            val ent = IrFile.Entry(name.ifBlank { "Button" }, sig)
            if (newRemote.isNotBlank()) app.custom.create(newRemote, "Custom", listOf(ent))
            else app.custom.get(target)?.let { r -> app.custom.save(CustomRemote(r.id, r.name, r.category, r.buttons + ent)) }
            close()
        }, enabled = newRemote.isNotBlank() || app.custom.get(target) != null) { Text("Save") }
    }, dismissButton = { TextButton(close) { Text("Cancel") } })
}
