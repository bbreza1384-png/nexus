package app.nexusvpn.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object NexusColors {
    val DeepNavy = Color(0xFF0A1128)
    val Graphite = Color(0xFF1B2233)
    val GraphiteLight = Color(0xFF2A3347)
    val ElectricBlue = Color(0xFF2F80FF)
    val Mist = Color(0xFFE8EDF7)
}

private val DarkScheme = darkColorScheme(
    primary = NexusColors.ElectricBlue,
    onPrimary = Color.White,
    background = NexusColors.DeepNavy,
    onBackground = NexusColors.Mist,
    surface = NexusColors.Graphite,
    onSurface = NexusColors.Mist,
    surfaceVariant = NexusColors.GraphiteLight,
    onSurfaceVariant = Color(0xFFB4BED3),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF1B63D6),
    onPrimary = Color.White,
    background = Color(0xFFF5F7FC),
    onBackground = NexusColors.DeepNavy,
    surface = Color.White,
    onSurface = NexusColors.DeepNavy,
    surfaceVariant = NexusColors.Mist,
    onSurfaceVariant = Color(0xFF47536B),
)

@Composable
fun NexusTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkScheme else LightScheme, content = content)
}
