package nz.irforge.ui

import androidx.compose.ui.draw.alpha
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nz.irforge.App
import nz.irforge.data.DevStatus

sealed class Route {
    data class Folder(val path: String) : Route()
    data class Category(val cat: Int) : Route()
    data class Brand(val cat: Int, val brand: String) : Route()
    data class Remote(val key: String) : Route()
}

enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Bolt), Browse("Library", Icons.Filled.LibraryBooks), Loop("Loop", Icons.Filled.Loop),
    Learn("Learn", Icons.Filled.SettingsInputAntenna), Settings("Config", Icons.Filled.Tune)
}

class Nav {
    var tab by mutableStateOf(Tab.Home)
    val stacks = Tab.entries.associateWith { mutableStateListOf<Route>() }
    val top: Route? get() = stacks[tab]!!.lastOrNull()
    fun push(r: Route) { stacks[tab]!!.add(r) }
    fun pop(): Boolean { val s = stacks[tab]!!; if (s.isEmpty()) return false; s.removeAt(s.size - 1); return true }
    fun select(t: Tab) { if (t == tab) stacks[t]!!.clear() else tab = t }
    fun openTab(t: Tab) { tab = t; stacks[t]!!.clear() }
    /** Navigate within the IRDB tree; jumping to an ancestor trims the stack instead of piling up. */
    fun goFolder(path: String) {
        val s = stacks[tab]!!
        if (path.isEmpty()) { while (s.isNotEmpty() && s.last() is Route.Folder) s.removeAt(s.size - 1); return }
        val i = s.indexOfLast { it is Route.Folder && it.path == path }
        if (i >= 0) { while (s.size > i + 1) s.removeAt(s.size - 1); return }
        val last = s.lastOrNull()
        if (last is Route.Folder && !path.startsWith(last.path + "/")) {
            // sibling/unrelated jump: drop folder routes that aren't ancestors
            while (s.isNotEmpty() && s.last().let { it is Route.Folder && !path.startsWith(it.path + "/") }) s.removeAt(s.size - 1)
        }
        s.add(Route.Folder(path))
    }
}

@Composable
fun Root(app: App, keepOn: (Boolean) -> Unit) {
    val s = app.settings
    val nav = remember { Nav() }
    val snack = remember { SnackbarHostState() }
    val err by app.engine.lastError
    LaunchedEffect(err) {
        val e = err ?: return@LaunchedEffect
        snack.currentSnackbarData?.dismiss()
        snack.showSnackbar(e, withDismissAction = true)
        app.engine.lastError.value = null
    }
    val job by app.engine.job
    LaunchedEffect(s.keepScreenOn.state.value, job != null) { keepOn(s.keepScreenOn.state.value || job != null) }

    BackHandler(enabled = nav.top != null || nav.tab != Tab.Home) { if (!nav.pop()) nav.tab = Tab.Home }

    IRTheme(s.amoled.state.value) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snack) },
            topBar = { TopBar(app, nav) },
            bottomBar = {
                Column {
                    TxBar(app)
                    NavigationBar(containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(selected = nav.tab == t, onClick = { nav.select(t) },
                                icon = { Icon(t.icon, null) }, label = { Text(t.label, fontSize = 11.sp) },
                                colors = NavigationBarItemDefaults.colors(indicatorColor = C.accent.copy(alpha = .18f),
                                    selectedIconColor = C.accent, selectedTextColor = C.accent))
                        }
                    }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                when (val r = nav.top) {
                    is Route.Remote -> RemoteScreen(app, nav, r.key)
                    is Route.Folder -> FolderScreen(app, nav, r.path)
                    is Route.Category -> CategoryScreen(app, nav, r.cat)
                    is Route.Brand -> BrandScreen(app, nav, r.cat, r.brand)
                    null -> when (nav.tab) {
                        Tab.Home -> HomeScreen(app, nav)
                        Tab.Browse -> LibraryScreen(app, nav)
                        Tab.Loop -> LoopScreen(app, nav)
                        Tab.Learn -> LearnScreen(app, nav)
                        Tab.Settings -> SettingsScreen(app)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(app: App, nav: Nav) {
    val st by app.engine.status
    val title = when (val r = nav.top) {
        is Route.Remote -> app.resolve(r.key)?.title ?: "Remote"
        is Route.Folder -> r.path.substringAfterLast('/').replace('_', ' ')
        is Route.Category -> app.db.value?.categories?.getOrNull(r.cat) ?: ""
        is Route.Brand -> r.brand
        null -> if (nav.tab == Tab.Home) "IRForge" else nav.tab.label
    }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        navigationIcon = { if (nav.top != null) IconButton({ nav.pop() }) { Icon(Icons.Filled.ArrowBack, "Back") } },
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) },
        actions = { DeviceChip(st, app.engine.txCount.value) { app.engine.refreshDevice(true) }; Spacer(Modifier.width(8.dp)) },
    )
}

@Composable
fun DeviceChip(st: DevStatus, tx: Long, onClick: () -> Unit) {
    val col = when (st) { is DevStatus.Tiqiaa, DevStatus.BuiltIn -> C.ok; DevStatus.NeedPermission -> C.warn; is DevStatus.Error -> Color(0xFFFF6B6B); else -> C.dim }
    Row(Modifier.clip(RoundedCornerShape(50)).background(col.copy(alpha = .1f)).clickable(onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(col))
        Spacer(Modifier.width(6.dp))
        Text(when (st) { is DevStatus.Tiqiaa -> "Tiqiaa"; DevStatus.BuiltIn -> "IR"; DevStatus.NeedPermission -> "Allow USB"; is DevStatus.Error -> "Error"; else -> "No IR" },
            fontSize = 12.sp, color = col, fontFamily = Mono, maxLines = 1)
        if (tx > 0) { Spacer(Modifier.width(6.dp)); Text("⇡$tx", fontSize = 11.sp, color = C.dim, fontFamily = Mono) }
    }
}

@Composable
fun TxBar(app: App) {
    val job = app.engine.job.value
    // Fixed height whether idle or running, so starting/stopping a job never shifts the page.
    Column(Modifier.fillMaxWidth().height(72.dp).background(C.surface2).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(job?.title ?: "Idle", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp,
                    color = if (job == null) C.dim else MaterialTheme.colorScheme.onSurface)
                Text(job?.detail ?: "Ready to send", color = C.dim, fontSize = 12.sp, fontFamily = Mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val canPause = job != null && (job.kind == "loop" || job.kind == "spam")
            IconButton({ app.engine.togglePause() }, enabled = canPause, modifier = Modifier.alpha(if (canPause) 1f else 0f)) {
                Icon(if (job?.paused == true) Icons.Filled.PlayArrow else Icons.Filled.Pause, "Pause") }
            IconButton({ app.engine.skip() }, enabled = job?.kind == "loop", modifier = Modifier.alpha(if (job?.kind == "loop") 1f else 0f)) {
                Icon(Icons.Filled.SkipNext, "Skip") }
            FilledIconButton({ app.engine.stopJob() }, enabled = job != null,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = C.accent, disabledContainerColor = C.surface)) {
                Icon(Icons.Filled.Stop, "Stop")
            }
        }
        Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(4.dp)) {
            if (job != null) {
                if (job.progress >= 0) LinearProgressIndicator({ job.progress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = C.accent)
                else LinearProgressIndicator(Modifier.fillMaxWidth(), color = C.accent)
            }
        }
    }
}
