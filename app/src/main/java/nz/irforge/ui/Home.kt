package nz.irforge.ui

import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nz.irforge.App
import nz.irforge.data.Canon
import nz.irforge.data.DevStatus

@Composable
fun HomeScreen(app: App, nav: Nav) {
    val s = app.settings
    val st = app.engine.status.value
    val recents = remember(s.recents.state.value) { s.list(s.recents) }
    val favs = remember(s.favorites.state.value) { s.list(s.favorites) }
    val db = app.db.value
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
        if (st !is DevStatus.Tiqiaa && st != DevStatus.BuiltIn) item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.warn.copy(alpha = .08f))
                .border(1.dp, C.warn.copy(alpha = .4f), RoundedCornerShape(16.dp)).padding(14.dp)) {
                Text(if (st == DevStatus.NeedPermission) "Blaster found — allow USB access" else "No IR blaster connected", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Text("Plug the Tiqiaa into the USB-C port. Tick \"always open\" on Android's prompt and it'll connect instantly next time.",
                    color = C.dim, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Button({ app.engine.refreshDevice(true) }) { Text("Connect") }
            }
        }
        item {
            SectionLabel("Power sweep")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickTile(app, "TVs", Icons.Filled.Tv, Modifier.weight(1f), "TVs")
                QuickTile(app, "Projectors", Icons.Filled.Videocam, Modifier.weight(1f), "Projectors")
                QuickTile(app, "Soundbars", Icons.Filled.Speaker, Modifier.weight(1f), "SoundBars")
                QuickTile(app, "Everything", Icons.Filled.Bolt, Modifier.weight(1f), "")
            }
            val gap = s.sweepGapMs.state.value
            Row(Modifier.fillMaxWidth().height(40.dp).padding(top = 4.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Gap between codes", Modifier.weight(1f), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                Text("$gap ms" + if (gap == RECOMMENDED_GAP_MS) " · recommended" else "", fontFamily = Mono, fontSize = 12.sp,
                    color = if (gap < RECOMMENDED_GAP_MS) C.warn else C.dim)
                TextButton({ s.sweepGapMs.set(RECOMMENDED_GAP_MS) }, enabled = gap != RECOMMENDED_GAP_MS, contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.alpha(if (gap != RECOMMENDED_GAP_MS) 1f else 0f)) { Text("Reset", fontSize = 12.sp) }
            }
            StepSlider(gap, { s.sweepGapMs.set(it) }, 0..1000, 10)
            Text(if (gap < RECOMMENDED_GAP_MS) "Below 100 ms some devices miss codes." else " ", color = C.warn, fontSize = 11.sp, maxLines = 1,
                modifier = Modifier.padding(start = 4.dp).height(16.dp))
            Text("Sends every Power, Power On and Power Off code in that IRDB folder, so it switches devices on or off depending on their state. Stop anytime. ⚡ on any Library folder does the same for other buttons.",
                color = C.dim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
        }
        if (favs.isNotEmpty()) {
            item { SectionLabel("Favourites") }
            items(favs, key = { "f$it" }) { k -> KeyRow(app, nav, k, Icons.Filled.Star) }
        }
        if (app.custom.remotes.isNotEmpty()) {
            item { SectionLabel("My remotes") }
            items(app.custom.remotes.toList(), key = { "c" + it.id }) { c ->
                ListRow(c.name, c.category, "${c.buttons.size}", icon = Icons.Filled.Edit, iconTint = C.ok) { nav.push(Route.Remote(c.key)) }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("Recent", Modifier.weight(1f))
                if (recents.isNotEmpty()) TextButton({ s.setList(s.recents, emptyList()) }) { Text("Clear", fontSize = 12.sp) }
            }
        }
        if (recents.isEmpty()) item {
            ListRow("Browse the IRDB", "${db?.remotes?.size ?: "…"} remotes, folder by folder", icon = Icons.Filled.Folder, iconTint = C.warn) { nav.openTab(Tab.Browse) }
        }
        items(recents, key = { "r$it" }) { k -> KeyRow(app, nav, k, Icons.Filled.History) }
        item {
            Spacer(Modifier.height(16.dp))
            if (db != null) Text("Flipper-IRDB · ${db.remotes.size} remotes · ${db.totalButtons} codes", color = C.dim, fontSize = 11.sp, fontFamily = Mono)
        }
    }
}

@Composable
private fun KeyRow(app: App, nav: Nav, k: String, icon: ImageVector) {
    val v = remember(k, app.db.value, app.custom.remotes.size) { app.resolve(k) } ?: return
    ListRow(v.title, if (v.custom != null) "My remote · ${v.category}" else "${v.brand} · ${v.category}", "${v.buttons.size}",
        icon = icon, iconTint = C.dim) { nav.push(Route.Remote(k)) }
}

@Composable
private fun QuickTile(app: App, label: String, icon: ImageVector, m: Modifier, folder: String) {
    Column(m.clip(RoundedCornerShape(14.dp)).background(C.row).border(1.dp, C.rowLine, RoundedCornerShape(14.dp))
        .clickable {
            startLoop(app, LoopConfig(scope = "folder", folder = folder, canons = setOf(Canon.POWER.name, Canon.POWER_ON.name, Canon.POWER_OFF.name), delayMs = app.settings.sweepGapMs.state.value),
                "Power sweep · $label")
        }.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = C.accent)
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 12.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
        Text("power", fontSize = 10.sp, maxLines = 1, color = C.dim, fontFamily = Mono)
    }
}
