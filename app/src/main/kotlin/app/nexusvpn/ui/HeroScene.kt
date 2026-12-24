package app.nexusvpn.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.nexusvpn.design.OrbPhase
import kotlin.math.abs
import kotlin.math.sin

/** The world as dots: '#' is land. */
private val WORLD = listOf(
    "................................##..................................................",
    "............................##########..............................................",
    ".............................#########........................##########............",
    "............############.....########...........#........######################.....",
    "....######################...#######.........######################################.",
    "...########################..#####.........#######################################..",
    "...###..####################...............#####################################....",
    "...........##################............#..###################################.....",
    "............#################............##################################.........",
    ".............###############.............#################################..........",
    ".............#############..............###.#############################...........",
    ".............#############..............##...#.##########################.#.........",
    "..............###########...............#####.....####################...#..........",
    "...............#########...............##########.####################..............",
    "................####..#...............###############################...............",
    ".................##...................#################..###########................",
    "..................##..................#################....###.#####................",
    "....................##................################.....##...###.................",
    "..........................##...........###############..........#.#.................",
    ".......................######...........#############.............##................",
    ".......................#######..............#########............#####..............",
    ".......................#########............########..............#######...........",
    ".......................###########..........#######................#######..........",
    "........................##########..........#######.................................",
    ".........................########...........#######....................#####........",
    ".........................########............######...................######........",
    ".........................#######.............#####..................#########.......",
    ".........................######...............####..................#########.......",
    ".........................######...............###....................#########......",
    ".........................#####.......................................##...###.......",
    ".........................####..............................................#........",
    ".........................###........................................................",
    ".........................##.........................................................",
    ".........................#..........................................................",
)

private val VIOLET = Color(0xFFC53CFF)
private val BLUE = Color(0xFF3A4BFF)
private val CYAN = Color(0xFF19CFFF)

private class Strand(val path: Path, val color: Color, val main: Boolean) {
    val measure = PathMeasure().apply { setPath(path, false) }
    val length = measure.length
}

/**
 * The living scene behind the connect button: a shimmering world map with blinking cities, and light
 * that travels along the ribbons into the button. Its centre must be the centre of the button.
 * It draws outside its own bounds on purpose. [ringRadius] is where the light arrives.
 */
@Composable
internal fun HeroScene(phase: OrbPhase, ringRadius: Dp, modifier: Modifier = Modifier) {
    val speed by rememberUpdatedState(
        when (phase) {
            OrbPhase.ONLINE -> 1f
            OrbPhase.WORKING -> 1.9f
            else -> 0.4f
        },
    )
    val power by animateFloatAsState(
        when (phase) {
            OrbPhase.ONLINE, OrbPhase.WORKING -> 1f
            else -> 0.5f
        },
        tween(700),
        label = "heroPower",
    )
    // Seconds of animation. Only the draw step reads it, so frames do not recompose the screen.
    val time = remember { mutableStateOf(0f) }
    val animate = phase == OrbPhase.ONLINE || phase == OrbPhase.WORKING
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            time.value += (now - last) / 1_000_000_000f * speed
            last = now
        }
    }

    Spacer(
        modifier.drawWithCache {
            val bleed = 16.dp.toPx()
            val left = -bleed
            val right = size.width + bleed
            val width = right - left
            val cx = size.width / 2f
            val cy = size.height / 2f
            val ring = ringRadius.toPx()

            val cell = width / WORLD[0].length
            val mapTop = cy - cell * WORLD.size * 0.56f
            val dots = ArrayList<Offset>()
            WORLD.forEachIndexed { y, row ->
                row.forEachIndexed { x, c ->
                    if (c == '#') dots += Offset(left + (x + 0.5f) * cell, mapTop + (y + 0.5f) * cell)
                }
            }
            val cities = List(16) { dots[(it * 197 + 31) % dots.size] }

            val strands = ArrayList<Strand>()
            for (side in intArrayOf(-1, 1)) {
                val edge = if (side < 0) left else right
                val end = cx + side * ring
                val span = end - edge
                for (i in 0 until 11) {
                    val u = i / 10f - 0.5f
                    val path = Path()
                    path.moveTo(edge, cy + side * ring * 0.55f + u * ring * 1.25f)
                    path.cubicTo(
                        edge + span * 0.38f, cy + side * ring * 0.62f + u * ring * 0.30f,
                        edge + span * 0.62f, cy - side * ring * 0.62f - u * ring * 0.55f,
                        end, cy + u * ring * 0.42f,
                    )
                    val color = if (side < 0) {
                        if (i % 3 == 0) BLUE else VIOLET
                    } else {
                        if (i % 3 == 0) BLUE else CYAN
                    }
                    strands += Strand(path, color, i == 2 || i == 5 || i == 8)
                }
            }

            val thin = Stroke(0.7.dp.toPx())
            val soft = Stroke(7.dp.toPx(), cap = StrokeCap.Round)
            val mid = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round)
            val core = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round)
            val segment = Path()

            onDrawBehind {
                val t = time.value
                worldMap(dots, cities, cell, left, width, mapTop, t, power)

                strands.forEachIndexed { i, s ->
                    drawPath(s.path, s.color, alpha = (if (s.main) 0.50f else 0.22f) * (0.5f + 0.5f * power), style = if (s.main) core else thin)
                    // Light running from the screen edge into the button.
                    val pulses = if (s.main) 2 else if (i % 2 == 0) 1 else 0
                    for (k in 0 until pulses) {
                        val progress = (t * (0.34f + (i % 4) * 0.025f) + i * 0.137f + k * 0.5f) % 1f
                        val head = s.length * progress * 1.12f
                        val tail = s.length * 0.22f
                        fun piece(from: Float, to: Float, color: Color, alpha: Float, style: Stroke) {
                            segment.reset()
                            s.measure.getSegment(from.coerceIn(0f, s.length), to.coerceIn(0f, s.length), segment, true)
                            drawPath(segment, color, alpha = (alpha * power).coerceIn(0f, 1f), style = style)
                        }
                        piece(head - tail, head, s.color, 0.22f, soft)
                        piece(head - tail * 0.6f, head, s.color, 0.55f, mid)
                        piece(head - tail * 0.25f, head, Color.White, 0.95f, core)
                        if (head < s.length) {
                            val at = s.measure.getPosition(head)
                            glowDot(at, (if (s.main) 6.5.dp else 4.5.dp).toPx(), s.color, power)
                        } else {
                            // It has arrived: a short flash where it touches the button.
                            val flash = 1f - ((head - s.length) / (s.length * 0.12f)).coerceIn(0f, 1f)
                            glowDot(s.measure.getPosition(s.length), 13.dp.toPx() * (1.4f - flash * 0.4f), s.color, flash * power)
                        }
                    }
                }
            }
        },
    )
}

