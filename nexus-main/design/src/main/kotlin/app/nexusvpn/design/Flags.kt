package app.nexusvpn.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

private val DRAWN = setOf(
    "IR", "DE", "TR", "GB", "NL", "US", "FR", "IT", "FI", "SE", "NO", "DK", "CH",
    "AT", "PL", "RU", "AE", "JP", "BE", "IE", "ES", "UA",
)

/**
 * A rounded country flag. Common countries are drawn; other ISO codes fall back to the system flag emoji,
 * and an unknown country shows a globe.
 */
@Composable
fun FlagBadge(code: String?, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val shape = RoundedCornerShape(size * 0.28f)
    val box = modifier.size(size).clip(shape).border(1.dp, Color.White.copy(alpha = 0.18f), shape)
    when {
        code != null && code in DRAWN -> Canvas(box) { flag(code) }
        code != null -> Box(box.background(Nexus.palette.glassStrong), contentAlignment = Alignment.Center) {
            val emoji = code.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
            Text(emoji, fontSize = (size.value * 0.5f).sp)
        }
        else -> Box(box.background(Color(0xFF1A1D66)), contentAlignment = Alignment.Center) {
            NexusIcon(NexusIcons.Globe, tint = Color(0xFF9FB4FF), iconSize = size * 0.6f)
        }
    }
}

private fun DrawScope.horizontal(vararg colors: Long) {
    val h = size.height / colors.size
    colors.forEachIndexed { i, c -> drawRect(Color(c), Offset(0f, h * i), Size(size.width, h + 1f)) }
}

private fun DrawScope.vertical(vararg colors: Long) {
    val w = size.width / colors.size
    colors.forEachIndexed { i, c -> drawRect(Color(c), Offset(w * i, 0f), Size(w + 1f, size.height)) }
}

private fun DrawScope.nordic(field: Long, cross: Long, inner: Long? = null) {
    val w = size.width
    val h = size.height
    drawRect(Color(field))
    drawRect(Color(cross), Offset(w * 0.28f, 0f), Size(w * 0.18f, h))
    drawRect(Color(cross), Offset(0f, h * 0.41f), Size(w, h * 0.18f))
    if (inner != null) {
        drawRect(Color(inner), Offset(w * 0.33f, 0f), Size(w * 0.08f, h))
        drawRect(Color(inner), Offset(0f, h * 0.46f), Size(w, h * 0.08f))
    }
}

private fun DrawScope.star(center: Offset, radius: Float, color: Color) {
    val path = Path()
    for (i in 0 until 10) {
        val a = Math.toRadians(-90.0 + i * 36.0)
        val r = if (i % 2 == 0) radius else radius * 0.42f
        val x = center.x + r * cos(a).toFloat()
        val y = center.y + r * sin(a).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, color)
}

private fun DrawScope.flag(code: String) {
    val w = size.width
    val h = size.height
    val mid = Offset(w / 2f, h / 2f)
    val white = Color.White
    when (code) {
        "IR" -> {
            horizontal(0xFF239F40, 0xFFFFFFFF, 0xFFDA0000)
            // Simplified emblem.
            drawCircle(Color(0xFFDA0000), h * 0.11f, mid, style = Stroke(h * 0.035f))
            drawRect(Color(0xFFDA0000), Offset(mid.x - w * 0.018f, h * 0.37f), Size(w * 0.036f, h * 0.26f))
        }
        "DE" -> horizontal(0xFF000000, 0xFFDD0000, 0xFFFFCE00)
        "NL" -> horizontal(0xFFAE1C28, 0xFFFFFFFF, 0xFF21468B)
        "RU" -> horizontal(0xFFFFFFFF, 0xFF0039A6, 0xFFD52B1E)
        "AT" -> horizontal(0xFFED2939, 0xFFFFFFFF, 0xFFED2939)
        "PL" -> horizontal(0xFFFFFFFF, 0xFFDC143C)
        "UA" -> horizontal(0xFF0057B7, 0xFFFFD700)
        "ES" -> horizontal(0xFFAA151B, 0xFFF1BF00, 0xFFF1BF00, 0xFFAA151B)
        "FR" -> vertical(0xFF0055A4, 0xFFFFFFFF, 0xFFEF4135)
        "IT" -> vertical(0xFF009246, 0xFFFFFFFF, 0xFFCE2B37)
        "IE" -> vertical(0xFF169B62, 0xFFFFFFFF, 0xFFFF883E)
        "BE" -> vertical(0xFF000000, 0xFFFDDA24, 0xFFEF3340)
        "FI" -> nordic(0xFFFFFFFF, 0xFF003580)
        "SE" -> nordic(0xFF006AA7, 0xFFFECC00)
        "DK" -> nordic(0xFFC8102E, 0xFFFFFFFF)
        "NO" -> nordic(0xFFBA0C2F, 0xFFFFFFFF, 0xFF00205B)
        "CH" -> {
            drawRect(Color(0xFFDA291C))
            drawRect(white, Offset(w * 0.42f, h * 0.22f), Size(w * 0.16f, h * 0.56f))
            drawRect(white, Offset(w * 0.22f, h * 0.42f), Size(w * 0.56f, h * 0.16f))
        }
        "JP" -> {
            drawRect(white)
            drawCircle(Color(0xFFBC002D), h * 0.27f, mid)
        }
        "AE" -> {
            horizontal(0xFF00732F, 0xFFFFFFFF, 0xFF000000)
            drawRect(Color(0xFFFF0000), Offset.Zero, Size(w * 0.28f, h))
        }
        "TR" -> {
            drawRect(Color(0xFFE30A17))
            drawCircle(white, h * 0.25f, Offset(w * 0.40f, h * 0.5f))
            drawCircle(Color(0xFFE30A17), h * 0.20f, Offset(w * 0.47f, h * 0.5f))
            star(Offset(w * 0.69f, h * 0.5f), h * 0.13f, white)
        }
        "US" -> {
            for (i in 0 until 9) {
                drawRect(if (i % 2 == 0) Color(0xFFB22234) else white, Offset(0f, h * i / 9f), Size(w, h / 9f + 1f))
            }
            drawRect(Color(0xFF3C3B6E), Offset.Zero, Size(w * 0.55f, h * 5f / 9f))
            for (row in 0 until 3) for (col in 0 until 3) {
                drawCircle(white, h * 0.022f, Offset(w * (0.1f + col * 0.17f), h * (0.1f + row * 0.17f)))
            }
        }
        "GB" -> {
            drawRect(Color(0xFF012169))
            drawLine(white, Offset.Zero, Offset(w, h), h * 0.2f)
            drawLine(white, Offset(w, 0f), Offset(0f, h), h * 0.2f)
            drawLine(Color(0xFFC8102E), Offset.Zero, Offset(w, h), h * 0.08f)
            drawLine(Color(0xFFC8102E), Offset(w, 0f), Offset(0f, h), h * 0.08f)
            drawRect(white, Offset(w * 0.34f, 0f), Size(w * 0.32f, h))
            drawRect(white, Offset(0f, h * 0.34f), Size(w, h * 0.32f))
            drawRect(Color(0xFFC8102E), Offset(w * 0.41f, 0f), Size(w * 0.18f, h))
            drawRect(Color(0xFFC8102E), Offset(0f, h * 0.41f), Size(w, h * 0.18f))
        }
    }
}
