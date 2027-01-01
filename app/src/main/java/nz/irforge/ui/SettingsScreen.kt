package nz.irforge.ui

import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nz.irforge.App
import nz.irforge.data.Settings

@Composable
fun SettingsScreen(app: App) {
    val s = app.settings
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        SectionLabel("Device")
        Text(app.engine.status.value.let { if (it is nz.irforge.data.DevStatus.Error) "Error: ${it.msg}" else it.label }, fontFamily = Mono, fontSize = 12.sp, color = C.dim)
        SectionLabel("Output")
        Seg(listOf("auto" to "Auto", "tiqiaa" to "Tiqiaa USB", "builtin" to "Built-in IR"), s.backend.state.value) {
            s.backend.set(it); app.engine.refreshDevice(false)
        }
        if (!app.engine.hasBuiltIn) Text("This phone has no built-in IR emitter.", color = C.dim, fontSize = 12.sp)
        SectionLabel("Tiqiaa carrier byte")
        Seg(listOf("fixed" to "Fixed (ref. driver)", "table" to "Freq table (exp.)"), s.carrierMode.state.value) { s.carrierMode.set(it) }
        Text("Fixed = byte 0 like tiqiaa-usb-ir-py (38 kHz). Table picks nearest firmware carrier index.", color = C.dim, fontSize = 12.sp)
        Toggle("Skip redundant SendMode (faster spam)", s.skipModeSwitch)
        Toggle("Auto-request USB permission on launch", s.autoConnect)
        Text("USB VID:PID override", Modifier.padding(top = 8.dp))
        var vp by remember { mutableStateOf(s.usbVidPid.state.value) }
        OutlinedTextField(vp, { vp = it; if (Regex("^[0-9a-fA-F]{4}(:[0-9a-fA-F]{4})?$").matches(it)) s.usbVidPid.set(it) }, singleLine = true,
            isError = !Regex("^[0-9a-fA-F]{4}(:[0-9a-fA-F]{4})?$").matches(vp))

        SectionLabel("Encoding")
        Stepper("Frames per send (parsed)", s.frames, 1..10)
        Stepper("NEC repeat codes appended", s.necRepeats, 0..10)

        SectionLabel("Transmit")
        Stepper("Hold repeat interval ms", s.holdIntervalMs, 0..2000, 10)
        Stepper("Spam interval ms", s.spamIntervalMs, 0..10000, 10)
        Stepper("Spam count (0 = ∞)", s.spamCount, 0..100000, 10)
        Toggle("Haptics", s.haptics)
        Column(Modifier.alpha(if (s.haptics.state.value) 1f else 0.4f)) {
            Seg(listOf("1" to "Light", "2" to "Normal", "3" to "Strong"), s.hapticLevel.state.value.toString()) {
                s.hapticLevel.set(it.toInt()); app.haptics.play(nz.irforge.data.Haptics.H.PRESS)
            }
            Toggle("Pulse for every code while holding a key", s.hapticPerCode)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                listOf("Press" to nz.irforge.data.Haptics.H.PRESS, "Start" to nz.irforge.data.Haptics.H.START,
                    "Stop" to nz.irforge.data.Haptics.H.STOP, "Done" to nz.irforge.data.Haptics.H.DONE,
                    "Error" to nz.irforge.data.Haptics.H.ERROR).forEach { (l, h) ->
                    OutlinedButton({ app.haptics.play(h) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(l, fontSize = 12.sp) }
                }
            }
            if (!app.haptics.available) Text("This device reports no vibration motor.", color = C.dim, fontSize = 12.sp)
        }
        Toggle("Keep screen on", s.keepScreenOn)

        SectionLabel("Library & UI")
        Toggle("Include converted DB", s.showConverted)
        Toggle("Show raw button names (off = normalized)", s.showRawNames)
        Toggle("Show protocol/address on buttons", s.showSignalInfo)
        Toggle("AMOLED black", s.amoled)
        Stepper("Button grid columns", s.gridColumns, 2..6)
        Stepper("Recents kept", s.recentsMax, 5..200, 5)

        SectionLabel("Learning")
        Stepper("Carrier ripple filter µs (0 = off)", s.carrierFilterUs, 0..400, 10)
        Stepper("Single capture timeout s", s.captureTimeoutS, 3..600, 5)

        SectionLabel("Data")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ s.setList(s.recents, emptyList()) }) { Text("Clear recents") }
            OutlinedButton({ confirm = true }) { Text("Reset to defaults") }
        }
        Spacer(Modifier.height(12.dp))
        Text("IRForge 1.1 · driver port of normanr/tiqiaa-usb-ir-py · codes from Lucaslhm/Flipper-IRDB", color = C.dim, fontSize = 11.sp, fontFamily = Mono)
        Spacer(Modifier.height(24.dp))
    }
    if (confirm) AlertDialog({ confirm = false }, title = { Text("Reset settings?") },
        text = { Text("All settings return to defaults. Favourites, recents, presets and your remotes are kept.") },
        confirmButton = { TextButton({ s.resetAll(); confirm = false }) { Text("Reset") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
}

@Composable
private fun Toggle(label: String, p: Settings.Pref<Boolean>) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f)); Switch(p.state.value, { p.set(it) })
    }
}

@Composable
private fun Stepper(label: String, p: Settings.Pref<Int>, range: IntRange, step: Int = 1) {
    val v = p.state.value
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        TextButton({ p.set((v - step).coerceIn(range)) }) { Text("−") }
        Text("$v", fontFamily = Mono, modifier = Modifier.widthIn(min = 44.dp))
        TextButton({ p.set((v + step).coerceIn(range)) }) { Text("+") }
    }
}
