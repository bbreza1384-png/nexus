package app.nexusvpn.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.nexusvpn.R
import app.nexusvpn.design.OrbPhase
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val W = 841f
private const val H = 651f
// How far the status line below is allowed to sit on top of the artwork.
private const val OVERLAP = 168f
private const val TOP = 215f

// City lights of the artwork, in the pixels of the original design.
private val CITIES = listOf(
    Offset(143f, 337f), Offset(212f, 450f), Offset(230f, 523f), Offset(431f, 322f),
    Offset(522f, 398f), Offset(688f, 377f), Offset(716f, 336f), Offset(773f, 534f),
)

/** The designed map and power button, with faint moving lights that follow the connection state. */
@Composable
internal fun MockHero(phase: OrbPhase, enabled: Boolean, description: String, onClick: () -> Unit) {
    val saturation by animateFloatAsState(
        if (phase == OrbPhase.ONLINE) 1f else if (phase == OrbPhase.WORKING) 0.8f else 0.35f,
        tween(700),
        label = "saturation",
    )
    val time = rememberSeconds(if (phase == OrbPhase.WORKING) 2.6f else if (phase == OrbPhase.ONLINE) 1f else 0.4f)
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val art = measurable.measure(constraints)
                val overlap = (art.width * OVERLAP / W).roundToInt()
                layout(art.width, art.height - overlap) { art.place(0, 0) }
            }
            .aspectRatio(W / H),
    ) {
        Image(
            painterResource(R.drawable.mock_hero),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.FillBounds,
            colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(saturation) }),
        )
        Canvas(Modifier.fillMaxSize()) {
            val t = time.value
            val s = size.width / W
            val center = Offset(421f * s, (570f - TOP) * s)
            val accent = if (phase == OrbPhase.ERROR) Color(0xFFFF4D6D) else Color(0xFF7DEBFF)

            CITIES.forEachIndexed { i, c ->
                val wave = sin(t * (0.8f + i % 3 * 0.25f) + i * 1.9f)
                if (wave > 0f) glow(Offset(c.x * s, (c.y - TOP) * s), 16f * s, accent, wave * wave * 0.8f)
            }

            val breathe = 0.5f + 0.5f * sin(t * 1.6f)
            drawCircle(accent, 118f * s, center, alpha = 0.06f + 0.12f * breathe, style = Stroke(10f * s))

            val r = 157f * s
            for (i in 0 until 2) {
                drawArc(
                    Color.White, t * 38f + i * 180f, 34f, false,
                    Offset(center.x - r, center.y - r), Size(r * 2, r * 2),
                    alpha = 0.55f, style = Stroke(3f * s, cap = StrokeCap.Round),
                )
            }

            val orbit = Offset(center.x, center.y + 25f * s)
            rotate(-11f, orbit) {
                for (i in 0 until 2) {
                    val head = t * 0.9f + i * PI.toFloat()
                    for (k in 0 until 9) {
                        val a = head - k * 0.055f
                        val at = Offset(orbit.x + cos(a) * 283f * s, orbit.y + sin(a) * 70f * s)
                        glow(at, (13f - k) * s, accent, 0.9f - k * 0.09f)
                    }
                }
            }
        }
        val button = maxWidth * (230f / W)
        Box(
            Modifier
                .offset(x = maxWidth * (421f / W) - button / 2, y = maxWidth * ((570f - TOP) / W) - button / 2)
                .size(button)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .semantics { contentDescription = description },
        )
    }
}

private fun DrawScope.glow(at: Offset, radius: Float, color: Color, alpha: Float) {
    if (alpha <= 0.02f || radius <= 0f) return
    drawCircle(
        Brush.radialGradient(
            listOf(Color.White.copy(alpha = alpha), color.copy(alpha = alpha * 0.5f), Color.Transparent),
            center = at,
            radius = radius,
        ),
        radius,
        at,
    )
}
