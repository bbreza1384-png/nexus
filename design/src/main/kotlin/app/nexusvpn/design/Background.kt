package app.nexusvpn.design

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

private class Star(val x: Float, val y: Float, val radius: Float, val alpha: Float, val phase: Float)

private fun buildStars(count: Int): List<Star> {
    val rnd = Random(20260)
    return List(count) {
        Star(
            x = rnd.nextFloat(),
            y = rnd.nextFloat(),
            radius = 0.5f + rnd.nextFloat() * 1.1f,
            alpha = 0.25f + rnd.nextFloat() * 0.55f,
            phase = rnd.nextFloat(),
        )
    }
}

/** The galaxy backdrop: a deep navy-to-indigo gradient, soft blue and violet nebula glows, and a slowly twinkling star field. */
@Composable
fun NexusBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val p = Nexus.palette
    val stars = remember { buildStars(72) }
    val transition = rememberInfiniteTransition(label = "galaxy")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing)),
        label = "twinkle",
    )
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(14000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "drift",
    )
    Box(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(p.bgTop, p.bgMid, p.bgBottom)))
            .drawBehind {
                val w = size.width
                val h = size.height
                // Nebula glows. They drift very slowly so the background feels alive without distracting.
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(p.glowBlue, p.glowBlue.copy(alpha = 0f)),
                        center = Offset(w * (0.88f - 0.06f * drift), h * 0.06f),
                        radius = w * 0.95f,
                    ),
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(p.glowViolet, p.glowViolet.copy(alpha = 0f)),
                        center = Offset(w * 0.05f, h * (0.62f + 0.05f * drift)),
                        radius = w * 1.05f,
                    ),
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(p.glowMagenta, p.glowMagenta.copy(alpha = 0f)),
                        center = Offset(w * 0.95f, h * 0.95f),
                        radius = w * 0.9f,
                    ),
                )
                if (p.isDark) {
                    for (s in stars) {
                        val twinkle = 0.65f + 0.35f * sin(2.0 * PI * (phase + s.phase)).toFloat()
                        drawCircle(
                            color = Color.White.copy(alpha = s.alpha * twinkle),
                            radius = s.radius * density,
                            center = Offset(s.x * w, s.y * h),
                        )
                    }
                }
            },
        content = content,
    )
}
