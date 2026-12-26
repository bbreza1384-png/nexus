package app.nexusvpn.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Nexus icon set. Each icon is a 24x24 outline path drawn with a round stroke, so the whole set shares one visual weight. */
object NexusIcons {
    const val Shield = "M12 3 L19.5 6 V11.5 C19.5 16.2 16.4 19.6 12 21 C7.6 19.6 4.5 16.2 4.5 11.5 V6 Z"
    const val ShieldCheck = "M12 3 L19.5 6 V11.5 C19.5 16.2 16.4 19.6 12 21 C7.6 19.6 4.5 16.2 4.5 11.5 V6 Z M8.7 11.8 L11.2 14.3 L15.6 9.5"
    const val Globe = "M21 12 A9 9 0 1 1 3 12 A9 9 0 1 1 21 12 M3 12 H21 M12 3 C8.5 7 8.5 17 12 21 C15.5 17 15.5 7 12 3"
    const val Layers = "M12 3 L21 8 L12 13 L3 8 Z M3 12.5 L12 17.5 L21 12.5 M3 16.5 L12 21.5 L21 16.5"
    const val Sliders = "M4 7 H14 M18 7 H20 M4 12 H8 M12 12 H20 M4 17 H15 M19 17 H20 M18 7 A2 2 0 1 1 14 7 A2 2 0 1 1 18 7 M12 12 A2 2 0 1 1 8 12 A2 2 0 1 1 12 12 M19 17 A2 2 0 1 1 15 17 A2 2 0 1 1 19 17"
    const val Power = "M12 3 V12 M7.2 6.6 A8 8 0 1 0 16.8 6.6"
    const val Star = "M12 3.2 L14.6 9 L20.9 9.6 L16.1 13.8 L17.6 20 L12 16.8 L6.4 20 L7.9 13.8 L3.1 9.6 L9.4 9 Z"
    const val Close = "M6 6 L18 18 M18 6 L6 18"
    const val Search = "M17.5 10.5 A7 7 0 1 1 3.5 10.5 A7 7 0 1 1 17.5 10.5 M15.5 15.5 L21 21"
    const val Share = "M12 15 V4 M7.5 8.5 L12 4 L16.5 8.5 M5 13 V20 H19 V13"
    const val Qr = "M4 4 H10 V10 H4 Z M14 4 H20 V10 H14 Z M4 14 H10 V20 H4 Z M14 14 H16 V16 H14 Z M18 18 H20 V20 H18 Z M19 14 H20 M14 19 V20"
    const val ChevronRight = "M9.5 5.5 L16 12 L9.5 18.5"
    const val ChevronLeft = "M14.5 5.5 L8 12 L14.5 18.5"
    const val Home = "M4 11 L12 4 L20 11 V20 H14.5 V14.5 H9.5 V20 H4 Z"
    const val Menu = "M4 6.5 H20 M4 12 H20 M4 17.5 H20"
    const val Plus = "M12 5 V19 M5 12 H19"
    const val Bolt = "M13 2.5 L5 13.5 H11.5 L10.5 21.5 L19 10.5 H12.5 Z"
    const val Check = "M5 12.5 L10 17.5 L19 7"
    const val Trash = "M4.5 7 H19.5 M9 7 V4.5 H15 V7 M6.5 7 L7.5 20 H16.5 L17.5 7 M10 11 V16 M14 11 V16"
    const val Import = "M12 4 V15 M7.5 10.5 L12 15 L16.5 10.5 M5 19.5 H19"
    const val Pin = "M12 21 C12 21 5 14.5 5 9.5 A7 7 0 0 1 19 9.5 C19 14.5 12 21 12 21 Z M14.5 9.5 A2.5 2.5 0 1 1 9.5 9.5 A2.5 2.5 0 1 1 14.5 9.5"
    const val Pulse = "M3 12 H7 L10 5 L14 19 L17 12 H21"
    const val Bell = "M6 16 V11 A6 6 0 0 1 18 11 V16 L20 18 H4 Z M10 21 H14"
    const val Crown = "M4 18 L3 7 L8.5 11 L12 5 L15.5 11 L21 7 L20 18 Z M5 21 H19"
    const val Gift = "M4 10 H20 V20 H4 Z M3 7 H21 V10 H3 Z M12 7 V20 M12 7 C9 7 7 3 9.5 3 C11.5 3 12 7 12 7 C12 7 12.500 3 14.5 3 C17 3 15 7 12 7"
    const val Copy = "M9 9 H20 V20 H9 Z M5 15 H4 V4 H15 V5"
    const val Link = "M10 14 L14 10 M9 11 L6.5 13.5 A3.5 3.5 0 0 0 11.5 18.5 L14 16 M15 13 L17.5 10.5 A3.5 3.5 0 0 0 12.5 5.5 L10 8"
    const val Download = "M12 3 V15 M6.5 10 L12 15.5 L17.5 10 M5 20 H19"
    const val Upload = "M12 17 V4 M6.5 9.5 L12 4 L17.5 9.5 M5 20 H19"
    const val Bars = "M5 20 V14 M12 20 V9 M19 20 V4"
    const val Gear = "M10.3 3 H13.7 L14.3 5.6 L16 6.6 L18.6 5.8 L20.3 8.7 L18.4 10.6 V13.4 L20.3 15.3 L18.6 18.2 L16 17.4 L14.3 18.4 L13.7 21 H10.3 L9.7 18.4 L8 17.4 L5.4 18.2 L3.7 15.3 L5.6 13.4 V10.6 L3.7 8.7 L5.4 5.8 L8 6.6 L9.7 5.6 Z M15 12 A3 3 0 1 1 9 12 A3 3 0 1 1 15 12"
    const val Info = "M21 12 A9 9 0 1 1 3 12 A9 9 0 1 1 21 12 M12 11 V17 M12 7.5 V7.6"
    const val Palette = "M12 3 C7 3 3 7 3 12 C3 17 7 21 12 21 C14 21 14 19.5 13.5 18.5 C13 17 14 16 15.5 16 H18 C20 16 21 14.5 21 12 C21 7 17 3 12 3 Z M7.5 12 V12.1 M9.5 7.8 V7.9 M14.5 7.8 V7.9 M17 11 V11.1"
    const val Lock = "M5 10.5 H19 V21 H5 Z M8 10.5 V7.5 A4 4 0 0 1 16 7.5 V10.5 M12 14.5 V17"
    const val Server = "M4 4 H20 V10 H4 Z M4 14 H20 V20 H4 Z M7 7 H7.1 M7 17 H7.1 M11 7 H16 M11 17 H16"
    const val Refresh = "M19.5 10 A8 8 0 0 0 5.5 7.5 M5.5 3.5 V7.8 H9.8 M4.500 14 A8 8 0 0 0 18.5 16.5 M18.5 20.5 V16.2 H14.2"
    const val Moon = "M20 14.5 A8.5 8.5 0 1 1 9.5 4 A7 7 0 0 0 20 14.5 Z"
    const val Speed = "M4 17 A9 9 0 1 1 20 17 M12 14 L16 9"
    const val Clock = "M21 12 A9 9 0 1 1 3 12 A9 9 0 1 1 21 12 M12 7 V12 L15.5 14"
}

@Composable
fun NexusIcon(
    path: String,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    iconSize: Dp = 24.dp,
    strokeWidth: Float = 1.8f,
    filled: Boolean = false,
) {
    val parsed = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(modifier.size(iconSize)) {
        val unit = this.size.minDimension / 24f
        scale(unit, pivot = Offset.Zero) {
            drawPath(
                path = parsed,
                color = tint,
                style = if (filled) Fill else Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}
