package app.nexusvpn.ui

import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
        for (i in 0 until 5) {
            val w = r * (1.02f + i * 0.105f)
            val h = r * (0.27f + i * 0.065f)
            val dir = if (i % 2 == 0) 1f else -1f
            rotate(-24f + i * 12f + sin(t * (0.24f + i * 0.025f) + i) * (5f + i)) {
                val top = Offset(center.x - w, center.y - h)
                val oval = Size(w * 2, h * 2)
                drawOval(brush, top, oval, alpha = 0.22f * strength, style = Stroke(1.dp.toPx()))
                val start = (t * (34f + i * 21f) * dir + i * 73f) % 360f
                drawArc(brush, start, 85f, false, top, oval, 0.18f * strength, Stroke(8.dp.toPx(), cap = StrokeCap.Round))
                drawArc(brush, start, 85f, false, top, oval, 0.9f * strength, Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                val a = (start + if (dir > 0) 85f else 0f) * TAU / 360f
                drawCircle(Color.White, 2.5.dp.toPx(), Offset(center.x + cos(a) * w, center.y + sin(a) * h), alpha = strength)
            }
        }
    }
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
    val shape = RoundedCornerShape(24.dp)
    val time = rememberSeconds()
    Column(
        modifier.clip(shape).background(Brush.verticalGradient(listOf(p.glass, color.copy(alpha = 0.16f))))
            .border(1.dp, color.copy(alpha = 0.48f), shape).padding(top = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        NexusIcon(icon, tint = color, iconSize = 26.dp, strokeWidth = 2.6f)
        Text(value, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr), maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = p.textSecondary, maxLines = 1)
        Spacer(Modifier.fillMaxWidth().height(34.dp).drawWithCache {
            val path = Path()
            onDrawBehind {
                val peak = history.maxOrNull()?.takeIf { it > 0f } ?: 1f
                path.reset()
                for (s in 0..32) {
                    val x = size.width * s / 32f
                    val level = if (history.isEmpty()) 0f else history[s * (history.size - 1) / 32] / peak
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
        val round = CornerRadius(24.dp.toPx())
        drawRoundRect(brush, cornerRadius = round, alpha = 0.16f, style = Stroke(10.dp.toPx()))
        drawRoundRect(brush, cornerRadius = round, alpha = 0.9f, style = Stroke(1.5.dp.toPx()))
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
        for (i in 4 downTo 0) drawCircle(brush, radius, c, alpha = if (i == 0) 0.92f else 0.075f * glow, style = Stroke((1.5f + i * 6f).dp.toPx()))
        for (i in 0 until 42) {
            val x = (i * 0.137f + t * 0.009f * (1 + i % 4)) % 1f
            val y = (i * 0.311f + sin(t * 0.22f + i) * 0.018f) % 1f
            val pulse = 0.22f + 0.34f * abs(sin(t * (1.2f + i % 3) + i))
            drawCircle(if (i % 3 == 0) Color.White else if (i % 2 == 0) Cyan else Violet, (0.8f + i % 3 * 0.55f).dp.toPx(), Offset(x * size.width, y * size.height), alpha = pulse)
        }
    }
}
