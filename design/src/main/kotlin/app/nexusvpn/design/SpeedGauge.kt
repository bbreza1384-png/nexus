package app.nexusvpn.design

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

private const val START_ANGLE = 150f
private const val SWEEP = 240f

/** Dial with a needle. [fraction] is 0..1; [labels] are spread evenly along the arc. */
@Composable
fun SpeedGauge(fraction: Float, labels: List<String>, modifier: Modifier = Modifier) {
    val p = Nexus.palette
    val value by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(350), label = "gauge")
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = p.textSecondary)
    Canvas(modifier.aspectRatio(1.25f)) {
        val stroke = 18.dp.toPx()
        val radius = minOf(size.width / 2f, size.height / 1.55f) - stroke
        val center = Offset(size.width / 2f, radius + stroke)
        val topLeft = Offset(center.x - radius, center.y - radius)
        val arcSize = Size(radius * 2f, radius * 2f)
        val brush = Brush.horizontalGradient(listOf(p.accent, p.accentEnd), startX = topLeft.x, endX = topLeft.x + arcSize.width)
        drawArc(p.track, START_ANGLE, SWEEP, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        if (value > 0f) {
            drawArc(brush, START_ANGLE, SWEEP * value, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        fun point(angle: Float, r: Float): Offset {
            val a = Math.toRadians(angle.toDouble())
            return Offset(center.x + r * cos(a).toFloat(), center.y + r * sin(a).toFloat())
        }
        labels.forEachIndexed { i, text ->
            val angle = START_ANGLE + SWEEP * i / (labels.size - 1)
            val layout = measurer.measure(text, style)
            val at = point(angle, radius - stroke - 12.dp.toPx())
            drawText(layout, topLeft = Offset(at.x - layout.size.width / 2f, at.y - layout.size.height / 2f))
        }
        val needle = START_ANGLE + SWEEP * value
        drawLine(brush, center, point(needle, radius * 0.62f), strokeWidth = 7.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(p.accentSoft, 11.dp.toPx(), center)
        drawCircle(p.bgMid, 5.dp.toPx(), center)
    }
}
