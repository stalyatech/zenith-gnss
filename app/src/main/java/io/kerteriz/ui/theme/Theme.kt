package io.kerteriz.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Colour language taken from field survey instruments: graphite body, bone text, survey orange.
 * The "Day" theme is high-contrast for reading in direct sunlight.
 */
@Immutable
data class Palette(
    val bg: Color,
    val panel: Color,
    val panelHi: Color,
    val line: Color,
    val text: Color,
    val dim: Color,
    val faint: Color,
    val accent: Color,
    val onAccent: Color,
    val fixed: Color,
    val float: Color,
    val dgnss: Color,
    val fix3d: Color,
    val nofix: Color,
    val gps: Color,
    val glo: Color,
    val gal: Color,
    val bds: Color,
    val qzss: Color,
    val sbas: Color,
    val dark: Boolean,
)

val Night = Palette(
    bg = Color(0xFF121311), panel = Color(0xFF1A1B18), panelHi = Color(0xFF23251F), line = Color(0xFF30322B),
    text = Color(0xFFE8E4D8), dim = Color(0xFF9A968A), faint = Color(0xFF5E5C54),
    accent = Color(0xFFF26B1D), onAccent = Color(0xFF121311),
    fixed = Color(0xFF8CC152), float = Color(0xFFE7A61A), dgnss = Color(0xFF55A7D9), fix3d = Color(0xFFB8B3A4), nofix = Color(0xFFDB4C3F),
    gps = Color(0xFF55A7D9), glo = Color(0xFFDB6A4B), gal = Color(0xFFE2BC3A), bds = Color(0xFF3FAE9E), qzss = Color(0xFFC98AA6), sbas = Color(0xFF8C887C),
    dark = true,
)

val Day = Palette(
    bg = Color(0xFFF2EFE7), panel = Color(0xFFFBFAF6), panelHi = Color(0xFFEAE6DB), line = Color(0xFFCFC9BA),
    text = Color(0xFF151513), dim = Color(0xFF5F5B51), faint = Color(0xFF9D988A),
    accent = Color(0xFFCF4F0A), onAccent = Color(0xFFFFFFFF),
    fixed = Color(0xFF3C7D1E), float = Color(0xFFA86F00), dgnss = Color(0xFF1C6EA4), fix3d = Color(0xFF55524A), nofix = Color(0xFFB3261E),
    gps = Color(0xFF1C6EA4), glo = Color(0xFFB4462A), gal = Color(0xFF9C7A00), bds = Color(0xFF16806F), qzss = Color(0xFF9A4D72), sbas = Color(0xFF6B675D),
    dark = false,
)

val LocalPalette = staticCompositionLocalOf { Night }

object K {
    val p: Palette @Composable get() = LocalPalette.current

    val mono = FontFamily.Monospace

    val label = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.4.sp)
    val body = TextStyle(fontSize = 14.sp, lineHeight = 19.sp)
    val small = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
    val title = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp)
    val value = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    val big = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 26.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.5).sp)
    val huge = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp)
}

@Composable
fun KerterizTheme(dark: Boolean, content: @Composable () -> Unit) {
    val p = if (dark) Night else Day
    val scheme = if (dark) darkColorScheme(
        primary = p.accent, onPrimary = p.onAccent, background = p.bg, surface = p.panel, onSurface = p.text,
        onBackground = p.text, outline = p.line, surfaceVariant = p.panelHi, onSurfaceVariant = p.dim,
    ) else lightColorScheme(
        primary = p.accent, onPrimary = p.onAccent, background = p.bg, surface = p.panel, onSurface = p.text,
        onBackground = p.text, outline = p.line, surfaceVariant = p.panelHi, onSurfaceVariant = p.dim,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
