package nz.irforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import nz.irforge.data.Canon

/** Row with a subtle filled background so the hit area is visible without being loud. */
@Composable
fun ListRow(
    title: String, sub: String? = null, trailing: String? = null, pill: String? = null,
    icon: ImageVector? = null, iconTint: Color = C.dim, action: (@Composable () -> Unit)? = null, onClick: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp)).background(C.row)
        .border(1.dp, C.rowLine, RoundedCornerShape(12.dp)).clickable(onClick = onClick)
        .padding(start = 12.dp, end = if (action != null) 4.dp else 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp), tint = iconTint); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
            if (sub != null) Text(sub, color = C.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (pill != null) { Spacer(Modifier.width(6.dp)); Pill(pill) }
        if (trailing != null) { Spacer(Modifier.width(8.dp)); Text(trailing, color = C.dim, fontFamily = Mono, fontSize = 12.sp) }
        if (action != null) { Spacer(Modifier.width(2.dp)); action() }
    }
}

fun letterOf(s: String): Char {
    val c = s.trimStart('_', ' ', '-', '.', '(').firstOrNull()?.uppercaseChar() ?: '#'
    return if (c in 'A'..'Z') c else '#'
}

/**
 * LazyColumn with an A–Z rail on the right. [letters] is one letter per data item, in display order;
 * [headerCount] is the number of lazy items emitted before the data items.
 */
@Composable
fun FastScrollColumn(
    letters: List<Char>, headerCount: Int, state: LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    modifier: Modifier = Modifier, content: LazyListScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val hz = nz.irforge.App.I.haptics
    val rail = remember(letters) { letters.distinct().sortedWith(compareBy({ it != '#' }, { it })) }
    val showRail = letters.size > 20 && rail.size > 2
    var active by remember { mutableStateOf<Char?>(null) }
    var railH by remember { mutableIntStateOf(1) }
    fun jump(y: Float) {
        if (rail.isEmpty()) return
        val idx = (y / railH * rail.size).toInt().coerceIn(0, rail.size - 1)
        val ch = rail[idx]
        if (ch == active) return
        active = ch
        hz.play(nz.irforge.data.Haptics.H.TICK)
        val target = letters.indexOfFirst { it == ch }.takeIf { it >= 0 } ?: return
        scope.launch { state.scrollToItem(headerCount + target) }
    }
    Box(modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().padding(end = if (showRail) 22.dp else 0.dp), state = state,
            contentPadding = PaddingValues(start = 12.dp, end = 8.dp, bottom = 16.dp), content = content)
        if (showRail) {
            Column(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(24.dp).padding(vertical = 6.dp)
                .onSizeChanged { railH = maxOf(1, it.height) }
                .pointerInput(rail) {
                    detectVerticalDragGestures(onDragStart = { jump(it.y) }, onDragEnd = { active = null }, onDragCancel = { active = null }) { ch, _ -> jump(ch.position.y) }
                }
                .pointerInput(rail) { detectTapGestures(onPress = { jump(it.y); tryAwaitRelease(); active = null }) },
                verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
                rail.forEach { ch ->
                    Text(ch.toString(), fontSize = 10.sp, fontFamily = Mono, fontWeight = FontWeight.Bold,
                        color = if (ch == active) C.accent else C.dim)
                }
            }
            active?.let { ch ->
                Box(Modifier.align(Alignment.Center).size(72.dp).clip(RoundedCornerShape(18.dp)).background(C.surface2.copy(alpha = .95f))
                    .border(1.dp, C.accent, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                    Text(ch.toString(), fontSize = 34.sp, fontWeight = FontWeight.Bold, color = C.accent)
                }
            }
        }
    }
}

@Composable
fun Breadcrumbs(path: String, onGo: (String) -> Unit) {
    val parts = if (path.isEmpty()) emptyList() else path.split('/')
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Crumb("IRDB", parts.isEmpty()) { onGo("") }
        parts.forEachIndexed { i, p ->
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp), tint = C.dim)
            Crumb(p.replace('_', ' '), i == parts.size - 1) { onGo(parts.subList(0, i + 1).joinToString("/")) }
        }
    }
}

@Composable
private fun Crumb(t: String, current: Boolean, on: () -> Unit) {
    Text(t, Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = !current, onClick = on).padding(horizontal = 6.dp, vertical = 4.dp),
        color = if (current) C.accent else C.dim, fontSize = 13.sp, fontFamily = Mono, fontWeight = if (current) FontWeight.Bold else FontWeight.Normal)
}

@Composable
fun StepCard(n: Int, title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(C.row)
        .border(1.dp, C.rowLine, RoundedCornerShape(16.dp)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(C.accent), contentAlignment = Alignment.Center) {
                Text("$n", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.White)
            }
            Spacer(Modifier.width(10.dp))
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
        }
        Spacer(Modifier.height(10.dp))
        content()
    }
}

