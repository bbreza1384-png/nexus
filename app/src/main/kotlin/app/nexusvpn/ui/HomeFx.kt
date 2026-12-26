package app.nexusvpn.ui

import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import app.nexusvpn.design.Nexus
import app.nexusvpn.design.NexusIcon
import kotlin.math.*

private val Violet = Color(0xFFC53CFF)
private val Electric = Color(0xFF3A4BFF)
private val Cyan = Color(0xFF19CFFF)
private const val TAU = 6.2831855f

/** Animation seconds, read only while drawing. Stays still when system animations are off. */
@Composable
internal fun rememberSeconds(speed: Float = 1f): State<Float> {
    val rate by rememberUpdatedState(speed)
    val resolver = LocalContext.current.contentResolver
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        if (Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            time.floatValue += (now - last) / 1e9f * rate
            last = now
        }
    }
    return time
}

/** Tilted elliptical trails and orbiting particles. A negative [speed] runs them backwards. */
@Composable
internal fun OrbitRings(speed: Float, strength: Float, modifier: Modifier) {
    val time = rememberSeconds(speed)
    Canvas(modifier) {
        val t = time.value
        val r = size.minDimension / 2f
        val brush = Brush.linearGradient(listOf(Violet, Electric, Cyan))
        for (i in 0 until 4) {
            val w = r * (1.05f + i * 0.09f)
            val h = r * (0.30f + i * 0.07f)
            val dir = if (i % 2 == 0) 1f else -1f
            rotate(-18f + i * 11f + sin(t * 0.3f + i) * 6f) {
                val top = Offset(center.x - w, center.y - h)
                val oval = Size(w * 2, h * 2)
                drawOval(brush, top, oval, alpha = 0.22f * strength, style = Stroke(1.dp.toPx()))
                val start = (t * (40f + i * 17f) * dir + i * 90f) % 360f
                drawArc(brush, start, 85f, false, top, oval, 0.18f * strength, Stroke(8.dp.toPx(), cap = StrokeCap.Round))
                drawArc(brush, start, 85f, false, top, oval, 0.9f * strength, Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                val a = (start + if (dir > 0) 85f else 0f) * TAU / 360f
                drawCircle(Color.White, 2.5.dp.toPx(), Offset(center.x + cos(a) * w, center.y + sin(a) * h), alpha = strength)
            }
        }
    }
}

/** Multi-layer ambient light for the redesigned dashboard. */
@Composable
internal fun HomeAtmosphere(modifier: Modifier) {
    val time = rememberSeconds(0.55f)
    Spacer(modifier.drawWithCache {
        onDrawBehind {
            val t = time.value
            val w = size.width
            val h = size.height
            drawRect(Color(0xFF03041A))
            drawCircle(
                Brush.radialGradient(listOf(Violet.copy(alpha = 0.20f), Violet.copy(alpha = 0.045f), Color.Transparent)),
                w * 0.62f, Offset(w * (0.18f + 0.025f * sin(t * 0.4f)), h * 0.19f),
            )
            drawCircle(
                Brush.radialGradient(listOf(Cyan.copy(alpha = 0.13f), Cyan.copy(alpha = 0.025f), Color.Transparent)),
                w * 0.55f, Offset(w * (0.88f + 0.025f * cos(t * 0.32f)), h * 0.43f),
            )
            for (i in 0 until 34) {
                val x = ((i * 73f) % 997f) / 997f * w
                val y = ((i * 137f) % 991f) / 991f * h
                val pulse = 0.18f + 0.24f * (0.5f + 0.5f * sin(t * 1.2f + i))
                drawCircle(if (i % 3 == 0) Cyan else Violet, (if (i % 4 == 0) 1.5f else 0.8f).dp.toPx(), Offset(x, y), alpha = pulse)
            }
            val scanX = ((t * 0.035f) % 1.35f - 0.15f) * w
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Cyan.copy(alpha = 0.035f), Violet.copy(alpha = 0.055f), Color.Transparent), scanX - 70.dp.toPx(), scanX + 70.dp.toPx()), size = size)
        }
    })
}

/** Light beams and two slow waves behind the whole screen. */
@Composable
internal fun SkyFx(modifier: Modifier) {
    val time = rememberSeconds()
    Spacer(modifier.drawWithCache {
        val wave = Path()
        val beam = Brush.verticalGradient(listOf(Color.Transparent, Electric, Color.Transparent))
        onDrawBehind {
            val t = time.value
            for (i in 0 until 5) {
                val x = size.width * ((i * 0.23f + t * 0.012f * (1 + i % 2)) % 1f)
                drawRect(beam, Offset(x, 0f), Size((2 + i % 3).dp.toPx(), size.height * 0.6f), alpha = 0.10f + 0.08f * sin(t + i * 2f))
            }
            for (i in 0 until 2) {
                wave.reset()
                val base = size.height * (0.38f + i * 0.3f)
                for (s in 0..24) {
                    val x = size.width * s / 24f
                    val y = base + sin(s * 0.34f + t * (0.5f + i * 0.2f)) * 26.dp.toPx()
                    if (s == 0) wave.moveTo(x, y) else wave.lineTo(x, y)
                }
                val color = if (i == 0) Violet else Cyan
                drawPath(wave, color, alpha = 0.07f, style = Stroke(22.dp.toPx()))
                drawPath(wave, color, alpha = 0.22f, style = Stroke(1.dp.toPx()))
            }
        }
    })
}

