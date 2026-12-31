package app.nexusvpn.ui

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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.nexusvpn.R
import app.nexusvpn.design.OrbPhase
import kotlin.math.roundToInt
import kotlin.math.sin

// The hero keeps the proportions of the design: its width, its height, and where the button's centre is.
private const val W = 841f
private const val H = 651f
private const val CENTER_Y = 355f
// How far the status line below is allowed to sit on top of the hero.
private const val OVERLAP = 135f

// Pixels of the design screenshot (852 wide), from which the button layer was cut.
private const val DESIGN_W = 852f
private const val ORB_SIZE = 364f
private const val BUTTON_SIZE = 300f

// The background picture, and the height in it where the button belongs.
private const val BG_W = 853f
private const val BG_H = 1844f
private const val BG_BUTTON_Y = 594f

/**
 * The background picture, moved so that its platform stays under the button on every screen size and while
 * scrolling. [buttonY] is the button's centre measured from the top of this layer; null until it is known.
 */
@Composable
internal fun HomeBackdrop(buttonY: Float?, sky: Color) {
    Image(
        painterResource(R.drawable.home_bg),
        contentDescription = null,
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight(Alignment.Top, unbounded = true)
            .graphicsLayer { translationY = if (buttonY == null) 0f else buttonY - size.width * BG_BUTTON_Y / BG_W }
            .aspectRatio(BG_W / BG_H)
            .drawWithContent {
                drawContent()
                // Soft edges, for screens taller than the picture.
                drawRect(Brush.verticalGradient(0f to sky, 0.02f to Color.Transparent, 0.9f to Color.Transparent, 1f to sky))
            },
        contentScale = ContentScale.FillBounds,
    )
}

/** The power button cut from the design, with moving lights that follow the connection state. */
@Composable
internal fun MockHero(
    phase: OrbPhase,
    enabled: Boolean,
    description: String,
    onClick: () -> Unit,
    onButtonAt: (Float) -> Unit,
) {
    val time = rememberSeconds(if (phase == OrbPhase.WORKING) 2.6f else if (phase == OrbPhase.ONLINE) 1f else 0.4f)
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val art = measurable.measure(constraints)
                val overlap = (art.width * OVERLAP / W).roundToInt()
                layout(art.width, art.height - overlap) { art.place(0, 0) }
            }
            .aspectRatio(W / H)
            .onGloballyPositioned { onButtonAt(it.positionInRoot().y + it.size.width * CENTER_Y / W) },
    ) {
        val centerY = maxWidth * (CENTER_Y / W)
        val art = maxWidth * (ORB_SIZE / DESIGN_W)
        Image(
            painterResource(R.drawable.home_orb),
            contentDescription = null,
            modifier = Modifier.offset(x = (maxWidth - art) / 2, y = centerY - art / 2).size(art),
        )
        Canvas(Modifier.fillMaxSize()) { orbLights(time.value, phase) }
        val button = maxWidth * (BUTTON_SIZE / DESIGN_W)
        Box(
            Modifier
                .offset(x = (maxWidth - button) / 2, y = centerY - button / 2)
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

/** Disconnected looks like the design; the other states add their colour and movement. */
private fun DrawScope.orbLights(t: Float, phase: OrbPhase) {
    val s = size.width / DESIGN_W
    val center = Offset(size.width / 2f, size.width * CENTER_Y / W)
    val color = when (phase) {
        OrbPhase.IDLE -> Color(0xFF7DEBFF)
        OrbPhase.WORKING -> Color(0xFFFFC24D)
        OrbPhase.ONLINE -> Color(0xFF3DFFB0)
        OrbPhase.ERROR -> Color(0xFFFF4D6D)
    }
    val breathe = 0.5f + 0.5f * sin(t * 1.6f)
    val strength = if (phase == OrbPhase.IDLE) 0.35f else 1f
    drawCircle(color, 127f * s, center, alpha = (0.08f + 0.22f * breathe) * strength, style = Stroke(16f * s))
    if (phase == OrbPhase.IDLE) return
    drawCircle(color, 127f * s, center, alpha = 0.55f, style = Stroke(4f * s))
    val r = 154f * s
    for (i in 0 until 2) {
        drawArc(
            color, t * 60f + i * 180f, 55f, false,
            Offset(center.x - r, center.y - r), Size(r * 2, r * 2),
            alpha = 0.9f, style = Stroke(5f * s, cap = StrokeCap.Round),
        )
    }
}
