package app.nexusvpn.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Brand constants. */
object NexusColors {
    val DeepNavy = Color(0xFF0A1128)
    val Graphite = Color(0xFF1B2236)
    val ElectricBlue = Color(0xFF2F80FF)
}

/**
 * Every colour the UI uses. Screens read these through [Nexus.palette] instead of hard-coding colours,
 * so dark and light mode stay consistent.
 */
@Immutable
data class NexusPalette(
    val isDark: Boolean,
    val bgTop: Color,
    val bgMid: Color,
    val bgBottom: Color,
    val glowBlue: Color,
    val glowViolet: Color,
    val glowMagenta: Color,
    val glass: Color,
    val glassStrong: Color,
    val glassBorderTop: Color,
    val glassBorderBottom: Color,
    val border: Color,
    val track: Color,
    val navFillTop: Color,
    val navFillBottom: Color,
    val discTop: Color,
    val discBottom: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentEnd: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
)

private val DarkPalette = NexusPalette(
    isDark = true,
    bgTop = Color(0xFF050818),
    bgMid = Color(0xFF080D28),
    bgBottom = Color(0xFF100A38),
    glowBlue = Color(0xFF2B2BFF).copy(alpha = 0.30f),
    glowViolet = Color(0xFF5B2BE0).copy(alpha = 0.24f),
    glowMagenta = Color(0xFF7A2BFF).copy(alpha = 0.10f),
    glass = Color.White.copy(alpha = 0.045f),
    glassStrong = Color.White.copy(alpha = 0.085f),
    glassBorderTop = Color.White.copy(alpha = 0.20f),
    glassBorderBottom = Color.White.copy(alpha = 0.04f),
    border = Color.White.copy(alpha = 0.16f),
    track = Color.White.copy(alpha = 0.08f),
    navFillTop = Color(0xFF151B45).copy(alpha = 0.97f),
    navFillBottom = Color(0xFF0D1233).copy(alpha = 0.97f),
    discTop = Color(0xFF232478),
    discBottom = Color(0xFF0A0D33),
    accent = Color(0xFF3A2BFF),
    accentSoft = Color(0xFF8F93FF),
    accentEnd = Color(0xFF2F6BFF),
    success = Color(0xFF2DD4A7),
    warning = Color(0xFFFFC04D),
    danger = Color(0xFFFF5470),
    textPrimary = Color(0xFFEAF0FF),
    textSecondary = Color(0xFFA3B0CC),
    textTertiary = Color(0xFF6B7899),
)

private val LightPalette = NexusPalette(
    isDark = false,
    bgTop = Color(0xFFF6F8FF),
    bgMid = Color(0xFFEAF0FF),
    bgBottom = Color(0xFFEFE6FF),
    glowBlue = Color(0xFF2F80FF).copy(alpha = 0.20f),
    glowViolet = Color(0xFF7C3AED).copy(alpha = 0.14f),
    glowMagenta = Color(0xFFC026D3).copy(alpha = 0.08f),
    glass = Color.White.copy(alpha = 0.55f),
    glassStrong = Color.White.copy(alpha = 0.80f),
    glassBorderTop = Color.White.copy(alpha = 0.95f),
    glassBorderBottom = Color(0xFF2F4EA0).copy(alpha = 0.10f),
    border = Color(0xFF2F4EA0).copy(alpha = 0.22f),
    track = Color(0xFF2F4EA0).copy(alpha = 0.10f),
    navFillTop = Color.White.copy(alpha = 0.96f),
    navFillBottom = Color(0xFFF3F6FF).copy(alpha = 0.96f),
    discTop = Color(0xFF1C2A5A),
    discBottom = Color(0xFF0A1030),
    accent = Color(0xFF3A2BE0),
    accentSoft = Color(0xFF4A45F0),
    accentEnd = Color(0xFF2F6BFF),
    success = Color(0xFF0E9F7E),
    warning = Color(0xFFC98300),
    danger = Color(0xFFD93654),
    textPrimary = Color(0xFF0A1128),
    textSecondary = Color(0xFF47536B),
    textTertiary = Color(0xFF7B879F),
)

val LocalNexusPalette = staticCompositionLocalOf { DarkPalette }

object Nexus {
    val palette: NexusPalette
        @Composable @ReadOnlyComposable get() = LocalNexusPalette.current
}

/**
 * Swap this for a bundled font (for example Vazirmatn for Persian) by adding the font files to res/font
 * and building a FontFamily here. Nothing else needs to change.
 */
val NexusFontFamily: FontFamily = FontFamily.Default

// Letter spacing is always 0: any positive value breaks the joined letters of Persian script.
private val NexusTypography = Typography(
    displaySmall = TextStyle(fontFamily = NexusFontFamily, fontSize = 40.sp, lineHeight = 46.sp, fontWeight = FontWeight.Light, letterSpacing = 0.sp),
    headlineMedium = TextStyle(fontFamily = NexusFontFamily, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    headlineSmall = TextStyle(fontFamily = NexusFontFamily, fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleLarge = TextStyle(fontFamily = NexusFontFamily, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleMedium = TextStyle(fontFamily = NexusFontFamily, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    bodyLarge = TextStyle(fontFamily = NexusFontFamily, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
    bodyMedium = TextStyle(fontFamily = NexusFontFamily, fontSize = 14.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
    bodySmall = TextStyle(fontFamily = NexusFontFamily, fontSize = 12.sp, lineHeight = 19.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
    labelLarge = TextStyle(fontFamily = NexusFontFamily, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    labelMedium = TextStyle(fontFamily = NexusFontFamily, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    labelSmall = TextStyle(fontFamily = NexusFontFamily, fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
)

private val NexusShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun NexusTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val p = if (darkTheme) DarkPalette else LightPalette
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = p.accent,
            onPrimary = Color.White,
            secondary = p.accentEnd,
            background = p.bgMid,
            onBackground = p.textPrimary,
            surface = Color(0xFF111833),
            onSurface = p.textPrimary,
            surfaceVariant = Color(0xFF1B2447),
            onSurfaceVariant = p.textSecondary,
            outline = p.border,
            error = p.danger,
        )
    } else {
        lightColorScheme(
            primary = p.accent,
            onPrimary = Color.White,
            secondary = p.accentEnd,
            background = p.bgMid,
            onBackground = p.textPrimary,
            surface = Color.White,
            onSurface = p.textPrimary,
            surfaceVariant = Color(0xFFE4EBFF),
            onSurfaceVariant = p.textSecondary,
            outline = p.border,
            error = p.danger,
        )
    }
    CompositionLocalProvider(
        LocalNexusPalette provides p,
        LocalContentColor provides p.textPrimary,
    ) {
        MaterialTheme(colorScheme = scheme, typography = NexusTypography, shapes = NexusShapes, content = content)
    }
}
