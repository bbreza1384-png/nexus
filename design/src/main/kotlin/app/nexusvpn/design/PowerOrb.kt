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
    val ring by animateColorAsState(
        when (phase) {
            OrbPhase.IDLE -> p.accent.copy(alpha = 0.6f)
            OrbPhase.WORKING -> p.accentSoft
            OrbPhase.ONLINE -> p.accentEnd
            OrbPhase.ERROR -> p.danger
        },
        tween(500),
        label = "orbRing",
    )
    val iconTint by animateColorAsState(
        if (phase == OrbPhase.IDLE) Color(0xFFB4C2E8) else Color.White,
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
            val r = base * 0.60f
            val ringW = 5.dp.toPx()

            // Outer glow. It breathes only while online.
            val glowAlpha = 0.16f + 0.14f * online + 0.08f * breathe * online
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(ring.copy(alpha = glowAlpha), ring.copy(alpha = 0f)),
                    center = c,
                    radius = base,
                ),
                radius = base,
                center = c,
            )

            // Two ripples expanding outward while online.
            if (online > 0.01f) {
                for (i in 0..1) {
                    val t = (ripple + i * 0.5f) % 1f
                    drawCircle(
                        color = ring.copy(alpha = (1f - t) * 0.30f * online),
                        radius = r + (base - r) * t,
                        center = c,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            }

            // Track.
            drawCircle(color = p.track, radius = r, center = c, style = Stroke(width = ringW))

            // Static ring when not working, spinning comet arc while working.
            if (working < 0.99f) {
                drawCircle(
                    color = ring.copy(alpha = 1f - working),
                    radius = r,
                    center = c,
                    style = Stroke(width = ringW),
                )
                if (online > 0.01f) {
                    drawCircle(
                        color = ring.copy(alpha = 0.22f * online),
                        radius = r,
                        center = c,
                        style = Stroke(width = ringW * 3f),
                    )
                }
            }
            if (working > 0.01f) {
                rotate(degrees = spin, pivot = c) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            0f to ring.copy(alpha = 0f),
                            0.75f to ring.copy(alpha = working),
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

            // Jewel disc.
            val dr = r * 0.84f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(p.discTop, p.discBottom),
                    center = Offset(c.x, c.y - dr * 0.35f),
                    radius = dr * 1.5f,
                ),
                radius = dr,
                center = c,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(ring.copy(alpha = 0.38f * online), ring.copy(alpha = 0f)),
                    center = c,
                    radius = dr,
                ),
                radius = dr,
                center = c,
            )
            val inset = 3.dp.toPx()
            drawArc(
                color = Color.White.copy(alpha = 0.12f),
                startAngle = 200f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(c.x - dr + inset, c.y - dr + inset),
                size = Size(dr * 2f - inset * 2f, dr * 2f - inset * 2f),
                style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        Box(
            Modifier
                .size(orbSize * 0.52f)
                .clip(CircleShape)
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            NexusIcon(NexusIcons.Power, tint = iconTint, iconSize = orbSize * 0.2f, strokeWidth = 2.2f)
        }
    }
}
