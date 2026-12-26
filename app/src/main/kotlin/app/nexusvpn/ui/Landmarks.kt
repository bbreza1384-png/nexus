package app.nexusvpn.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.nexusvpn.R

/** The designed landmark pictures. Other countries deliberately get none. */
@Composable
internal fun Modifier.landmark(country: String?): Modifier {
    val id = when (country?.uppercase()) {
        "NL" -> R.drawable.mock_nl
        "US" -> R.drawable.mock_us
        "DE" -> R.drawable.mock_de
        else -> return this
    }
    val image = ImageBitmap.imageResource(id)
    return drawBehind {
        val height = size.height + 16.dp.toPx()
        val width = height * image.width / image.height
        drawImage(
            image,
            dstOffset = IntOffset((size.width - width - 56.dp.toPx()).toInt(), (-8).dp.toPx().toInt()),
            dstSize = IntSize(width.toInt(), height.toInt()),
            alpha = 0.85f,
        )
    }
}