/** Glass card with a waveform of the recent measurements. No measurements gives a flat line. */
@Composable
internal fun WaveStat(icon: String, color: Color, label: String, value: String, history: List<Float>, modifier: Modifier) {
    val p = Nexus.palette
    val shape = RoundedCornerShape(20.dp)
    val time = rememberSeconds()
    Column(
        modifier.fillMaxWidth().runningLight(20.dp, icon.length % 7 / 7f + label.length % 5 / 11f, color).clip(shape)
            .background(Brush.linearGradient(listOf(color.copy(alpha = 0.20f), p.glassStrong, p.glass)))
            .border(1.dp, Brush.verticalGradient(listOf(color.copy(alpha = 0.78f), color.copy(alpha = 0.18f))), shape)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(color.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
            NexusIcon(icon, tint = color, iconSize = 21.dp, strokeWidth = 2.5f)
        }
        Text(value, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr), maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = p.textSecondary, maxLines = 1)
        Spacer(Modifier.fillMaxWidth().height(27.dp).drawWithCache {
            val path = Path()
            onDrawBehind {
                val peak = history.maxOrNull()?.takeIf { it > 0f } ?: 1f
                path.reset()
                for (s in 0..32) {
                    val x = size.width * s / 32f
                    val level = if (history.isEmpty()) 0.14f + 0.08f * sin(s * 0.45f - time.value * 2f) else history[s * (history.size - 1) / 32] / peak
                    val y = size.height * 0.85f - level * size.height * (0.55f + 0.12f * sin(s * 0.7f - time.value * 3f))
                    if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(2.dp.toPx()))
                path.lineTo(size.width, size.height)
                path.lineTo(0f, size.height)
                path.close()
                drawPath(path, color, alpha = 0.2f)
            }
        })
    }
}

/** A light that travels around the selected server card. */
@Composable
internal fun Modifier.neonBorder(on: Boolean): Modifier {
    if (!on) return this
    val time = rememberSeconds()
    return drawWithContent {
        drawContent()
        val x = (time.value * 0.45f % 1f) * size.width * 2f
        val brush = Brush.linearGradient(
            listOf(Violet, Cyan, Color.White, Violet),
            Offset(x - size.width, 0f), Offset(x, size.height), TileMode.Repeated,
        )
        val round = CornerRadius(18.dp.toPx())
        drawRoundRect(brush, cornerRadius = round, alpha = 0.22f, style = Stroke(7.dp.toPx()))
        drawRoundRect(brush, cornerRadius = round, style = Stroke(2.dp.toPx()))
    }
}

/** Glowing planet edge with drifting particles. */
@Composable
internal fun Horizon(modifier: Modifier) {
    val time = rememberSeconds()
    Canvas(modifier.clipToBounds()) {
        val t = time.value
        val radius = size.width * 1.1f
        val c = Offset(size.width / 2f, size.height * 0.45f + radius)
        val brush = Brush.horizontalGradient(listOf(Violet, Electric, Cyan))
        val glow = 0.8f + 0.2f * sin(t * 1.4f)
        drawCircle(Color(0xFF070A2E), radius, c)
        for (i in 3 downTo 0) drawCircle(brush, radius, c, alpha = if (i == 0) 1f else 0.12f * glow, style = Stroke((2 + i * 8).dp.toPx()))
        for (i in 0 until 28) {
            val x = (i * 0.137f + t * 0.01f * (1 + i % 3)) % 1f
            val y = (i * 0.311f) % 1f
            drawCircle(if (i % 2 == 0) Cyan else Violet, (1 + i % 2).dp.toPx(), Offset(x * size.width, y * size.height), alpha = 0.3f + 0.3f * sin(t * 2f + i))
        }
    }
}

/** A faint light that slowly runs along the edge of a bar or card. [start] keeps neighbours out of step. */
@Composable
internal fun Modifier.runningLight(corner: Dp, start: Float = 0f, color: Color = Cyan): Modifier {
    val time = rememberSeconds()
    return drawWithCache {
        val edge = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(corner.toPx()))) }
        val measure = PathMeasure().apply { setPath(edge, false) }
        val length = measure.length
        val segment = Path()
        onDrawWithContent {
            drawContent()
            val from = ((time.value * 0.11f + start) % 1f) * length
            val span = length * 0.16f
            segment.reset()
            measure.getSegment(from, minOf(from + span, length), segment, true)
            if (from + span > length) measure.getSegment(0f, from + span - length, segment, true)
            drawPath(segment, color, alpha = 0.18f, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
            drawPath(segment, color, alpha = 0.75f, style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}
