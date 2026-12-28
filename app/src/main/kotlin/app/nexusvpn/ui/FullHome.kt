package app.nexusvpn.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.nexusvpn.R
import app.nexusvpn.design.FlagBadge
import app.nexusvpn.design.OrbPhase
import kotlin.math.sin

internal class HomeServer(val name: String, val country: String?, val detail: String, val ms: Long?, val onClick: () -> Unit)

// The design is 841 wide; its first 68 pixels were the phone's own status bar.
private const val WIDTH = 841f
private const val TOP = 68f
private const val HEIGHT = 1802f

/** Places content using the pixels of the original design. */
private class Design(val unit: Dp) {
    fun at(x: Float, y: Float, w: Float, h: Float): Modifier =
        Modifier.offset(unit * x, unit * (y - TOP)).size(unit * w, unit * h)
}

@Composable
private fun Design.Label(
    text: String, x: Float, y: Float, w: Float, px: Float,
    color: Color = Color.White, bold: Boolean = true, center: Boolean = false, lines: Int = 1,
) {
    val size = with(LocalDensity.current) { (unit * px).toSp() }
    Box(at(x, y - px, w, px * 2f * lines), contentAlignment = if (center) Alignment.Center else Alignment.CenterStart) {
        Text(
            text,
            color = color,
            maxLines = lines,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (center) TextAlign.Center else TextAlign.Start,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = size,
                lineHeight = size * 1.25f,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                textDirection = TextDirection.Content,
            ),
        )
    }
}

@Composable
private fun Design.Tap(x: Float, y: Float, w: Float, h: Float, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        at(x, y, w, h)
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled, onClick = onClick)
            .semantics { contentDescription = description },
    )
}

@Composable
internal fun FullHome(
    phase: OrbPhase,
    enabled: Boolean,
    buttonText: String,
    status: String,
    statusColor: Color,
    line: String,
    values: List<String>,
    histories: List<List<Float>>,
    servers: List<HomeServer>,
    onPower: () -> Unit,
    onStatus: () -> Unit,
    onMenu: () -> Unit,
    onServers: () -> Unit,
    onSettings: () -> Unit,
) {
    val time = rememberSeconds(if (phase == OrbPhase.WORKING) 2.6f else if (phase == OrbPhase.ONLINE) 1f else 0.4f)
    val waveTime = rememberSeconds()
    Box(Modifier.fillMaxSize().background(Color(0xFF010216))) {
        Image(painterResource(R.drawable.mock_backdrop), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.6f)
        // The picture must not be mirrored in right-to-left languages.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), contentAlignment = Alignment.TopCenter) {
                val unit = minOf(maxWidth / WIDTH, maxHeight / HEIGHT)
                val design = Design(unit)
                Box(Modifier.size(unit * WIDTH, unit * HEIGHT)) {
                    Image(painterResource(R.drawable.mock_screen), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    Canvas(Modifier.fillMaxSize()) {
                        val s = size.width / WIDTH
                        heroLights(time.value, s, TOP, phase)
                        val cards = listOf(
                            Triple(42f, 278f, Color(0xFFC53CFF)),
                            Triple(310f, 534f, Color(0xFF2B8CFF)),
                            Triple(568f, 800f, Color(0xFF19CFFF)),
                        )
                        cards.forEachIndexed { i, (from, to, color) ->
                            val history = histories[i]
                            val peak = history.maxOrNull()?.takeIf { it > 0f } ?: 1f
                            val path = Path()
                            for (k in 0..32) {
                                val value = if (history.isEmpty()) 0.25f else history[k * (history.size - 1) / 32] / peak
                                val wave = sin(k * 0.45f - waveTime.value * 2.5f + i)
                                val x = (from + (to - from) * k / 32f) * s
                                val y = (1048f - TOP - value * 30f - wave * 9f) * s
                                if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(path, color, style = Stroke(3f * s))
                            path.lineTo(to * s, (1064f - TOP) * s)
                            path.lineTo(from * s, (1064f - TOP) * s)
                            path.close()
                            drawPath(path, color, alpha = 0.22f)
                        }
                        drawCircle(statusColor, 13f * s, Offset(322f * s, (758f - TOP) * s))
                        servers.forEachIndexed { i, server ->
                            val base = floatArrayOf(1313f, 1448f, 1560f)[i]
                            val bars = when {
                                server.ms == null -> 0
                                server.ms < 150 -> 4
                                server.ms < 300 -> 3
                                server.ms < 600 -> 2
                                else -> 1
                            }
                            for (b in 0 until 4) {
                                val h = 16f + b * 8f
                                drawRect(
                                    if (b < bars) Color(0xFF2CF25A) else Color.White.copy(alpha = 0.18f),
                                    Offset((674f + b * 12f) * s, (base - h - TOP) * s),
                                    androidx.compose.ui.geometry.Size(8f * s, h * s),
                                )
                            }
                        }
                    }

                    design.Label(status, 346f, 758f, 230f, 33f, color = statusColor)
                    design.Label(line, 388f, 824f, 420f, if (line.length > 12) 19f else 27f, bold = false, lines = 2)
                    values.forEachIndexed { i, v ->
                        design.Label(v, floatArrayOf(40f, 300f, 560f)[i], 962f, 244f, 31f, center = true)
                    }

                    servers.forEachIndexed { i, server ->
                        val top = floatArrayOf(1232f, 1384f, 1496f)[i]
                        val height = floatArrayOf(122f, 95f, 93f)[i]
                        val picture = when (server.country?.uppercase()) {
                            "NL" -> R.drawable.mock_nl to 298f / 116f
                            "US" -> R.drawable.mock_us to 177f / 92f
                            "DE" -> R.drawable.mock_de to 177f / 92f
                            else -> null
                        }
                        if (picture != null) {
                            val width = height * picture.second
                            Image(
                                painterResource(picture.first), null,
                                design.at(662f - width, top, width, height),
                                contentScale = ContentScale.FillBounds,
                            )
                        }
                        val flag = if (i == 0) 78f else 66f
                        val middle = floatArrayOf(1292f, 1431f, 1542f)[i]
                        Box(design.at((if (i == 0) 116f else 108f) - flag / 2, middle - flag / 2, flag, flag), contentAlignment = Alignment.Center) {
                            FlagBadge(server.country, Modifier.clip(CircleShape), size = unit * flag)
                        }
                        val x = if (i == 0) 198f else 181f
                        design.Label(server.name, x, floatArrayOf(1273f, 1416f, 1529f)[i], 440f, if (i == 0) 31f else 27f)
                        val detail = server.ms?.let { server.detail + "  •  " + it + " ms" } ?: server.detail
                        design.Label(detail, x, floatArrayOf(1314f, 1450f, 1562f)[i], 440f, 21f, color = Color(0xFFC9A8FF), bold = false)
                        design.Tap(30f, top, 780f, height, server.name, onClick = server.onClick)
                    }

                    design.Tap(20f, 86f, 90f, 80f, "Menu", onClick = onMenu)
                    design.Tap(296f, 445f, 250f, 250f, buttonText, enabled, onPower)
                    design.Tap(255f, 722f, 333f, 72f, status, onClick = onStatus)
                    design.Tap(22f, 1117f, 790f, 90f, "Servers", onClick = onServers)
                    design.Tap(300f, 1712f, 240f, 130f, "Servers", onClick = onServers)
                    design.Tap(560f, 1712f, 250f, 130f, "Settings", onClick = onSettings)
                }
            }
        }
    }
}
