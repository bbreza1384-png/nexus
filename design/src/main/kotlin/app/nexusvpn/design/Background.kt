package app.nexusvpn.design

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sin
import kotlin.random.Random

private class Star(
    val x: Float,
    val y: Float,
    val radius: Float,
    val alpha: Float,
    val phase: Float,
    val speed: Int,
    val color: Color,
)

private val StarTints = listOf(
    Color(0xFFFFFFFF),
    Color(0xFFFFFFFF),
    Color(0xFFBFD4FF),
    Color(0xFFD9C8FF),
    Color(0xFFFFE6C8),
)

/** Approximate gaussian in -1..1 (sum of uniforms), used to crowd stars into the Milky Way band. */
private fun Random.soft(): Float = ((nextFloat() + nextFloat() + nextFloat()) / 3f - 0.5f) * 2f

/**
 * The Milky Way runs corner to corner through the centre of the screen: y = 0.75 - 0.5 * x in unit coordinates.
 * [bandShare] of the stars are placed around that line, the rest are scattered everywhere.
 */
private fun buildStars(count: Int, seed: Int, minR: Float, maxR: Float, minA: Float, maxA: Float, bandShare: Float, speeds: Int): List<Star> {
    val rnd = Random(seed)
    return List(count) {
        val inBand = rnd.nextFloat() < bandShare
        val x = rnd.nextFloat()
        val y = if (inBand) (0.75f - 0.5f * x + rnd.soft() * 0.10f).coerceIn(0f, 1f) else rnd.nextFloat()
        Star(
            x = x,
            y = y,
            radius = minR + rnd.nextFloat() * (maxR - minR),
            alpha = minA + rnd.nextFloat() * (maxA - minA),
            phase = rnd.nextFloat(),
            speed = 1 + rnd.nextInt(speeds),
            color = StarTints[rnd.nextInt(StarTints.size)],
        )
    }
}

private fun DrawScope.blob(center: Offset, rx: Float, ry: Float, color: Color) {
    scale(scaleX = 1f, scaleY = ry / rx, pivot = center) {
        drawCircle(
            brush = Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center = center, radius = rx),
            radius = rx,
            center = center,
        )
    }
}

/**
 * The galaxy backdrop. Layers, back to front:
 * 1. deep navy to indigo gradient
 * 2. nebula clouds (blue, violet, magenta, teal)
 * 3. a diagonal Milky Way band with a dusty core
 * 4. a dense field of fine stars, crowded into the band
 * 5. a separate animated layer with glowing stars, four-point sparkles and a rare shooting star
 *
 * Layers 1 to 4 never change, so they are drawn once. Only layer 5 is redrawn while animating.
 */