/** Icons for canonical actions (null = text label only). */
fun canonIcon(c: Canon): ImageVector? = when (c) {
    Canon.POWER, Canon.POWER_ON, Canon.POWER_OFF -> Icons.Filled.PowerSettingsNew
    Canon.VOL_UP -> Icons.AutoMirrored.Filled.VolumeUp; Canon.VOL_DOWN -> Icons.AutoMirrored.Filled.VolumeDown
    Canon.MUTE -> Icons.AutoMirrored.Filled.VolumeOff
    Canon.CH_UP, Canon.UP, Canon.TEMP_UP, Canon.BRIGHT_UP -> Icons.Filled.KeyboardArrowUp
    Canon.CH_DOWN, Canon.DOWN, Canon.TEMP_DOWN, Canon.BRIGHT_DOWN -> Icons.Filled.KeyboardArrowDown
    Canon.LEFT -> Icons.AutoMirrored.Filled.KeyboardArrowLeft; Canon.RIGHT -> Icons.AutoMirrored.Filled.KeyboardArrowRight
    Canon.HOME -> Icons.Filled.Home; Canon.MENU -> Icons.Filled.Menu; Canon.BACK -> Icons.AutoMirrored.Filled.Undo
    Canon.INPUT -> Icons.AutoMirrored.Filled.Input; Canon.INFO -> Icons.Filled.Info; Canon.GUIDE -> Icons.Filled.GridView
    Canon.SETTINGS -> Icons.Filled.Settings
    Canon.PLAY -> Icons.Filled.PlayArrow; Canon.PAUSE -> Icons.Filled.Pause; Canon.PLAY_PAUSE -> Icons.Filled.PlayArrow
    Canon.STOP -> Icons.Filled.Stop; Canon.NEXT -> Icons.Filled.SkipNext; Canon.PREV -> Icons.Filled.SkipPrevious
    Canon.FFWD -> Icons.Filled.FastForward; Canon.REWIND -> Icons.Filled.FastRewind; Canon.RECORD -> Icons.Filled.FiberManualRecord
    Canon.EJECT -> Icons.Filled.Eject; Canon.SUBTITLE -> Icons.Filled.Subtitles; Canon.ZOOM -> Icons.Filled.ZoomIn
    Canon.REPEAT -> Icons.Filled.Repeat; Canon.TIMER -> Icons.Filled.Timer; Canon.SWING -> Icons.Filled.SwapVert
    Canon.FAN_SPEED -> Icons.Filled.Air; Canon.MODE -> Icons.Filled.Tune; Canon.TEXT -> Icons.Filled.TextFields
    else -> null
}

/** Groups used for picking button types (loop + folder blast). */
val CANON_GROUPS: List<Pair<String, List<Canon>>> = listOf(
    "Power" to listOf(Canon.POWER, Canon.POWER_OFF, Canon.POWER_ON),
    "Volume" to listOf(Canon.VOL_UP, Canon.VOL_DOWN, Canon.MUTE),
    "Channel" to listOf(Canon.CH_UP, Canon.CH_DOWN),
    "Navigation" to listOf(Canon.UP, Canon.DOWN, Canon.LEFT, Canon.RIGHT, Canon.OK, Canon.MENU, Canon.BACK, Canon.HOME, Canon.INPUT, Canon.INFO, Canon.GUIDE, Canon.SETTINGS),
    "Playback" to listOf(Canon.PLAY, Canon.PAUSE, Canon.PLAY_PAUSE, Canon.STOP, Canon.NEXT, Canon.PREV, Canon.FFWD, Canon.REWIND, Canon.RECORD, Canon.EJECT, Canon.REPEAT),
    "Numbers" to listOf(Canon.D0, Canon.D1, Canon.D2, Canon.D3, Canon.D4, Canon.D5, Canon.D6, Canon.D7, Canon.D8, Canon.D9),
    "Climate & lights" to listOf(Canon.TEMP_UP, Canon.TEMP_DOWN, Canon.MODE, Canon.FAN_SPEED, Canon.SWING, Canon.TIMER, Canon.BRIGHT_UP, Canon.BRIGHT_DOWN),
    "Extras" to listOf(Canon.RED, Canon.GREEN, Canon.YELLOW, Canon.BLUE, Canon.SUBTITLE, Canon.TEXT, Canon.ZOOM, Canon.OTHER),
)

fun canonName(c: Canon) = if (c == Canon.OTHER) "Unclassified" else c.label

fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"


/**
 * Integer slider with exact steps (no off-by-one like 99/49), a haptic tick on EVERY step,
 * and an optional magnetic detent (e.g. the recommended 100 ms) with its own click.
 */
@Composable
fun StepSlider(
    value: Int, onChange: (Int) -> Unit, range: IntRange, step: Int,
    onFinished: (() -> Unit)? = null, modifier: Modifier = Modifier,
) {
    val hz = nz.irforge.App.I.haptics
    var last by remember { mutableIntStateOf(value) }
    last = value
    Slider(value.toFloat().coerceIn(range.first.toFloat(), range.last.toFloat()), { f ->
        var v = range.first + Math.round((f - range.first) / step) * step
        v = v.coerceIn(range.first, range.last)
        if (v != last) {
            hz.play(nz.irforge.data.Haptics.H.STEP)
            last = v
            onChange(v)
        }
    }, modifier, valueRange = range.first.toFloat()..range.last.toFloat(), onValueChangeFinished = onFinished)
}
