package app.nexusvpn.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class OrbPhase { IDLE, WORKING, ONLINE, ERROR }

/**
 * The connect button. It is driven only by [phase], which the screen derives from the real engine state:
 * idle shows a calm ring, working shows a spinning arc, online shows a glowing ring with outward ripples,
 * error turns the ring red.
 */
@Composable
fun PowerOrb(
    phase: OrbPhase,
    enabled: Boolean,
    onClick: () -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    orbSize: Dp = 240.dp,
) {
    val p = Nexus.palette
    val iconTint by animateColorAsState(
        if (phase == OrbPhase.IDLE) Color(0xFFC6CBF5) else Color.White,
        tween(400),
        label = "orbIcon",
    )
    val online by animateFloatAsState(if (phase == OrbPhase.ONLINE) 1f else 0f, tween(700), label = "orbOnline")
    val working by animateFloatAsState(if (phase == OrbPhase.WORKING) 1f else 0f, tween(350), label = "orbWorking")

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.95f else 1f, spring(), label = "orbPress")

    val infinite = rememberInfiniteTransition(label = "orb")
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing)),
        label = "orbSpin",
    )
    val breathe by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "orbBreathe",
    )
    val ripple by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3200, easing = LinearEasing)),
        label = "orbRipple",
    )

    Box(
        modifier
            .size(orbSize)
            .graphicsLayer {
                scaleX = press
                scaleY = press
                alpha = if (enabled) 1f else 0.55f
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val base = size.minDimension / 2f
            val r = base * 0.76f
            val ringW = 7.dp.toPx()
            val live = 0.35f + 0.65f * online

            val violet = if (phase == OrbPhase.ERROR) p.danger else Color(0xFFD13BFF)
            val blue = if (phase == OrbPhase.ERROR) p.danger else Color(0xFF2A35FF)
            val cyan = if (phase == OrbPhase.ERROR) p.danger else Color(0xFF12C8FF)
            // Violet on the left, cyan on the right, closing on itself so there is no seam.
            val sweep = Brush.sweepGradient(
                0f to cyan, 0.25f to blue, 0.5f to violet, 0.75f to blue, 1f to cyan,
                center = c,
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(blue.copy(alpha = 0.45f * live + 0.1f * breathe * online), blue.copy(alpha = 0f)),
                    center = c,
                    radius = base,
                ),
                radius = base,
                center = c,
            )
            // Thin outer rim.
            drawCircle(color = blue.copy(alpha = 0.45f), radius = base * 0.92f, center = c, style = Stroke(1.dp.toPx()))

            if (online > 0.01f) {
                val t = ripple
                drawCircle(
                    color = cyan.copy(alpha = (1f - t) * 0.35f * online),
                    radius = r + (base - r) * t,
                    center = c,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }

            // Dark disc.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(p.discTop, p.discBottom),
                    center = Offset(c.x, c.y),
                    radius = r,
                ),
                radius = r,
                center = c,
            )

            if (working < 0.99f) {
                val a = (1f - working) * (0.55f + 0.45f * online)
                // Halo made of wider, fainter copies of the ring.
                for (i in 3 downTo 1) {
                    drawCircle(sweep, r, c, alpha = a * 0.14f, style = Stroke(ringW + i * 5.dp.toPx()))
                }
                drawCircle(sweep, r, c, alpha = a, style = Stroke(ringW))
                drawCircle(Color.White.copy(alpha = 0.55f * a), r - ringW * 0.25f, c, style = Stroke(1.dp.toPx()))
            }
            if (working > 0.01f) {
                drawCircle(color = p.track, radius = r, center = c, style = Stroke(width = ringW))
                rotate(degrees = spin, pivot = c) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            0f to violet.copy(alpha = 0f),
                            0.75f to cyan.copy(alpha = working),
                            center = c,
                        ),
                        startAngle = 0f,
                        sweepAngle = 270f,
                        useCenter = false,
                        topLeft = Offset(c.x - r, c.y - r),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(width = ringW, cap = StrokeCap.Round),
                    )
                }
            }
            drawCircle(color = blue.copy(alpha = 0.35f), radius = r * 0.80f, center = c, style = Stroke(1.dp.toPx()))
        }
        Box(
            Modifier
                .size(orbSize * 0.66f)
                .clip(CircleShape)
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            NexusIcon(NexusIcons.Power, tint = iconTint, iconSize = orbSize * 0.25f, strokeWidth = 2.4f)
        }
    }
}