@Composable
fun NexusBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val p = Nexus.palette
    val fine = remember { buildStars(230, 11, 0.35f, 0.85f, 0.18f, 0.55f, 0.55f, 1) }
    val glowing = remember { buildStars(46, 23, 0.9f, 1.5f, 0.45f, 0.9f, 0.45f, 3) }
    val sparkles = remember { buildStars(7, 37, 1.6f, 2.2f, 0.8f, 1f, 0.3f, 2) }

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(p.bgTop, p.bgMid, p.bgBottom)))
                .drawBehind {
                    val w = size.width
                    val h = size.height
                    val c = Offset(w / 2f, h / 2f)

                    // Nebula clouds.
                    blob(Offset(w * 0.92f, h * 0.05f), w * 1.0f, h * 0.30f, p.glowBlue)
                    blob(Offset(w * 0.02f, h * 0.58f), w * 1.1f, h * 0.34f, p.glowViolet)
                    blob(Offset(w * 0.98f, h * 0.92f), w * 0.95f, h * 0.22f, p.glowMagenta)
                    if (p.isDark) {
                        blob(Offset(w * 0.30f, h * 0.18f), w * 0.70f, h * 0.12f, Color(0xFF22D3EE).copy(alpha = 0.07f))
                        blob(Offset(w * 0.75f, h * 0.55f), w * 0.60f, h * 0.10f, Color(0xFFA855F7).copy(alpha = 0.10f))
                    }

                    // Milky Way band.
                    val angle = Math.toDegrees(atan2(-0.5 * h, w.toDouble())).toFloat()
                    val half = h * 0.14f
                    val dust = if (p.isDark) Color(0xFF9DB4FF) else Color(0xFF6F8CE8)
                    val core = if (p.isDark) Color(0xFFC4A8FF) else Color(0xFF9B7BEA)
                    rotate(angle, pivot = c) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to dust.copy(alpha = 0f),
                                0.30f to dust.copy(alpha = if (p.isDark) 0.07f else 0.05f),
                                0.50f to core.copy(alpha = if (p.isDark) 0.13f else 0.08f),
                                0.70f to dust.copy(alpha = if (p.isDark) 0.07f else 0.05f),
                                1f to dust.copy(alpha = 0f),
                                startY = c.y - half,
                                endY = c.y + half,
                            ),
                            topLeft = Offset(-w, c.y - half),
                            size = Size(w * 3f, half * 2f),
                        )
                        // A dark dust lane through the middle of the band gives it depth.
                        if (p.isDark) {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0f to p.bgMid.copy(alpha = 0f),
                                    0.5f to p.bgMid.copy(alpha = 0.35f),
                                    1f to p.bgMid.copy(alpha = 0f),
                                    startY = c.y - half * 0.28f,
                                    endY = c.y + half * 0.28f,
                                ),
                                topLeft = Offset(-w, c.y - half * 0.28f),
                                size = Size(w * 3f, half * 0.56f),
                            )
                        }
                    }

                    // Fine star field.
                    if (p.isDark) {
                        for (s in fine) {
                            drawCircle(
                                color = s.color.copy(alpha = s.alpha),
                                radius = s.radius * density,
                                center = Offset(s.x * w, s.y * h),
                            )
                        }
                    }
                },
        )
        if (p.isDark) {
            val transition = rememberInfiniteTransition(label = "galaxy")
            val phase by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing)),
                label = "twinkle",
            )
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val tau = (2.0 * PI)

                for (s in glowing) {
                    val t = 0.55f + 0.45f * sin(tau * (phase * s.speed + s.phase)).toFloat()
                    val center = Offset(s.x * w, s.y * h)
                    val r = s.radius * density
                    drawCircle(s.color.copy(alpha = s.alpha * t * 0.12f), r * 4.2f, center)
                    drawCircle(s.color.copy(alpha = s.alpha * t * 0.22f), r * 2.2f, center)
                    drawCircle(s.color.copy(alpha = s.alpha * t), r, center)
                }

                for (s in sparkles) {
                    val t = 0.5f + 0.5f * sin(tau * (phase * s.speed + s.phase)).toFloat()
                    val center = Offset(s.x * w, s.y * h)
                    val r = s.radius * density
                    val arm = r * (4f + 5f * t)
                    val a = s.alpha * (0.45f + 0.55f * t)
                    drawCircle(s.color.copy(alpha = a * 0.16f), r * 5f, center)
                    drawCircle(s.color.copy(alpha = a), r, center)
                    drawLine(
                        brush = Brush.horizontalGradient(
                            listOf(s.color.copy(alpha = 0f), s.color.copy(alpha = a), s.color.copy(alpha = 0f)),
                            startX = center.x - arm,
                            endX = center.x + arm,
                        ),
                        start = Offset(center.x - arm, center.y),
                        end = Offset(center.x + arm, center.y),
                        strokeWidth = 1.2f * density,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        brush = Brush.verticalGradient(
                            listOf(s.color.copy(alpha = 0f), s.color.copy(alpha = a), s.color.copy(alpha = 0f)),
                            startY = center.y - arm,
                            endY = center.y + arm,
                        ),
                        start = Offset(center.x, center.y - arm),
                        end = Offset(center.x, center.y + arm),
                        strokeWidth = 1.2f * density,
                        cap = StrokeCap.Round,
                    )
                }

                // Two rare shooting stars per 24 second cycle.
                for (window in listOf(0.14f, 0.63f)) {
                    val t = (phase - window) / 0.035f
                    if (t in 0f..1f) {
                        val head = Offset(w * (0.88f - 0.55f * t), h * (0.06f + 0.20f * t))
                        val tail = Offset(head.x + w * 0.16f, head.y - h * 0.055f)
                        val fade = sin(PI * t).toFloat()
                        drawLine(
                            brush = Brush.linearGradient(
                                listOf(Color.White.copy(alpha = 0.9f * fade), Color.White.copy(alpha = 0f)),
                                start = head,
                                end = tail,
                            ),
                            start = head,
                            end = tail,
                            strokeWidth = 1.6f * density,
                            cap = StrokeCap.Round,
                        )
                        drawCircle(Color.White.copy(alpha = fade), 1.6f * density, head)
                    }
                }
            }
        }
        content()
    }
}
