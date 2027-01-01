package nz.irforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object C {
    val accent = Color(0xFFFF3D5A)
    val accent2 = Color(0xFF3DDCFF)
    val ok = Color(0xFF3DFF9A)
    val warn = Color(0xFFFFC23D)
    val bgAmoled = Color(0xFF000000)
    val bg = Color(0xFF0B0F14)
    val surface = Color(0xFF12171F)
    val surface2 = Color(0xFF1A212B)
    val line = Color(0xFF263040)
    val dim = Color(0xFF8592A3)
    /** List/card fill + outline: just enough contrast to read hit areas on AMOLED black. */
    val row = Color(0xFF0F141B)
    val rowLine = Color(0xFF1E2632)
    val key = Color(0xFF19202A)
    val keyLine = Color(0xFF2A3442)
}

val Mono = FontFamily.Monospace

@Composable
fun IRTheme(amoled: Boolean, content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = C.accent, onPrimary = Color.White, secondary = C.accent2, onSecondary = Color.Black,
        background = if (amoled) C.bgAmoled else C.bg, surface = if (amoled) C.bgAmoled else C.bg,
        surfaceVariant = C.surface, surfaceContainer = C.surface, surfaceContainerHigh = C.surface2,
        surfaceContainerHighest = C.surface2, surfaceContainerLow = C.surface, surfaceContainerLowest = C.bgAmoled,
        onSurface = Color(0xFFE8EDF3), onSurfaceVariant = C.dim, outline = C.line, outlineVariant = C.line,
        error = Color(0xFFFF6B6B), tertiary = C.ok,
    )
    val t = Typography()
    MaterialTheme(colorScheme = scheme, typography = t.copy(
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        labelSmall = t.labelSmall.copy(fontFamily = Mono),
    ), content = content)
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp),
        style = TextStyle(fontFamily = Mono, fontSize = 11.sp, letterSpacing = 1.5.sp, color = C.dim))
}

@Composable
fun Pill(text: String, color: Color = C.dim, modifier: Modifier = Modifier) {
    Box(modifier.border(1.dp, color.copy(alpha = .5f), RoundedCornerShape(50)).background(color.copy(alpha = .08f), RoundedCornerShape(50))
        .padding(horizontal = 8.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 11.sp, fontFamily = Mono, color = color, maxLines = 1)
    }
}
