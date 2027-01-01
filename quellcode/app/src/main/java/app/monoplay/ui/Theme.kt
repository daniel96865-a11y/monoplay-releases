package app.monoplay.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.monoplay.R
import app.monoplay.data.Accent
import app.monoplay.data.AppTheme
import app.monoplay.data.Prefs

@Immutable
data class Palette(
    val bg: Color, val surface: Color, val raised: Color, val text: Color, val dim: Color, val line: Color,
    val accent: Color, val onAccent: Color, val light: Boolean,
)

@Immutable
class Ui(val colors: Palette, val corner: Int, val tv: Boolean, val wide: Boolean, val animations: Boolean) {
    val shape: Shape = RoundedCornerShape(corner.dp)
    val small: Shape = RoundedCornerShape((corner * 2 / 3).dp)
    val pill: Shape = if (corner == 0) RoundedCornerShape(0.dp) else RoundedCornerShape(50)
    val edge = if (tv) 32.dp else if (wide) 24.dp else 18.dp
}

val LocalUi = staticCompositionLocalOf<Ui> { error("Theme fehlt") }

fun basePalette(t: AppTheme, systemDark: Boolean): Palette {
    fun p(bg: Long, s: Long, r: Long, line: Long, dim: Long, text: Long = 0xFFFFFFFF, light: Boolean = false) =
        Palette(Color(bg), Color(s), Color(r), Color(text), Color(dim), Color(line), Color(text), Color(bg), light)
    return when (t) {
        AppTheme.BLACK -> p(0xFF000000, 0xFF101010, 0xFF1D1D1D, 0xFF2B2B2B, 0xFF9C9C9C)
        AppTheme.WHITE -> p(0xFFFFFFFF, 0xFFF3F3F3, 0xFFE6E6E6, 0xFFD9D9D9, 0xFF636363, 0xFF000000, true)
        AppTheme.GRAPHITE -> p(0xFF17181A, 0xFF212326, 0xFF2D3034, 0xFF3A3E43, 0xFFA3A8AE)
        AppTheme.MIDNIGHT -> p(0xFF070B18, 0xFF10172A, 0xFF1B2540, 0xFF293557, 0xFF98A4C4)
        AppTheme.FOREST -> p(0xFF06100C, 0xFF0E1C16, 0xFF172B22, 0xFF234033, 0xFF93AEA1)
        AppTheme.WINE -> p(0xFF12060A, 0xFF200E14, 0xFF321820, 0xFF4A2631, 0xFFBD9AA4)
        AppTheme.PLUM -> p(0xFF0E0815, 0xFF1A1126, 0xFF291C3B, 0xFF3C2B54, 0xFFAC9DC2)
        AppTheme.SYSTEM -> basePalette(if (systemDark) AppTheme.BLACK else AppTheme.WHITE, systemDark)
    }
}

fun accentColor(a: Accent, hue: Int, base: Palette): Color = when (a) {
    Accent.NEUTRAL -> base.text
    Accent.CUSTOM -> Color.hsv(hue.toFloat().coerceIn(0f, 360f), 0.62f, if (base.light) 0.72f else 0.97f)
    else -> Color(a.argb)
}

private val Manrope = FontFamily(
    Font(R.font.manrope_medium, FontWeight.Normal),
    Font(R.font.manrope_bold, FontWeight.Bold),
    Font(R.font.manrope_extrabold, FontWeight.ExtraBold),
)

object Type {
    val display = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, lineHeight = 34.sp, letterSpacing = (-0.03).em)
    val title = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 24.sp, letterSpacing = (-0.01).em)
    val item = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 20.sp)
    val body = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp)
    val small = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
}

/**
 * Fernbedienung: Solange der gewählte Eintrag im mittleren Bereich liegt, bleibt die Liste ruhig stehen.
 * Die Vorgabe von Android TV schiebt ihn immer an dieselbe Stelle und kann dabei hin und her pendeln.
 */
@OptIn(ExperimentalFoundationApi::class)
private object CalmScroll : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val top = containerSize * 0.2f
        val bottom = containerSize * 0.78f
        val end = offset + size
        return when {
            // Größer als der ruhige Bereich: nur sichtbar machen.
            size > bottom - top -> when {
                offset >= 0 && end <= containerSize -> 0f
                offset <= 0 && end >= containerSize -> 0f
                size > containerSize -> if (offset > 0) offset else end - containerSize
                offset < 0 -> offset
                else -> end - containerSize
            }
            offset < top -> offset - top
            end > bottom -> end - bottom
            else -> 0f
        }
    }
}

@Composable
fun MonoplayTheme(prefs: Prefs, tv: Boolean, wide: Boolean, weak: Boolean, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = remember(prefs.theme, prefs.accent, prefs.accentHue, dark) {
        val b = basePalette(prefs.theme, dark)
        val a = accentColor(prefs.accent, prefs.accentHue, b)
        b.copy(accent = a, onAccent = if (a.luminance() > 0.38f) Color.Black else Color.White)
    }
    val ui = remember(colors, prefs.corners, tv, wide, prefs.animations, weak) {
        Ui(colors, prefs.corners.dp, tv, wide, prefs.animations && !weak)
    }
    val scheme = remember(colors) {
        val s = if (colors.light) lightColorScheme() else darkColorScheme()
        s.copy(
            primary = colors.accent, onPrimary = colors.onAccent, background = colors.bg, onBackground = colors.text,
            surface = colors.bg, onSurface = colors.text, surfaceVariant = colors.raised, onSurfaceVariant = colors.dim,
            outline = colors.line,
        )
    }
    val d = LocalDensity.current
    val density = remember(d, prefs.textScale) { Density(d.density, d.fontScale * prefs.textScale / 100f) }
    @OptIn(ExperimentalFoundationApi::class)
    CompositionLocalProvider(
        LocalUi provides ui, LocalDensity provides density,
        LocalBringIntoViewSpec provides if (tv) CalmScroll else LocalBringIntoViewSpec.current,
    ) {
        MaterialTheme(colorScheme = scheme, typography = Typography(bodyLarge = Type.body), content = content)
    }
}
