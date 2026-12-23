package app.nexusvpn.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** Deep navy gradient with two soft blue glows. Static, so it costs no battery. */
@Composable
fun NexusBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val p = Nexus.palette
    Box(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(p.bgTop, p.bgMid, p.bgBottom)))
            .drawBehind {
                fun glow(center: Offset, radius: Float, color: Color) {
                    drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), center, radius), radius, center)
                }
                glow(Offset(size.width * 0.95f, size.height * 0.08f), size.width * 0.75f, p.glowBlue)
                glow(Offset(0f, size.height * 0.92f), size.width * 0.85f, p.glowViolet)
            },
        content = content,
    )
}