private fun DrawScope.glowDot(at: Offset, radius: Float, color: Color, alpha: Float) {
    if (alpha <= 0.02f) return
    drawCircle(
        Brush.radialGradient(
            listOf(Color.White.copy(alpha = alpha), color.copy(alpha = alpha * 0.6f), color.copy(alpha = 0f)),
            center = at,
            radius = radius,
        ),
        radius,
        at,
    )
}

private fun DrawScope.worldMap(
    dots: List<Offset>,
    cities: List<Offset>,
    cell: Float,
    left: Float,
    width: Float,
    top: Float,
    t: Float,
    power: Float,
) {
    drawPoints(dots, PointMode.Points, Color(0xFF4A68FF), strokeWidth = cell * 0.56f, cap = StrokeCap.Round, alpha = 0.42f)
    // A band of light that keeps sweeping across the continents.
    val band = width * 0.34f
    val x = left - band + ((t * 0.16f) % 1f) * (width + band * 2f)
    drawPoints(
        dots,
        PointMode.Points,
        Brush.linearGradient(
            listOf(Color.Transparent, Color(0xFF8A4BFF), Color(0xFF7DEBFF), Color.Transparent),
            start = Offset(x - band / 2f, top),
            end = Offset(x + band / 2f, top + band * 0.45f),
        ),
        strokeWidth = cell * 0.66f,
        cap = StrokeCap.Round,
        alpha = 0.95f,
    )
    cities.forEachIndexed { i, at ->
        val wave = abs(sin(t * (0.9f + (i % 5) * 0.23f) + i * 1.7f))
        glowDot(at, cell * (0.7f + wave * 0.9f), if (i % 2 == 0) CYAN else VIOLET, wave * wave * (0.4f + 0.6f * power))
    }
    // Data hopping between cities along arcs.
    for (i in 0 until 5) {
        val a = cities[(i * 2) % cities.size]
        val b = cities[(i * 2 + 9) % cities.size]
        val c = Offset((a.x + b.x) / 2f, minOf(a.y, b.y) - abs(b.x - a.x) * 0.22f)
        val arc = Path()
        arc.moveTo(a.x, a.y)
        arc.quadraticBezierTo(c.x, c.y, b.x, b.y)
        val p = (t * 0.22f + i * 0.2f) % 1f
        val fade = sin(p * Math.PI).toFloat()
        drawPath(arc, Color(0xFF6F8CFF), alpha = 0.34f * fade * power, style = Stroke(1.dp.toPx()))
        val q = 1f - p
        val at = Offset(q * q * a.x + 2 * q * p * c.x + p * p * b.x, q * q * a.y + 2 * q * p * c.y + p * p * b.y)
        glowDot(at, 4.5.dp.toPx(), CYAN, fade * power)
    }
}
